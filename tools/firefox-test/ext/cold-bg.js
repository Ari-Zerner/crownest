// As in Seafox: the list arrives from outside a moment after the extension starts.
let held = {};
for (const [i, p] of ["trip-1", "trip-cut"].entries()) held = takeGrant(held, { v: 1, origin: "http://localhost:8123", grant: p, rev: i + 1, type: "key", path: `/${p}/`, data: { k: "k".repeat(43) } }).grants;
openLockedPages(async url => grantKey(held, url));
setTimeout(() => setSites(grantOrigins(held, "key"), []), 300);
