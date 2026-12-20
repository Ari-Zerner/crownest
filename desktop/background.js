// Seafox on the Mac (Ari, #browser, 2026-12-17: "I want to start using Seafox on my Mac as well as my phone", then tapped
// "Firefox + extension"). The same link to Ari's box as Seafox on the phone (trail/Trail.kt): a signed sync that carries the
// tab trail, Keel panel messages, pages Ari asks about and Save for later up, and brings Keel's signed replies, page changes
// and private pages back. Private windows never: the extension isn't allowed in them, and incognito tabs are skipped anyway.
"use strict";

const BOX = "https://" + HOST;
const DAY = 86400000;
const DOC_AGE = 30 * DAY;
const KEEP_DONE = 200, KEEP_LINES = 300, MAX_VISITS = 500, MAX_HTML = 300000, MAX_SAY = 4000, MAX_TITLE = 500;
const FAST = 10000, PANEL_FAST = 3000, FAST_FOR = 15 * 60000, PAGE_AGAIN = 10 * 60000;
const MOBILE_ROOT = "mobile______";

const get = async k => (await browser.storage.local.get(k))[k];
const put = (k, v) => browser.storage.local.set({ [k]: v });
const now = () => Date.now();

let pages = [];   // pages Ari asked about, not yet sent (they can be big: memory only)
let fastUntil = 0, panelOpen = false, timer = null, syncing = null, sentTabs = "";

// ---- the link to the box ---------------------------------------------------------------------------------------------

async function post(body, link = null, retry = true) {
  const dev = link ? link.dev : await get("device");
  if (!dev) return null;
  const t = Math.max(now() + ((await get("skew")) || 0), ((await get("stamp")) || 0) + 1);
  await put("stamp", t);
  const bytes = new TextEncoder().encode(body);
  const sig = await signDevice(`POST\n/v1/sync\n${dev}\n${t}\n${await sha256hex(bytes)}`, link && link.pair);
  if (!sig) return null;
  let r;
  try {
    r = await fetch(BOX + "/v1/sync", { method: "POST", body: bytes, credentials: "omit", redirect: "error",
      headers: { "Content-Type": "application/json", "X-Device": dev, "X-Time": String(t), "X-Sig": sig } });
  } catch (e) { return null; }
  if (r.ok) return r.json();
  if (r.status === 401 && retry) {   // this Mac's clock is off
    const box = (await r.json().catch(() => ({}))).now;
    if (box) { await put("skew", box - now()); await put("stamp", 0); return post(body, link, false); }
  }
  return null;
}

async function pair(code) {
  if (!/^[A-Za-z0-9_-]{22,64}$/.test(code)) return false;
  // The link in use stays until the box accepts the new key.
  const { pair: keys, key } = await newDeviceKey();
  const link = { pair: keys, dev: (await sha256hex(new TextEncoder().encode(key))).slice(0, 32) };
  const r = await fetch(BOX + "/v1/pair", { method: "POST", credentials: "omit", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ code, key, name: "Mac (Firefox)" }) }).catch(() => null);
  if (!r || r.status !== 202) return false;
  for (let i = 0; i < 12; i++) {
    await new Promise(ok => setTimeout(ok, 1500));
    if (await post("{}", link)) {
      await saveDeviceKey(keys);
      await put("device", link.dev);
      await put("paired", true);
      if ((await get("on")) === undefined) await put("on", true);
      sentTabs = "";
      soon(0);
      return true;
    }
  }
  return false;
}

// ---- what goes up ------------------------------------------------------------------------------------------------------

async function snapshot() {
  const tabs = [];
  for (const t of await browser.tabs.query({})) {
    const url = share(t.url, t.incognito);
    if (url) tabs.push({ id: "m-" + t.id, url, title: (t.title || "").slice(0, MAX_TITLE), last: t.lastAccessed || 0, created: t.lastAccessed || 0 });
  }
  return tabs;
}

