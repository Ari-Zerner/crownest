// What may leave this Mac: the same rules as Seafox on the phone (trail/TrailRules.kt). Private windows never: the
// extension isn't allowed in them, and every tab is checked for incognito too.
"use strict";

const HOST = "seafox.arizerner.com";   // Keel's hub; crownest.arizerner.com is its old name
const OLD_HOST = "crownest.arizerner.com";
const MAX_URL = 4000;
const SECRET = /token|secret|passw|signature|credential|saml|jwt|sess|api_?key|(^|[_.-])(pwd|auth|otp|code|key|sig|sid|ticket|reset|magic|nonce|state|assertion|hash)([_.-]|$)/i;

/** The address to share, or null if it must stay here. */
function share(url, incognito) {
  if (incognito || typeof url !== "string" || url.length > MAX_URL) return null;
  const m = /^(https?):\/\/([^/?#]*)/i.exec(url);
  if (!m || !m[2] || m[2].includes("@") || m[2].toLowerCase() === HOST || m[2].toLowerCase() === OLD_HOST) return null;
  const frag = url.includes("#") ? url.slice(url.indexOf("#") + 1) : "";
  const noFrag = url.split("#")[0];
  const base = noFrag.split("?")[0];
  const kept = (noFrag.includes("?") ? noFrag.slice(noFrag.indexOf("?") + 1) : "").split("&")
    .filter(p => p && !SECRET.test(p.split("=")[0]));
  const tail = !frag || frag.includes("=") || SECRET.test(frag) ? "" : "#" + frag;
  return base + (kept.length ? "?" + kept.join("&") : "") + tail;
}

/** Which Keel panel conversation a page belongs to (trail/PanelChat.kt's site()). */
function site(url) {
  try {
    const u = new URL(url);
    const host = u.hostname.toLowerCase().replace(/^www\./, "");
    return host === "app.arizerner.com" ? host + "/" + (u.pathname.split("/")[1] || "") : host;
  } catch (e) { return ""; }
}
