// Node test of extension/locked.js with a stand-in for Firefox's response filter. Run: node tools/locked-test.js
const fs = require("fs"), vm = require("vm"), assert = require("assert");
let listener, filter, made;
const ctx = vm.createContext({ Uint8Array, browser: { webRequest: { onBeforeRequest: { addListener(f) { listener = f; } }, filterResponseData() { made = true; return filter; } } } });
vm.runInContext(fs.readFileSync(__dirname + "/../extension/locked.js", "utf8") + ";globalThis.go=openLockedPages", ctx);
const K = "k".repeat(43), U = "https://share.arizerner.com/trip-1/";
const MARK = '<meta name="keel-locked" content="2">', OPEN = '<script type="application/json" id="keel-key">', BLOCK = OPEN + "</script>";
const page = (mark, block) => Buffer.from(`<!doctype html><title>金曜日</title>${mark}<form></form>${block}<script>1</script>${BLOCK}` + "é".repeat(300000));
async function load(body, { key = K, chunk = 1000, cut = body.length, ...d } = {}) {
  const out = []; let live = true; made = false;
  ctx.go(async () => key);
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
  await off({ url: U + "x.html" }, "another file"); await off({ url: "https://share.arizerner.com.evil.example/trip-1/" }, "another host"); await off({ url: U.replace("https", "http") }, "http");
  await off({ originUrl: "https://share.arizerner.com/evil/" }, "from another share page"); await off({ originUrl: "moz-nullprincipal:{1}" }, "from a sealed-off page");
  for (const originUrl of [U, "https://keel.arizerner.com/"]) assert((await load(good, { originUrl })).equals(want), "from " + originUrl);
  console.log("locked.js ok");
})().catch(e => { console.error(e.message || e); process.exit(1); });
