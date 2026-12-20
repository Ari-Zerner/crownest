// Which sites have a grant (Ari, #apps, 2026-12-20: "Can we generalize the Seafox signing so similar checks in the future
// don't need an update?"). The list comes from the box through Seafox; no site is named here. The same file is in desktop/.
"use strict";

const SITES = { key: null, sign: null };   // sets of origins; null until Seafox has said
const sitesWaiting = [];
let sitesChanged = () => {};
const STARTED = Date.now();
/** What happened to a locked page, for Seafox's report to the box (phone only; the Mac leaves it empty). Never for private tabs. */
let diag = () => {};

function setSites(key, sign) {
  SITES.key = new Set(key || []);
  SITES.sign = new Set(sign || []);
  sitesWaiting.splice(0).forEach(ok => ok());
  sitesChanged();
}

/** Wait up to [ms] for the first list: a page opened as Firefox starts shouldn't miss its key, nor hang without one. */
function sitesReady(ms = 5000) {
  if (SITES.key) return Promise.resolve();
  return Promise.race([new Promise(ok => sitesWaiting.push(ok)), new Promise(ok => setTimeout(ok, ms))]);
}

/**
 * The address of the page that sent [sender]'s message, if it may have an answer at all: a top-level https page that really
 * has its address's origin (a sandboxed one doesn't), not in a private tab. The browser's word, never the page's.
 */
function askingPage(sender) {
  if (!sender.tab || sender.tab.incognito || sender.frameId !== 0 || !/^https:\/\//.test(sender.url || "")) return null;
  return sender.origin === new URL(sender.url).origin ? sender.url : null;
}

/** [answer](url, grant, challenge) for a page's request (sign.js), or null: no grant, no answer. */
async function signRequest(msg, sender, answer) {
  const url = askingPage(sender);
  if (!url || typeof msg.grant !== "string" || typeof msg.challenge !== "string") return null;
  await sitesReady();
  return SITES.sign && SITES.sign.has(new URL(url).origin) ? await answer(url, msg.grant, msg.challenge).catch(() => null) || null : null;
}
