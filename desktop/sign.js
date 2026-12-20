// "Is this Ari's Seafox?" (SITE-SIGN.md): a page with a grant hands over its server's challenge and gets it back signed.
// A page without one gets nothing at all, so no site can tell this Seafox from any other Firefox. Top-level pages only
// (manifest.json); who is asking comes from the browser (sites.js). The same file is in desktop/.
"use strict";

{
  const asked = new Set();   // a page repeats its request until it's answered; each challenge is signed once
  document.addEventListener("seafox-sign", async e => {
    let m;
    if (typeof e.detail !== "string" || e.detail.length > 2000) return;   // never look into a page's object: it could notice
    try { m = JSON.parse(e.detail); } catch (err) { return; }
    if (!m || m.v !== 1 || typeof m.grant !== "string" || !/^[A-Za-z0-9_-]{22,128}$/.test(m.challenge) || asked.has(m.challenge) || asked.size >= 20) return;
    asked.add(m.challenge);
    const answer = await browser.runtime.sendMessage({ op: "sign", grant: m.grant, challenge: m.challenge }).catch(() => null);
    if (answer) document.dispatchEvent(new CustomEvent("seafox-signed", { detail: JSON.stringify(answer) }));
  });
}
