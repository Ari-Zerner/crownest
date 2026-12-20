// Locked share pages (Ari, #apps, 2026-12-20: "password-protected share pages that skip the password in a signed Seafox
// browser"). https://share.arizerner.com/ID/ is encrypted and opens itself, given its key or its password. When this Seafox
// holds the key, it goes into the page's empty keel-key block as the page comes in, and the password form never shows.
// Anything that doesn't fit exactly passes through as it was sent. Contract: /root/ops/handoffs/20261220-locked-share-pages-v2.md
// (@ops's conditions as security reviewer). The same file is in desktop/.
"use strict";

const LOCKED_URL = /^https:\/\/share\.arizerner\.com\/([A-Za-z0-9_-]{1,100})\/(?:[?#]|$)/;
const LOCKED_MARK = '<meta name="keel-locked" content="2">';
const KEY_OPEN = '<script type="application/json" id="keel-key">', KEY_BLOCK = KEY_OPEN + "</script>";
const HEAD_MAX = 200000;   // the block comes before the page's script; past this it isn't there

/** Opened from another page on the share site (or a sealed-off one, which has no address)? That page might be after the key. */
function fromSharePage(details) {
  const from = details.originUrl || "";
  return from.startsWith("moz-nullprincipal:") || /^https:\/\/share\.arizerner\.com(?:[/:?#]|$)/.test(from) && LOCKED_URL.exec(from)?.[1] !== LOCKED_URL.exec(details.url)[1];
}

/** Hand the keys [keyFor](id) gives (null: none) to their locked pages. Top-level pages only, and not in private tabs. */
function openLockedPages(keyFor) {
  browser.webRequest.onBeforeRequest.addListener(async details => {
    const m = LOCKED_URL.exec(details.url);
    if (!m || details.incognito || fromSharePage(details)) return {};
    const k = await keyFor(m[1]).catch(() => null);
    if (!k || !/^[A-Za-z0-9_-]{43}$/.test(k)) return {};
    const filter = browser.webRequest.filterResponseData(details.requestId);
    let head = "";   // one character per byte, so positions and bytes match
    const bytes = s => Uint8Array.from(s, c => c.charCodeAt(0));
    filter.ondata = e => {
      const b = new Uint8Array(e.data);
      for (let i = 0; i < b.length; i += 8192) head += String.fromCharCode(...b.subarray(i, i + 8192));
      const at = head.indexOf(KEY_BLOCK);
      if (at < 0 && head.length < HEAD_MAX) return;
      const mark = head.indexOf(LOCKED_MARK);
      if (at >= 0 && mark >= 0 && mark < at) head = head.slice(0, at) + KEY_OPEN + JSON.stringify(k) + head.slice(at + KEY_OPEN.length);
      filter.write(bytes(head));
      filter.disconnect();   // the rest goes straight to the page
    };
    filter.onstop = () => { if (head) filter.write(bytes(head)); filter.close(); };   // ended before any block: as it was sent
    return {};
  }, { urls: ["https://share.arizerner.com/*"], types: ["main_frame"] }, ["blocking"]);
}