browser.history.onVisited.addListener(async h => {
  const url = share(h.url, false);
  if (!url || !(await get("on"))) return;
  const v = (await get("visits")) || [];
  v.push({ t: Math.round(h.lastVisitTime || now()), url, title: (h.title || "").slice(0, MAX_TITLE) });
  await put("visits", v.slice(-5000));
});

/** The bookmarks folder Save for later fills: Mobile Bookmarks > Later, the same folder Seafox on the phone uses (Sync joins them). */
async function laterFolder(make) {
  const kids = await browser.bookmarks.getChildren(MOBILE_ROOT).catch(() => null);
  if (!kids) return null;
  const f = kids.find(b => b.type === "folder" && b.title === "Later");
  return f ? f.id : make ? (await browser.bookmarks.create({ parentId: MOBILE_ROOT, title: "Later", index: 0 })).id : null;
}

async function laterKeep() {
  const f = await laterFolder(false);
  const urls = f ? (await browser.bookmarks.getChildren(f)).filter(b => b.url).map(b => b.url) : [];
  const hashes = [];
  for (const u of urls) hashes.push(await sha256hex(new TextEncoder().encode(share(u, false) || u)));
  return hashes.sort();
}

async function round() {
  if (!(await get("paired")) || !(await get("on"))) return false;
  const tabs = await snapshot();
  const tabsNow = JSON.stringify(tabs);
  const out = pages;
  pages = [];
  const visits = out.length ? [] : ((await get("visits")) || []).slice(0, MAX_VISITS);
  const said = (await get("said")) || [];
  const later = (await get("later")) || [];
  const acks = (await get("acks")) || [];
  const keep = await laterKeep();
  const keepNow = keep.join(",");
  const body = { v: 1, can: ["doc", "desktop", "seafoxlink", "shortcuts", "grants"], visits, acks,
    grants: await grantsDigest((await get("grants")) || {}), signer: await signerKey().catch(() => null) };
  if (tabsNow !== sentTabs) body.tabs = tabs, body.groups = [];
  if (out.length) body.pages = out;
  if (said.length) body.said = said;
  if (later.length) body.later = later;
  if (keepNow !== (await get("laterKeep"))) body.later_keep = keep;
  const reply = await post(JSON.stringify(body));
  if (!reply) {
    if (!pages.length) pages = out;
    return false;
  }
  // Whatever was added while this was in flight stays for next time: only what went is dropped.
  const trim = async (k, n) => { if (n) await put(k, ((await get(k)) || []).slice(n)); };
  await trim("said", said.length);
  await trim("later", later.length);
  await trim("visits", visits.length);
  await trim("acks", acks.length);
  await put("laterKeep", keepNow);
  sentTabs = tabsNow;
  const cmds = reply.commands || [];
  for (const c of cmds) await perform(c);
  return cmds.length > 0 || visits.length === MAX_VISITS || out.length > 0;
}

async function syncAll() {
  if (syncing) return syncing;
  syncing = (async () => {
    try { for (let i = 0; i < 5; i++) if (!(await round())) break; } catch (e) { console.warn("Seafox sync", e); }
    syncing = null;
    if (now() < fastUntil) soon(panelOpen ? PANEL_FAST : FAST);
  })();
  return syncing;
}

function soon(wait) {
  clearTimeout(timer);
  timer = setTimeout(syncAll, wait);
}

browser.alarms.create("sync", { periodInMinutes: 1 });
browser.alarms.onAlarm.addListener(a => { if (a.name === "sync") syncAll(); });

// ---- what comes down ---------------------------------------------------------------------------------------------------

async function ack(id, ok, note) {
  const a = (await get("acks")) || [];
  a.push({ id, ok, note: String(note || "").slice(0, 200) });
  await put("acks", a);
}

/** The signed payload of command [c] if the box's signature, id, kind and age check out; otherwise throws why not. */
async function open(c, kind, maxAge) {
  if (!(await boxSigned(c.payload, c.sig))) throw new Error("bad signature");
  const p = JSON.parse(c.payload);
  if (p.id !== c.id) throw new Error("wrong id");
  if (p.do !== kind) throw new Error("wrong kind");
  if (p.device !== await get("device")) throw new Error("another device's");
  if (!(now() - p.made >= -300000 && now() - p.made <= maxAge)) throw new Error("too old");
  return p;
}

