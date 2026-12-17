"use strict";
// Address shortcuts on the Mac, the same list and rules as the phone (trail/ShortcutRules.kt; Ari, #browser 2026-12-18:
// "Address shortcuts will work generally for expansion, not just main domain?"). The list is the phone's (Seafox's
// Settings → Address shortcuts); it arrives signed by the box. One per line, "KEY TARGET"; # starts a comment.
// KEY opens TARGET/, KEY/rest opens TARGET/rest, sub.KEY/rest opens sub.TARGET/rest when TARGET is just a host,
// and a TARGET with %s is a search: "KEY words" fills the words in.

function parseShortcuts(text) {
  return String(text || "").split("\n")
    .map(l => l.replace(/(^|\s)#.*/, "").trim())
    .map(l => l.split(/\s+/))
    .filter(p => p.length >= 2 && p[0] && p[1])
    .map(p => ({ key: p[0].toLowerCase(), target: p.slice(1).join(" ").includes("://") ? p.slice(1).join(" ") : "https://" + p.slice(1).join(" ") }));
}

/** What to open for [typed], or null when no shortcut matches. */
function expandShortcut(typed, rules) {
  const t = typed.trim(), lower = t.toLowerCase();
  for (const r of rules) {
    if (r.target.includes("%s")) {
      if (lower.startsWith(r.key + " ") && t.length > r.key.length + 1)
        return r.target.split("%s").join(encodeURIComponent(t.slice(r.key.length + 1).trim()));
    } else {
      const host = lower.split("/")[0], rest = t.slice(host.length);
      if (host === r.key) return r.target.replace(/\/+$/, "") + (rest || "/");
      const bare = r.target.split("://")[1].replace(/\/+$/, "");
      if (host.endsWith("." + r.key) && !bare.includes("/") && !host.includes(" "))
        return r.target.split("://")[0] + "://" + t.slice(0, host.length - r.key.length) + bare + (rest || "/");
    }
  }
  return null;
}

// Firefox turns what's typed into either an address (az/x → http://az/x, app.az/x → http://app.az/x) or a search
// (az, w cats → the search engine). Only typed loads count: a page's own links and redirects carry an origin.
const SEARCH_PARAMS = ["q", "p", "query", "text", "wd"];
// Only search engines' own pages count as a typed search (a typed https://example.com/?q=az stays as it is).
const SEARCH_HOST = /(^|\.)(google|duckduckgo|bing|startpage|kagi|ecosia|yahoo|yandex|baidu|qwant|brave|mojeek)\.[a-z.]+$/;
let shortcutRules = [];

async function loadShortcuts() {
  shortcutRules = parseShortcuts(((await browser.storage.local.get("shortcuts")).shortcuts || {}).text);
}

function typedFrom(url) {
  const u = new URL(url);
  const host = u.hostname.toLowerCase();
  const words = SEARCH_HOST.test(host) ? SEARCH_PARAMS.map(k => u.searchParams.get(k)).find(Boolean) : null;
  const own = shortcutRules.some(r => !r.target.includes("%s") && (host === r.key || host.endsWith("." + r.key)));
  if (own) return [host + (u.pathname === "/" && !u.search && !u.hash ? "" : u.pathname + u.search + u.hash)];
  return words ? [words] : [];
}

browser.webRequest.onBeforeRequest.addListener(d => {
  if (d.originUrl || d.incognito || !shortcutRules.length) return {};
  for (const typed of typedFrom(d.url)) {
    const to = expandShortcut(typed, shortcutRules);
    if (to && to !== d.url && /^https?:\/\//.test(to)) return { redirectUrl: to };
  }
  return {};
}, { urls: ["http://*/*", "https://*/*"], types: ["main_frame"] }, ["blocking"]);

browser.storage.onChanged.addListener(ch => { if (ch.shortcuts) loadShortcuts(); });
loadShortcuts();
