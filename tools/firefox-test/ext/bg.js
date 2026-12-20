// What desktop/background.js does with these files, without the sync: two grants, and the answering key told to the test server.
let held = {};
const at = { v: 1, origin: "http://localhost:8123" };
for (const [i, p] of ["trip-1", "trip-v1", "trip-cut", "trip-slow"].entries()) held = takeGrant(held, { ...at, grant: p, rev: i + 1, type: "key", path: `/${p}/`, data: { k: "k".repeat(43) } }).grants;
held = takeGrant(held, { ...at, grant: "myapp", rev: 9, type: "sign", path: "/*" }).grants;
openLockedPages(async url => grantKey(held, url));
browser.runtime.onMessage.addListener(async (msg, sender) => msg.op === "sign" ? signRequest(msg, sender, async (url, grant, challenge) =>
  grantCovers(held[grant], "sign", url) && GRANT_CHALLENGE.test(challenge) ? signStatement(new URL(url).origin, grant, challenge, Date.now()) : null) : null);
setSites(grantOrigins(held, "key"), grantOrigins(held, "sign"));
signerKey().then(body => fetch("http://localhost:8123/signer", { method: "POST", body }));
