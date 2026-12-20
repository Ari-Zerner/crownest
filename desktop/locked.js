// Locked pages (Ari, #apps, 2026-12-20: "password-protected share pages that skip the password in a signed Seafox browser").
// Such a page is encrypted and opens itself, given its key or its password. When this Seafox has a "key" grant for the page
// (sites.js), the key goes into the page's empty keel-key block as the page comes in, and the password form never shows.
// Anything that doesn't fit exactly passes through as it was sent. Contract: /root/ops/handoffs/20261220-locked-share-pages-v2.md
// (@ops's conditions as security reviewer). The same file is in desktop/.
"use strict";

const LOCKED_MARK = '<meta name="keel-locked" content="2">';
const KEY_OPEN = '<script type="application/json" id="keel-key">', KEY_BLOCK = KEY_OPEN + "</script>";
const HEAD_MAX = 200000;   // the block comes before the page's script; past this it isn't there

/**
 * Opened from another page on the same site? That page might be after the key. Known gap, accepted by @ops (2026-12-20): Firefox
 * gives no originUrl for a page with no origin, so a sandboxed page (every locked page) or a link from another app passes, and the
 * moz-nullprincipal check below never fires. It's fine: locked pages send COOP same-origin, so whatever opened one by script can't
 * read it, and the worst case is one of Ari's pages opening unlocked in Ari's own browser, as a tap from another app does anyway.
 * Refusing tabs Seafox didn't open itself would break that main case. A normal site still has an origin, and is refused.
 */
function fromNeighbour(details) {
  const from = details.originUrl || "";
  if (from.startsWith("moz-nullprincipal:")) return true;
  let a;
  try { a = new URL(from); } catch (e) { return false; }
  const b = new URL(details.url);
  return a.hostname === b.hostname && a.pathname !== b.pathname;
}

/** A page as the report names it: its site and the first part of its path, which for a share page is its id. */
function pageId(url) {
  const u = new URL(url);
  return (u.host + "/" + (u.pathname.split("/")[1] || "")).slice(0, 120);
}

/** Hand the keys [keyFor](url) gives (null: none) to their locked pages. Top-level pages only, and not in private tabs. */
function openLockedPages(keyFor) {
  const onPage = async details => {
    if (details.incognito) return {};
    const origin = new URL(details.url).origin, kept = (watched || []).includes(origin + "/*");
    // Only pages on a site with a key are reported, by site and first path part (a share page's id), and with how it went.
    const said = why => (kept || SITES.key && SITES.key.has(origin)) && diag("page", { page: pageId(details.url), why, early: details.timeStamp < STARTED });
    if (fromNeighbour(details)) return said("neighbour"), {};
    await sitesReady(watched === EVERY ? 1500 : 5000);   // a site with a key is worth a longer wait than just any page
    if (!SITES.key) return said("no-list"), {};
    if (!SITES.key.has(origin)) return said("no-grant"), {};
    const k = await keyFor(details.url).catch(() => null);
    if (!k || !/^[A-Za-z0-9_-]{43}$/.test(k)) return said("no-key"), {};
    const filter = browser.webRequest.filterResponseData(details.requestId);
    let head = "";   // one character per byte, so positions and bytes match
    const bytes = s => Uint8Array.from(s, c => c.charCodeAt(0));
    filter.ondata = e => {
      const b = new Uint8Array(e.data);
      for (let i = 0; i < b.length; i += 8192) head += String.fromCharCode(...b.subarray(i, i + 8192));
      const at = head.indexOf(KEY_BLOCK);
      if (at < 0 && head.length < HEAD_MAX) return;
      const mark = head.indexOf(LOCKED_MARK);
      said(at >= 0 && mark >= 0 && mark < at ? "filled" : at < 0 ? "no-block" : "no-mark");
      if (at >= 0 && mark >= 0 && mark < at) served.add(details.tabId), head = head.slice(0, at) + KEY_OPEN + JSON.stringify(k) + head.slice(at + KEY_OPEN.length);
      filter.write(bytes(head));
      filter.disconnect();   // the rest goes straight to the page
    };
    filter.onstop = () => { if (head) said("ended"), filter.write(bytes(head)); filter.close(); };   // ended before any block: as it was sent
    return {};
  };
  // Watch only the sites with a key, so every other page loads without stopping here. A link tapped while Firefox is closed
  // loads before this script runs: Firefox holds that page for us only if the first thing we ask to watch is exactly what we
  // watched last time. So that list is kept in localStorage, which can be read at once. Never had one: every page, until it's in.
  const watch = urls => {
    if (String(urls) === String(watched)) return;
    watched = urls;
    browser.webRequest.onBeforeRequest.removeListener(onPage);
    if (urls.length) browser.webRequest.onBeforeRequest.addListener(onPage, { urls, types: ["main_frame"] }, ["blocking"]);
  };
  const EVERY = ["https://*/*"];
  let watched = null, last = null;
  try { last = JSON.parse(localStorage.getItem("locked-sites")); } catch (e) { /* none kept */ }
  watch(Array.isArray(last) ? last : EVERY);
  diag("start", { watch: watched === EVERY ? "every" : watched.length ? "kept" : "none" });
  sitesChanged = () => {
    if (!reloaded) setTimeout(() => missed(keyFor), 1000);
    const urls = [...SITES.key].sort().map(o => o + "/*");
    diag("sites", { n: urls.length, ms: Date.now() - STARTED });
    watch(urls);
    try { localStorage.setItem("locked-sites", JSON.stringify(urls)); } catch (e) { /* next start watches every page first */ }
  };
  if (SITES.key) sitesChanged();
}

// A page can still miss its key: the first start after an install or update (nothing to wake us for yet), or the list arriving
// after a page stopped waiting. When the list comes in, reload once any locked page with a key that didn't get it.
const served = new Set();
let reloaded = false;
async function missed(keyFor) {
  if (reloaded) return;
  reloaded = true;
  for (const t of await browser.tabs.query({}).catch(() => [])) {
    let origin;
    try { origin = new URL(t.url).origin; } catch (e) { continue; }
    if (t.incognito || served.has(t.id) || !SITES.key.has(origin) || !/^https?:/.test(t.url)) continue;
    if (await keyFor(t.url).catch(() => null)) diag("reload", { page: pageId(t.url) }), browser.tabs.reload(t.id).catch(() => {});
  }
}