const origin = url => url.split("/").slice(0, 3).join("/").toLowerCase();

async function perform(c) {
  const done = (await get("done")) || [];
  if (done.includes(c.id)) return ack(c.id, true, "already done");
  await put("done", [...done, c.id].slice(-KEEP_DONE));   // first: nothing runs twice
  let ok = true, note;
  try { note = await run(c); } catch (e) { ok = false; note = e.message || String(e); }
  await ack(c.id, ok, note);   // awaited: acks are a read-modify-write of storage
}

async function run(c) {
  switch (c.do) {
    case "reply": {
      const p = await open(c, "reply", DAY);
      await heard(String(p.text).slice(0, MAX_SAY), p.url || "");
      return "shown";
    }
    case "doc": {   // a private page (Ari via @general: pages only Seafox can open)
      const p = await open(c, "doc", DOC_AGE);
      if (!/^[0-9a-f]{32}$/.test(p.doc)) throw new Error("bad page id");
      const docs = (await get("docs")) || {};
      if (p.gone) delete docs[p.doc];
      else docs[p.doc] = { title: String(p.title || "").slice(0, 300), html: String(p.html).slice(0, 400000), made: p.made };
      await put("docs", docs);
      return p.gone ? "removed" : "saved";
    }
    case "shortcuts": {   // the phone's address shortcuts (shortcuts.js); an older list never replaces a newer one
      const p = await open(c, "shortcuts", DOC_AGE);
      if (typeof p.text !== "string" || p.text.length > 20000) throw new Error("bad list");
      const had = await get("shortcuts");
      if (had && had.made >= p.made) return "older";
      await put("shortcuts", { text: p.text, made: p.made });
      return "saved";
    }
    case "grant": {
      const { grants, note } = takeGrant((await get("grants")) || {}, await open(c, "grant", DOC_AGE));
      if (grants) await put("grants", grants);
      return note;
    }
    case "page": {
      const p = await open(c, "page", DAY);
      const asked = ((await get("asks")) || {})[p.tab] || 0;
      if (now() - asked > DAY) throw new Error("not asked");
      const tab = await browser.tabs.get(Number(String(p.tab).replace(/^m-/, ""))).catch(() => null);
      if (!tab || tab.incognito) throw new Error(tab ? "private" : "tab closed");
      if (origin(tab.url) !== p.origin) throw new Error("navigated away");
      if (p.forget) {
        const all = (await get("sticky")) || {};
        delete all[new URL(tab.url).host];
        await put("sticky", all);
        browser.tabs.reload(tab.id);
        return "forgot";
      }
      await apply(tab.id, p);
      if (p.sticky) {
        const all = (await get("sticky")) || {};
        const host = new URL(tab.url).host;
        all[host] = [...(all[host] || []).filter(x => x.id !== p.id), { id: p.id, css: p.css || "", js: p.js || "" }].slice(-50);
        await put("sticky", all);
      }
      browser.tabs.sendMessage(tab.id, { op: "bar", text: p.note || "Keel changed this page", sticky: !!p.sticky }).catch(() => {});
      return "changed";
    }
  }
  throw new Error("not on the Mac");   // tab plans (open, close, group) are the phone's
}

async function apply(tabId, ch) {
  if (ch.css) await browser.tabs.insertCSS(tabId, { code: ch.css, cssOrigin: "author", frameId: 0 });
  if (ch.js) await browser.tabs.executeScript(tabId, { code: ch.js, frameId: 0 });
}

// ---- the Keel panel ----------------------------------------------------------------------------------------------------

async function lines() { return (await get("lines")) || []; }

async function addLine(line) {
  await put("lines", [...(await lines()), line].slice(-KEEP_LINES));
  browser.runtime.sendMessage({ op: "lines" }).catch(() => {});   // the panel redraws
}

