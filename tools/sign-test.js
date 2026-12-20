// Node test of who may ask for a signature (sites.js, sign.js) and of the Mac's grant rules (desktop/grants.js, which must
// match trail/GrantStore.kt: the same cases as trail/test/GrantStoreTest.kt). Run: node tools/sign-test.js
const fs = require("fs"), vm = require("vm"), assert = require("assert"), { createHash, webcrypto, createVerify, createPublicKey } = require("crypto");
const read = f => fs.readFileSync(__dirname + "/../" + f, "utf8");
for (const f of ["locked.js", "sites.js", "sign.js"]) assert.equal(read("extension/" + f), read("desktop/" + f), f + " differs between phone and Mac");
const same = (a, b, m) => assert.deepEqual(JSON.parse(JSON.stringify(a)), b, m);

(async () => {
  // sites.js: the browser's word on who asks
  const s = vm.createContext({ URL, setTimeout });
  vm.runInContext(read("extension/sites.js") + ";globalThis.ask=signRequest;globalThis.set=setSites", s);
  const from = o => ({ tab: { incognito: false }, frameId: 0, url: "https://app.example.com/in?x", origin: "https://app.example.com", ...o });
  const msg = { grant: "app", challenge: "c".repeat(22), url: "https://lie.example/", origin: "https://lie.example" };
  let got;
  const ask = (sender, m = msg, answer = async (...a) => (got = a, { sig: 1 })) => (got = null, s.ask(m, sender, answer));
  s.set([], ["https://app.example.com"]);
  same(await ask(from()), { sig: 1 }); same(got, ["https://app.example.com/in?x", "app", msg.challenge]);
  for (const [what, o] of Object.entries({ frame: { frameId: 3 }, private: { tab: { incognito: true } }, "no tab": { tab: undefined }, http: { url: "http://app.example.com/", origin: "http://app.example.com" },
    sandboxed: { origin: "null" }, "no origin": { origin: undefined }, port: { url: "https://app.example.com:444/", origin: "https://app.example.com:444" },
    "no grant": { url: "https://b.example.com/", origin: "https://b.example.com" }, "mixed up": { url: "https://app.example.com/", origin: "https://b.example.com" } }))
    { assert.equal(await ask(from(o)), null, what); assert.equal(got, null, what); }
  assert.equal(await ask(from(), { grant: 1, challenge: msg.challenge }), null);
  assert.equal(await ask(from(), msg, async () => { throw new Error("x"); }), null, "a failure is silence");

  // sign.js: silence unless there's an answer, and each challenge passed on once
  let heard, sent = [], out = [], reply = { v: 1 };
  vm.runInContext(read("extension/sign.js"), vm.createContext({ CustomEvent: class { constructor(type, o) { Object.assign(this, { type }, o); } },
    document: { addEventListener(t, f) { assert.equal(t, "seafox-sign"); heard = f; }, dispatchEvent: e => out.push(e) }, browser: { runtime: { sendMessage: async m => (sent.push(m), reply) } } }));
  const C = "d".repeat(43), say = d => heard({ detail: d });
  for (const bad of [null, {}, { get v() { throw new Error("looked"); } }, "x", "null", "[]", JSON.stringify({ v: 2, grant: "a", challenge: C }), JSON.stringify({ v: 1, grant: "a", challenge: "short" }), JSON.stringify({ v: 1, grant: "a", challenge: C + "\n" }),
    JSON.stringify({ v: 1, grant: "a", challenge: C, pad: "x".repeat(2000) })]) await say(bad);
  assert(!sent.length && !out.length);
  const good = JSON.stringify({ v: 1, grant: "a", challenge: C, origin: "https://lie.example" });
  await say(good); await say(good);
  same(sent, [{ op: "sign", grant: "a", challenge: C }]); assert(out.length === 1 && out[0].type === "seafox-signed" && out[0].detail === '{"v":1}');
  reply = null; await say(JSON.stringify({ v: 1, grant: "a", challenge: "e".repeat(43) })); assert(sent.length === 2 && out.length === 1, "no grant: nothing");
  for (let i = 0; i < 40; i++) await say(JSON.stringify({ v: 1, grant: "a", challenge: String(i).padStart(30, "f") })); assert.equal(sent.length, 20);

  // desktop/grants.js
  const g = vm.createContext({ TextEncoder, sha256hex: async b => createHash("sha256").update(b).digest("hex") });
  vm.runInContext(read("desktop/grants.js") + ";Object.assign(globalThis,{takeGrant,grantCovers,grantOrigins,grantKey,grantsDigest,GRANT_CHALLENGE})", g);
  const k1 = "k".repeat(43), k2 = "j".repeat(43), page = "https://share.example.com/trip/";
  let held = {};
  const take = p => { const r = g.takeGrant(held, p); if (r.grants) held = JSON.parse(JSON.stringify(r.grants)); return r.note; };
  const key = (grant, rev, k, path = "/trip/") => ({ grant, rev, v: 1, type: "key", origin: "https://share.example.com", path, data: { k } });
  const sign = (grant, rev, origin = "https://app.example.com", path = "/*") => ({ grant, rev, v: 1, type: "sign", origin, path });
  const gone = (grant, rev) => ({ grant, rev, gone: true });
  const may = (id, url) => g.grantCovers(held[id], "sign", url);
  assert.equal(await g.grantsDigest(held), "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
  assert(take(key("a", 5, k1)) === "saved" && g.grantKey(held, page) === k1 && g.grantKey(held, page + "?x#y") === k1);
  for (const u of [page.slice(0, -1), page + "x", page.replace("https", "http"), "https://share.example.com.evil.net/trip/", "https://evil.net/" + page, "https://share.example.com:444/trip/", "https://u@share.example.com/trip/"]) assert.equal(g.grantKey(held, u), null, u);
  assert(take(key("a", 4, k2)) === "older" && take(key("a", 5, k2)) === "saved" && g.grantKey(held, page) === k1);
  assert(take(key("a", 6, k2)) === "saved" && g.grantKey(held, page) === k2);
  assert(take(gone("a", 7)) === "removed" && g.grantKey(held, page) === null && take(key("a", 6, k2)) === "older" && !JSON.stringify(held).includes(k2));
  assert(take(gone("never-seen", 9)) === "removed" && take(sign("never-seen", 8)) === "older");
  assert(take(sign("app", 10)) === "saved" && take(sign("part", 11, "https://p.example.com", "/in/*")) === "saved" && take(key("b", 12, k1)) === "saved");
  assert(may("app", "https://app.example.com/any/where?q") && !may("app", "https://p.example.com/in/") && !may("b", page) && !may("x", "https://app.example.com/") && !may("constructor", "https://app.example.com/"));
  assert(may("part", "https://p.example.com/in/x") && !may("part", "https://p.example.com/out") && g.grantKey(held, "https://app.example.com/") === null);
  same(g.grantOrigins(held, "sign"), ["https://app.example.com", "https://p.example.com"]); same(g.grantOrigins(held, "key"), ["https://share.example.com"]);
  assert(take({ ...sign("new", 13), type: "dance", origin: 7 }) === "kept for a newer Seafox" && take({ ...sign("new2", 14, "https://q.example.com"), v: 2 }) === "kept for a newer Seafox" && !may("new2", "https://q.example.com/"));
  for (const bad of [key("c", 20, "short"), key("c", 20, k1, "/trip/*"), key("../c", 20, k1), key("c", 0, k1), sign("c", 20, "http://app.example.com"), sign("c", 20, "https://app.example.com/x"), sign("c", 20, "https://localhost"), sign("c", 20, undefined, "x")])
    { const was = held; assert.throws(() => take(bad)); assert.equal(held, was); }
  assert.equal(await g.grantsDigest({ b: { rev: 2 }, a: { rev: 10 } }), createHash("sha256").update("a 10\nb 2\n").digest("hex"));

  // desktop/keys.js: the statement signed, with a key made here
  const store = {}, req = v => { const r = { result: v }; setTimeout(() => r.onsuccess()); return r; };
  const k = vm.createContext({ TextEncoder, Uint8Array, btoa, atob, crypto: webcrypto, setTimeout,
    indexedDB: { open: () => req({ transaction: () => ({ objectStore: () => ({ put: (v, n) => req(store[n] = v), get: n => req(store[n]) }) }) }) } });
  vm.runInContext(read("desktop/keys.js") + ";Object.assign(globalThis,{signStatement,signerKey})", k);
  for (let i = 0; i < 20; i++) {
    const a = await k.signStatement("https://o.example", "g", C, 1000 + i), pub = await k.signerKey(), id = createHash("sha256").update(pub).digest("hex").slice(0, 32);
    assert(a.signer === id && a.expires === 61000 + i && a.v === 1 && a.grant === "g" && a.challenge === C);
    assert(createVerify("sha256").update(["seafox-site-sign v1", "https://o.example", "g", C, a.time, a.expires, id].join("\n"))
      .verify(createPublicKey({ key: Buffer.from(pub, "base64"), format: "der", type: "spki" }), Buffer.from(a.sig, "base64")));
  }
  same(Object.keys(store), ["signer"]);   // never the sync key
  console.log("sign ok");
})().catch(e => { console.error(e); process.exit(1); });
