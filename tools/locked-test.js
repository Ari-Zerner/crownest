// Node test of extension/locked.js with a stand-in for Firefox's response filter. Run: node tools/locked-test.js
const fs = require("fs"), vm = require("vm"), assert = require("assert");
let listener = null, watched = null, filter, made, asked, tabs = [], reloads = [];
const store = new Map(), localStorage = { getItem: k => store.get(k) ?? null, setItem: (k, v) => store.set(k, String(v)) };
const onBeforeRequest = { addListener(f, o) { listener = f; watched = o.urls; }, removeListener() { listener = watched = null; } };
const ctx = vm.createContext({ Uint8Array, URL, setTimeout, clearTimeout, localStorage, browser: { tabs: { query: async () => tabs, reload: async id => reloads.push(id) },
  webRequest: { onBeforeRequest, filterResponseData() { made = true; return filter; } } } });
for (const f of ["sites.js", "locked.js"]) vm.runInContext(fs.readFileSync(__dirname + "/../extension/" + f, "utf8"), ctx);
vm.runInContext("globalThis.go=openLockedPages;globalThis.set=setSites", ctx);
const K = "k".repeat(43), U = "https://share.arizerner.com/trip-1/";
const MARK = '<meta name="keel-locked" content="2">', OPEN = '<script type="application/json" id="keel-key">', BLOCK = OPEN + "</script>";
const page = (mark, block) => Buffer.from(`<!doctype html><title>金曜日</title>${mark}<form></form>${block}<script>1</script>${BLOCK}` + "é".repeat(300000));
const SITE = "https://share.arizerner.com";
async function load(body, { key = K, sites = [SITE], chunk = 1000, cut = body.length, ...d } = {}) {
  const out = []; let live = true; made = false;
  ctx.go(async url => (asked = url, key));
  ctx.set(sites, []);
  if (!sites.length) { assert.equal(listener, null); return null; }   // no site has a key: no page is even looked at
  assert.deepEqual([...watched], sites.map(s => s + "/*"));
  filter = { write: b => out.push(Buffer.from(b)), disconnect() { live = false; }, close() { live = false; } };
  await listener({ url: U, requestId: 1, ...d });
  if (!made) return null;
  for (let i = 0; i < cut; i += chunk) {
    const c = body.subarray(i, Math.min(i + chunk, cut));
    if (live) filter.ondata({ data: c.buffer.slice(c.byteOffset, c.byteOffset + c.length) }); else out.push(c);
  }
  if (live) filter.onstop();
  return Buffer.concat(out);
}
(async () => {
  const good = page(MARK, BLOCK), want = Buffer.from(good.toString().replace(BLOCK, OPEN + `"${K}"</script>`));
  for (const chunk of [1, 7, 1000, 65536, 1e7]) assert((await load(good, { chunk, cut: chunk === 1 ? 3000 : undefined })).equals(chunk === 1 ? want.subarray(0, 3000 + K.length + 2) : want), "filled once, chunk " + chunk);
  const same = async (b, o, what) => assert((await load(b, o)).equals(b.subarray(0, o.cut)), what);
  await same(page("", BLOCK), {}, "no version mark"); await same(page(MARK.replace("2", "1"), BLOCK), {}, "version 1");
  await same(Buffer.from("<p>open page"), {}, "open page"); await same(good, { cut: 60 }, "cut off before the block");
  await same(Buffer.from(BLOCK + MARK), {}, "mark after the block"); await same(Buffer.alloc(0), {}, "empty");
  const off = async (o, what) => assert.equal(await load(good, o), null, what);
  await off({ key: null }, "no key"); await off({ key: '"</script>' }, "bad key"); await off({ incognito: true }, "private tab");
  await off({ sites: [] }, "no grants"); await off({ sites: ["https://other.arizerner.com"] }, "another site's grant"); await off({ url: "https://share.arizerner.com.evil.example/trip-1/" }, "another host"); await off({ url: U.replace("https", "http") }, "http");
  await off({ originUrl: "https://share.arizerner.com/evil/" }, "from another share page"); await off({ originUrl: "moz-nullprincipal:{1}" }, "from a sealed-off page");
  for (const originUrl of [U, "https://keel.arizerner.com/"]) assert((await load(good, { originUrl })).equals(want), "from " + originUrl);
  assert((await load(good, { sites: ["https://new.example"], url: "https://new.example/a/b?c" })).equals(want) && asked === "https://new.example/a/b?c", "a host never named here");
  // Before the first list: every page waits for it, and the key still gets in.
  vm.runInContext("SITES.key=SITES.sign=null", ctx); store.clear(); listener = watched = null; ctx.go(async () => K);
  assert.deepEqual([...watched], ["https://*/*"]);
  made = false; const p = listener({ url: U, requestId: 1 }); assert(!made); ctx.set([SITE], []); await p; assert(made, "waited for the list");
  vm.runInContext("SITES.key=SITES.sign=null", ctx); made = false; const t = Date.now();
  await listener({ url: U, requestId: 1 }); assert(!made && Date.now() - t < 6000, "no list: the page loads anyway");
  // Next start: the same sites are watched straight away, so Firefox can hold a page opened as it starts (see locked.js).
  assert.equal(store.get("locked-sites"), JSON.stringify([SITE + "/*"]));
  const next = vm.createContext({ ...ctx }); listener = watched = null;   // a new start: a fresh copy of the scripts, same storage
  for (const f of ["sites.js", "locked.js"]) vm.runInContext(fs.readFileSync(__dirname + "/../extension/" + f, "utf8"), next);
  vm.runInContext("globalThis.go=openLockedPages;globalThis.set=setSites", next);
  tabs = [{ id: 1, url: U }, { id: 2, url: U, incognito: true }, { id: 3, url: "https://other.example/" }, { id: 4, url: U }];
  next.go(async () => K); assert.deepEqual([...watched], [SITE + "/*"], "last time's sites, before any list");
  vm.runInContext("served.add(4)", next); next.set([SITE], []); await new Promise(ok => setTimeout(ok, 1200));
  assert.deepEqual(reloads, [1], "a locked page that missed its key is reloaded once; private, other and served ones aren't");
  next.set([SITE], []); await new Promise(ok => setTimeout(ok, 1200)); assert.deepEqual(reloads, [1], "only once");
  console.log("locked.js ok");
})().catch(e => { console.error(e.message || e); process.exit(1); });
