// This Mac's key for talking to Ari's box, and the box's key it trusts. The private key is made here, can't be exported, and
// is kept in IndexedDB; only its public half went to the box when pairing. Commands that change pages, Keel's replies and
// private pages must be signed by the box's own key (pinned below, as on the phone: trail/PageCommand.kt).
"use strict";

const BOX_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEQbIAF/s4bhw/HjnSaOmTSC934a6hg1Ugsj+p1MD0xiRNQvnOx3kEEDrIPuPbcbtGPADegdpBNROA4wqW6Wqbfw==";
const ALG = { name: "ECDSA", namedCurve: "P-256" };
const SIGN = { name: "ECDSA", hash: "SHA-256" };

const b64 = buf => btoa(String.fromCharCode(...new Uint8Array(buf)));
const unb64 = s => Uint8Array.from(atob(s), ch => ch.charCodeAt(0));
async function sha256hex(bytes) {
  return [...new Uint8Array(await crypto.subtle.digest("SHA-256", bytes))].map(x => x.toString(16).padStart(2, "0")).join("");
}

function idb(op, name = "device") {
  return new Promise((ok, fail) => {
    const r = indexedDB.open("seafox-keys", 1);
    r.onupgradeneeded = () => r.result.createObjectStore("k");
    r.onerror = () => fail(r.error);
    r.onsuccess = () => {
      const tx = r.result.transaction("k", op.write ? "readwrite" : "readonly");
      const q = op.write ? tx.objectStore("k").put(op.value, name) : tx.objectStore("k").get(name);
      q.onsuccess = () => ok(q.result);
      q.onerror = () => fail(q.error);
    };
  });
}

/** A new device key, not stored yet, and its public half (SPKI, base64), as the box's /v1/pair expects. */
async function newDeviceKey() {
  const pair = await crypto.subtle.generateKey(ALG, false, ["sign", "verify"]);
  return { pair, key: b64(await crypto.subtle.exportKey("spki", pair.publicKey)) };
}
const saveDeviceKey = pair => idb({ write: true, value: pair });

/** WebCrypto signs as r||s; the box (Python cryptography) reads DER. */
function rawToDer(raw) {
  const int = b => {
    let i = 0;
    while (i < b.length - 1 && b[i] === 0) i++;
    b = b.slice(i);
    if (b[0] & 0x80) b = Uint8Array.of(0, ...b);
    return Uint8Array.of(0x02, b.length, ...b);
  };
  const r = int(raw.slice(0, 32)), s = int(raw.slice(32));
  return Uint8Array.of(0x30, r.length + s.length, ...r, ...s);
}

function derToRaw(der) {
  let i = 2;
  const out = new Uint8Array(64);
  for (let k = 0; k < 2; k++) {
    if (der[i] !== 0x02) throw new Error("bad signature");
    const len = der[i + 1];
    let v = der.slice(i + 2, i + 2 + len);
    while (v.length > 32 && v[0] === 0) v = v.slice(1);
    out.set(v, 32 * (k + 1) - v.length);
    i += 2 + len;
  }
  return out;
}

async function signDevice(text, trial) {
  const pair = trial || await idb({});
  if (!pair) return null;
  const raw = new Uint8Array(await crypto.subtle.sign(SIGN, pair.privateKey, new TextEncoder().encode(text)));
  return b64(rawToDer(raw));
}

let signer = null;
/** The key that answers "is this Ari's Seafox?" (SITE-SIGN.md): its own, never the one that signs the sync. */
async function signerPair() {
  signer = signer || (async () => {
    let pair = await idb({}, "signer");
    if (!pair) { pair = await crypto.subtle.generateKey(ALG, false, ["sign", "verify"]); await idb({ write: true, value: pair }, "signer"); }
    return pair;
  })().catch(e => { signer = null; throw e; });
  return signer;
}
/** Its public half (SPKI, base64), which the box lists for Ari's servers. */
async function signerKey() { return b64(await crypto.subtle.exportKey("spki", (await signerPair()).publicKey)); }

/** The answer to a site's challenge; the same statement as on the phone (trail/GrantStore.kt). */
async function signStatement(origin, grant, challenge, time) {
  const expires = time + 60000, id = (await sha256hex(new TextEncoder().encode(await signerKey()))).slice(0, 32);
  const text = ["seafox-site-sign v1", origin, grant, challenge, time, expires, id].join("\n");
  const raw = new Uint8Array(await crypto.subtle.sign(SIGN, (await signerPair()).privateKey, new TextEncoder().encode(text)));
  return { v: 1, grant, challenge, time, expires, signer: id, sig: b64(rawToDer(raw)) };
}

let boxKey = null;
/** True if [payload] was signed by the box's key. */
async function boxSigned(payload, sigB64) {
  boxKey = boxKey || await crypto.subtle.importKey("spki", unb64(BOX_KEY), ALG, false, ["verify"]);
  try {
    return await crypto.subtle.verify(SIGN, boxKey, derToRaw(unb64(sigB64)), new TextEncoder().encode(payload));
  } catch (e) {
    return false;
  }
}
