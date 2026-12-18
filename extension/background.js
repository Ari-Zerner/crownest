// Seafox's built-in extension, background side. Runs what a content script hands up, in that content script's own tab:
// the page changes Ari asked Keel for (com.arizerner.crownest.trail.SeafoxExtension sends them, only for tabs Ari asked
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

const PAGE = browser.runtime.getURL("page.html");

browser.runtime.onMessage.addListener(async (msg, sender) => {
  const tabId = sender.tab && sender.tab.id;
  if (msg.op === "doc") {   // page.html asks for a private page; only our own page view may
    if (!sender.url || !sender.url.startsWith(PAGE)) return { missing: true };
    // Seafox answers from its copy on the phone (PrivatePages.kt); a stuck or failed answer comes back as an error to show.
    const asked = browser.runtime.sendNativeMessage("seafox_bg", { op: "doc", id: String(msg.id) });
    const late = new Promise(ok => setTimeout(() => ok({ error: "Seafox didn't answer" }), 5000));
    try { return (await Promise.race([asked, late])) || { error: "empty answer" }; } catch (e) { return { error: String(e && e.message || e).slice(0, 200) }; }
  }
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
    case "private": {   // a private page's link was opened: show it from the phone's copy, in the same tab
      if (!/^[0-9a-f]{32}$/.test(msg.id)) return { ok: false };
      await browser.tabs.update(tabId, { url: PAGE + "#" + msg.id });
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
