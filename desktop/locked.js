// Locked share pages (Ari, #apps, 2026-12-20: "password-protected share pages that skip the password in a signed Seafox
// browser"). https://share.arizerner.com/ID/ serves the page encrypted, with a password form around it. When this Seafox has
// the page's key, the page is decrypted here and goes into the tab in the form's place, so the key never reaches the website.
// Without the key, or if anything doesn't fit, the form comes through as it was sent. The same file is in desktop/.
"use strict";

const LOCKED_URL = /^https:\/\/share\.arizerner\.com\/([A-Za-z0-9_-]{1,100})\/(?:[?#]|$)/;
const LOCKED_BLOCK = /<script type="application\/json" id="keel-locked">([^<]+)<\/script>/;

// A page full of photos is many megabytes: use Firefox's own decoder where it has one.
function unbase64(s) {
  if (Uint8Array.fromBase64) return Uint8Array.fromBase64(s, { alphabet: /[-_]/.test(s.slice(0, 100)) ? "base64url" : "base64" });
  const bin = atob(s.replace(/-/g, "+").replace(/_/g, "/")), out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

/** The page inside [bytes] (a locked page as served), or null if it isn't page [id] locked with key [k]. */
async function unlocked(bytes, id, k) {
  try {
    const m = LOCKED_BLOCK.exec(new TextDecoder().decode(bytes));
    const page = m && JSON.parse(m[1]);
    if (!page || page.v !== 1 || page.id !== id) return null;
    const key = await crypto.subtle.importKey("raw", unbase64(k), "AES-GCM", false, ["decrypt"]);
    return new Uint8Array(await crypto.subtle.decrypt({ name: "AES-GCM", iv: unbase64(page.iv) }, key, unbase64(page.ct)));
  } catch (e) {
    return null;   // a changed key, usually: the password form still works
  }
}

/** Open locked pages with the keys [keyFor](id) gives (null: none). Top-level pages only, and not in private tabs. */
function openLockedPages(keyFor) {
  browser.webRequest.onBeforeRequest.addListener(async details => {
    const m = LOCKED_URL.exec(details.url);
    if (!m || details.incognito) return {};
    const k = await keyFor(m[1]).catch(() => null);
    if (!k) return {};
    const filter = browser.webRequest.filterResponseData(details.requestId);
    const got = [];
    filter.ondata = e => got.push(new Uint8Array(e.data));
    filter.onstop = async () => {
      const bytes = new Uint8Array(await new Blob(got).arrayBuffer());
      try { filter.write(await unlocked(bytes, m[1], k) || bytes); } finally { filter.close(); }
    };
    return {};
  }, { urls: ["https://share.arizerner.com/*"], types: ["main_frame"] }, ["blocking"]);
}