async function heard(text, url) {
  const where = url ? site(url) : ((await lines()).filter(l => l.who === "ari").pop() || {}).site || "";
  if ((await get("waitingOn")) === where) await put("waitingOn", "");
  await addLine({ who: "keel", text, t: now(), title: "", site: where });
}

/** Ari asked Keel about [tab]: Keel gets the page as it is now, unless it went in the last few minutes. False: Keel mustn't see it. */
async function askNow(tab) {
  const url = share(tab.url, tab.incognito);
  if (!url || !(await get("paired")) || !(await get("on"))) return false;
  const id = "m-" + tab.id;
  const asks = (await get("asks")) || {};
  const sent = (await get("pageSent")) || {};
  asks[id] = now();
  await put("asks", asks);
  fastUntil = Math.max(fastUntil, now() + FAST_FOR);
  if (sent[id] && sent[id].url === url && now() - sent[id].t < PAGE_AGAIN) return true;
  let html = "";
  try { html = (await browser.tabs.executeScript(tab.id, { code: "document.documentElement.outerHTML", frameId: 0 }))[0] || ""; } catch (e) { /* a page Firefox keeps scripts out of */ }
  pages = [{ tab: id, t: now(), url, title: (tab.title || "").slice(0, MAX_TITLE), html: html.slice(0, MAX_HTML), cut: html.length > MAX_HTML }];
  sent[id] = { url, t: now() };
  await put("pageSent", sent);
  return true;
}

async function activeTab() { return (await browser.tabs.query({ active: true, currentWindow: true }))[0]; }

async function say(text) {
  const tab = await activeTab();
  if (!tab || !(await askNow(tab))) return { ok: false, why: tab && tab.incognito ? "private" : "This page stays on the Mac." };
  const where = site(tab.url);
  await put("waitingOn", where);
  await addLine({ who: "ari", text, t: now(), title: tab.title || "", site: where });
  const s = (await get("said")) || [];
  s.push({ t: now(), tab: "m-" + tab.id, url: share(tab.url, false), title: (tab.title || "").slice(0, MAX_TITLE), text: text.slice(0, MAX_SAY) });
  await put("said", s);
  soon(0);
  return { ok: true };
}

async function panelState() {
  const tab = await activeTab();
  const where = tab ? site(tab.url) : "";
  return {
    paired: !!(await get("paired")), on: !!(await get("on")),
    title: tab ? tab.title : "", site: where, own: /(^|\.)arizerner\.com(\/|$)/.test(where),
    shareable: !!(tab && share(tab.url, tab.incognito)),
    lines: (await lines()).filter(l => l.site === where).slice(-80),
    waiting: (await get("waitingOn")) === where,
  };
}

// ---- Save for later ----------------------------------------------------------------------------------------------------

async function saveForLater(tab) {
  if (!tab || tab.incognito || !/^https?:/.test(tab.url)) return;
  const folder = await laterFolder(true);
  const there = (await browser.bookmarks.getChildren(folder)).some(b => b.url === tab.url);
  if (!there) await browser.bookmarks.create({ parentId: folder, url: tab.url, title: tab.title || tab.url, index: 0 });
  const url = share(tab.url, false);
  if (url && (await get("paired")) && (await get("on"))) {
    const l = (await get("later")) || [];
    l.push({ t: now(), url, title: (tab.title || tab.url).slice(0, MAX_TITLE) });
    await put("later", l);
    soon(2000);
  }
  await browser.tabs.remove(tab.id);   // History > Recently Closed Tabs can bring it back
}

browser.menus.create({ id: "later", title: "Save for later (close tab)", contexts: ["page", "tab"] });
browser.menus.create({ id: "ask", title: "Ask Keel about this page", contexts: ["page"] });
browser.menus.onClicked.addListener((info, tab) => {
  if (info.menuItemId === "later") saveForLater(tab);
  if (info.menuItemId === "ask") browser.sidebarAction.open();
});
browser.commands.onCommand.addListener(async name => { if (name === "save-later") saveForLater(await activeTab()); });
browser.browserAction.onClicked.addListener(() => browser.sidebarAction.toggle());

