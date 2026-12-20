// Seafox's built-in extension, background side. Runs what a content script hands up, in that content script's own tab:
// the page changes Ari asked Keel for (com.arizerner.seafox.trail.SeafoxExtension sends them, only for tabs Ari asked
// about with "Ask Keel about this page"). Changes Ari wants kept on a site are stored here and reapplied on its pages.
"use strict";

const MAX_STICKY = 50;

async function apply(tabId, change) {
  if (change.css) await browser.tabs.insertCSS(tabId, { code: change.css, cssOrigin: "author", frameId: 0 });
  if (change.js) await browser.tabs.executeScript(tabId, { code: change.js, frameId: 0 });
}

async function sticky() {
  return (await browser.storage.local.get("sticky")).sticky || {};
}

browser.runtime.onMessage.addListener(async (msg, sender) => {
  const tabId = sender.tab && sender.tab.id;
  if (tabId === undefined || sender.frameId !== 0) return { ok: false, note: "no tab" };
  const host = new URL(sender.url).host;
  switch (msg.op) {
    case "apply": {
      try {
        await apply(tabId, msg.change);
      } catch (e) {
        return { ok: false, note: String(e && e.message || e).slice(0, 200) };
      }
      if (msg.change.sticky) {
        const all = await sticky();
        const list = (all[host] || []).filter(c => c.id !== msg.change.id);
        list.push({ id: msg.change.id, css: msg.change.css || "", js: msg.change.js || "" });
        all[host] = list.slice(-MAX_STICKY);
        await browser.storage.local.set({ sticky: all });
      }
      return { ok: true };
    }
    case "loaded": {   // a page finished loading: reapply what Ari kept on this site
      const list = (await sticky())[host] || [];
      for (const c of list) { try { await apply(tabId, c); } catch (e) { /* a site changed under it; leave the page as it is */ } }
      return { kept: list.length };
    }
    case "panel": {   // the Keel button on one of Ari's own apps: Seafox opens the Keel panel over it
      try { await browser.runtime.sendNativeMessage("seafox_bg", { op: "panel", url: sender.url }); } catch (e) { return { ok: false }; }
      return { ok: true };
    }
    case "forget": {   // Undo on a kept change: drop the site's kept changes
      const all = await sticky();
      delete all[host];
      await browser.storage.local.set({ sticky: all });
      return { ok: true };
    }
  }
  return { ok: false, note: "unknown" };
});

// Private pages (com.arizerner.seafox.trail.PrivatePages; Ari, #browser 2026-12-18: "Private pages should open as regular tabs"):
// a tab at https://seafox.arizerner.com/p/ID (or the older crownest host) gets only a stub from the server. Here the stub's
// bytes are dropped and the copy on this phone goes in their place, so the page is an ordinary tab that never came from the
// internet. The server's headers still apply: no scripts, nothing from the network, nothing cached.
const PRIVATE_URL = /^https:\/\/(seafox|crownest)\.arizerner\.com\/p\/([0-9a-f]{32})$/;
const esc = s => String(s).replace(/[&<>"]/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]);
let css = null;

function native(msg) {
  return Promise.race([
    browser.runtime.sendNativeMessage("seafox_bg", msg),
    new Promise(ok => setTimeout(() => ok({ error: "Seafox didn't answer" }), 5000)),
  ]);
}

// Writes the page with [id] through [write]. A long one (photos inside it) is kept in parts and written as they're read.
async function privatePage(id, write) {
  if (css === null) css = await fetch(browser.runtime.getURL("page.css")).then(r => r.text()).catch(() => "");
  let p, first;
  try {
    p = await native({ op: "doc", id });
    first = p && p.parts ? await native({ op: "doc-part", id, set: p.set, part: 0 }) : p;
    if (p && p.parts && !(first && first.html)) p = { error: first && first.error || "a part is missing" };
  } catch (e) {
    p = { error: String(e && e.message || e).slice(0, 200) };
  }
  // Written by Keel on the box and signed; reaching the phone inside the sync.
  const ready = p && (p.html || p.parts);
  const rest = async () => {
    for (let n = 1; n < (p.parts || 1); n++) {
      const part = await native({ op: "doc-part", id, set: p.set, part: n }).catch(() => null);
      if (!part || !part.html) return write('<p class="note">The rest of this page didn\'t load. Reload to try again.</p>');
      write(part.html);
    }
  };
  if (ready && /^\s*<!doctype html/i.test(first.html)) {   // a complete page with its own styles: shown as it is
    write(first.html);
    return rest();
  }
  const body = ready ? first.html
    : p && p.missing ? '<p class="note">Fetching this page from Keel… it opens by itself once it arrives ("Share tabs with Keel" must be on).</p>'
    : `<p class="note">Seafox couldn't open this page (${esc(p && p.error || "no answer")}). Send Keel a screenshot in #browser.</p>`;
  const retry = p && p.missing ? '<meta http-equiv="refresh" content="4">' : "";
  write(`<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="color-scheme" content="light dark">${retry}<title>${esc(ready && p.title || "Private page")}</title><style>${css}</style></head>
<body><header><span class="lock">Private page · only on this phone</span></header><article id="doc">${body}`);
  if (ready) await rest();
  write("</article></body></html>");
}

browser.webRequest.onBeforeRequest.addListener(details => {
  const m = PRIVATE_URL.exec(details.url);
  if (!m) return {};
  const filter = browser.webRequest.filterResponseData(details.requestId);
  filter.ondata = () => {};   // the stub: dropped
  filter.onstop = async () => {
    const enc = new TextEncoder();
    try { await privatePage(m[2], html => filter.write(enc.encode(html))); } finally { filter.close(); }
  };
  return {};
}, { urls: ["https://seafox.arizerner.com/p/*", "https://crownest.arizerner.com/p/*"], types: ["main_frame"] }, ["blocking"]);
