// Which sites may recognise this Seafox, and how: the Mac's copy of the phone's rules (trail/GrantStore.kt, where they're
// explained). [grants] maps a grant's id to what the box last said about it.
"use strict";

const GRANT_ID = /^[A-Za-z0-9._:-]{1,120}$/, GRANT_ORIGIN = /^https:\/\/[a-z0-9-]+(\.[a-z0-9-]+)+$/, GRANT_PATH = /^\/[A-Za-z0-9._~%\/-]{0,200}\*?$/;
const GRANT_KEY = /^[A-Za-z0-9_-]{43}$/, GRANT_CHALLENGE = /^[A-Za-z0-9_-]{22,128}$/;

const grantKnown = g => !!g && !g.gone && g.v === 1 && (g.type === "key" || g.type === "sign");
const grantSound = g => GRANT_ORIGIN.test(g.origin) && GRANT_PATH.test(g.path)
  && (g.type === "sign" || !g.path.endsWith("*") && !!g.data && GRANT_KEY.test(g.data.k));

/** A signed "grant" payload: { grants: the new map, or undefined if nothing changes, note }. */
function takeGrant(grants, p) {
  if (!GRANT_ID.test(p.grant)) throw new Error("bad grant id");
  if (!Number.isSafeInteger(p.rev) || p.rev <= 0) throw new Error("bad revision");
  const had = Object.hasOwn(grants, p.grant) ? grants[p.grant] : null;
  if (had && had.rev >= p.rev) return { note: had.rev === p.rev ? "saved" : "older" };
  const g = p.gone ? { rev: p.rev, gone: true } : { rev: p.rev, v: p.v, type: p.type, origin: p.origin, path: p.path, data: p.data };
  if (grantKnown(g) && !grantSound(g)) throw new Error("bad grant");
  return { grants: { ...grants, [p.grant]: g }, note: p.gone ? "removed" : grantKnown(g) ? "saved" : "kept for a newer Seafox" };
}

function grantCovers(g, type, url) {
  if (!grantKnown(g) || g.type !== type || !url.startsWith(g.origin + "/")) return false;
  const path = url.slice(g.origin.length).split(/[?#]/)[0];
  return g.path.endsWith("*") ? path.startsWith(g.path.slice(0, -1)) : path === g.path;
}

const grantOrigins = (grants, type) => [...new Set(Object.values(grants).filter(g => grantKnown(g) && g.type === type).map(g => g.origin))].sort();
const grantKey = (grants, url) => Object.values(grants).find(g => grantCovers(g, "key", url))?.data.k || null;
const grantsDigest = grants => sha256hex(new TextEncoder().encode(Object.keys(grants).sort().map(id => `${id} ${grants[id].rev}\n`).join("")));