// ---- messages from the panel, pages and the content script -------------------------------------------------------------

const PAGE = browser.runtime.getURL("page.html");

browser.runtime.onMessage.addListener(async (msg, sender) => {
  const fromUs = sender.url && sender.url.startsWith(browser.runtime.getURL(""));
  const tab = sender.tab;
  switch (msg.op) {
    // The extension's own pages only
    case "state": return fromUs ? panelState() : null;
    case "say": return fromUs ? say(String(msg.text || "").trim()) : null;
    case "panel-open": if (fromUs) { panelOpen = !!msg.open; if (panelOpen) { fastUntil = Math.max(fastUntil, now() + FAST_FOR); soon(0); } } return null;
    case "doc": {
      if (!fromUs || !sender.url.startsWith(PAGE)) return { missing: true };
      const d = ((await get("docs")) || {})[String(msg.id)];
      if (d) return d;
      fastUntil = Math.max(fastUntil, now() + 60000);
      soon(0);
      return { missing: true };
    }
    case "settings": if (!fromUs) return null; if ("on" in msg) await put("on", !!msg.on); return { paired: !!(await get("paired")), on: !!(await get("on")), device: await get("device"), shortcuts: ((await get("shortcuts")) || {}).text || "" };
    case "unpair": if (fromUs) { await put("paired", false); await put("device", ""); } return null;
    // Content scripts (top frame of a normal tab)
    case "sign": return signRequest(msg, sender, async (url, grant, challenge) =>
      grantCovers(((await get("grants")) || {})[grant], "sign", url) && GRANT_CHALLENGE.test(challenge)
        ? signStatement(new URL(url).origin, grant, challenge, now() + ((await get("skew")) || 0)) : null);
    case "pair": return tab && !tab.incognito && (sender.url.startsWith(BOX + "/pair") || sender.url.startsWith("https://" + OLD_HOST + "/pair")) ? pair(String(msg.code)) : false;
    case "private":
      if (tab && /^[0-9a-f]{32}$/.test(msg.id)) await browser.tabs.update(tab.id, { url: PAGE + "#" + msg.id });
      return null;
    case "panel":   // the Keel button: Firefox may not count a page's click as the user's, so fall back to a badge on the sail
      if (tab) browser.sidebarAction.open().catch(() => {
        browser.browserAction.setBadgeText({ text: "•", tabId: tab.id });
        browser.browserAction.setTitle({ title: "Open the Keel panel to ask for a change to this app", tabId: tab.id });
      });
      return null;
    case "loaded": {
      if (!tab || sender.frameId !== 0) return { kept: 0 };
      const list = ((await get("sticky")) || {})[new URL(sender.url).host] || [];
      for (const c of list) await apply(tab.id, c).catch(() => {});
      return { kept: list.length };
    }
    case "forget": {
      if (!tab) return null;
      const all = (await get("sticky")) || {};
      delete all[new URL(sender.url).host];
      await put("sticky", all);
      return { ok: true };
    }
  }
  return null;
});

browser.tabs.onActivated.addListener(() => browser.runtime.sendMessage({ op: "lines" }).catch(() => {}));
browser.tabs.onUpdated.addListener((id, ch) => { if (ch.url || ch.title) browser.runtime.sendMessage({ op: "lines" }).catch(() => {}); });

soon(15000);   // out of the way of Firefox starting up

// Which sites may recognise this Seafox (grants.js): nothing while it isn't connected to Keel, or the sync is off.
async function tellSites() {
  const g = (await get("paired")) && (await get("on")) ? (await get("grants")) || {} : {};
  setSites(grantOrigins(g, "key"), grantOrigins(g, "sign"));
}
openLockedPages(async url => grantKey((await get("grants")) || {}, url));
browser.storage.onChanged.addListener(ch => { if (ch.grants || ch.paired || ch.on) tellSites(); });
tellSites();
browser.storage.local.remove("shareKeys");   // where 2026-12-20's first version kept locked pages' keys
