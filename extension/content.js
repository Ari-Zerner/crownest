// Seafox's built-in extension, page side. Talks to Seafox (native messaging, this tab only): sends the page when Ari asked
// Keel about it, and applies the changes Keel sends back for it, with an Undo bar. Nothing runs unless Seafox asks.
"use strict";

const MAX_HTML = 600000;
let port = null;

function bar(text, sticky, fade) {
  const old = document.getElementById("seafox-keel-bar");
  if (old) old.remove();
  const host = document.createElement("div");
  host.id = "seafox-keel-bar";
  const root = host.attachShadow({ mode: "closed" });
  root.innerHTML = `<style>
    .b{position:fixed;left:12px;right:12px;bottom:12px;z-index:2147483647;display:flex;gap:12px;align-items:center;
       padding:10px 14px;border-radius:12px;background:#0f3d3e;color:#e6fffb;font:14px/1.3 system-ui,sans-serif;
       box-shadow:0 4px 16px rgba(0,0,0,.35)}
    .t{flex:1} button{font:inherit;border:0;border-radius:8px;padding:6px 12px;background:#7fd8c8;color:#062a2b}
    .x{background:transparent;color:#e6fffb;padding:6px}</style>
    <div class="b"><span class="t"></span><button class="u">Undo</button><button class="x" aria-label="Close">✕</button></div>`;
  root.querySelector(".t").textContent = text;
  root.querySelector(".u").onclick = async () => {
    if (sticky) await browser.runtime.sendMessage({ op: "forget" });
    location.reload();
  };
  root.querySelector(".x").onclick = () => host.remove();
  document.documentElement.appendChild(host);
  if (fade) setTimeout(() => host.remove(), fade);   // kept changes: a brief note on each visit, not a bar to dismiss every time
}

function connect() {
  try {
    port = browser.runtime.connectNative("seafox");
  } catch (e) {
    return;
  }
  port.onMessage.addListener(async msg => {
    if (msg.op === "page") {
      const html = document.documentElement.outerHTML;
      port.postMessage({ op: "page", id: msg.id, url: location.href, title: document.title,
        html: html.slice(0, MAX_HTML), cut: html.length > MAX_HTML });
    } else if (msg.op === "change" && msg.change.origin !== location.origin) {   // the tab moved on while the change was on its way
      port.postMessage({ op: "changed", id: msg.id, ok: false, note: "navigated away" });
    } else if (msg.op === "change" && msg.change.forget) {   // Ari asked for this site's kept changes to go
      const r = await browser.runtime.sendMessage({ op: "forget" });
      port.postMessage({ op: "changed", id: msg.id, ok: !!(r && r.ok), note: "forgot" });
      setTimeout(() => location.reload(), 300);
    } else if (msg.op === "change") {
      const r = await browser.runtime.sendMessage({ op: "apply", change: msg.change });
      if (r && r.ok) bar(msg.change.note || "Keel changed this page", !!msg.change.sticky);
      port.postMessage({ op: "changed", id: msg.id, ok: !!(r && r.ok), note: (r && r.note) || "" });
    }
  });
  port.onDisconnect.addListener(() => { port = null; });
}

// Ari's own apps (Keel's sites): a small Keel button in the corner opens the Keel panel, to ask for a change to the app
// (Ari, #browser: "Keel apps open in Seafox should get an unobtrusive Keel icon in the corner that pops open the panel").
// Seafox is only Ari's, so only Ari ever sees it.
const NOT_APPS = /^(auth|url|s|download|hooks|ccupload|box|feedback|login|agent|seafox|crownest)\.arizerner\.com$/;

function keelButton() {
  const host = location.hostname;
  if (location.protocol !== "https:" || !/(^|\.)arizerner\.com$/.test(host) || NOT_APPS.test(host)) return;
  const el = document.createElement("div");
  el.id = "seafox-keel-button";
  const root = el.attachShadow({ mode: "closed" });
  root.innerHTML = `<style>
    button{position:fixed;right:10px;bottom:84px;z-index:2147483646;width:34px;height:34px;border-radius:50%;border:0;padding:0;
      background:#0f6e66;opacity:.55;box-shadow:0 2px 8px rgba(0,0,0,.3);display:flex;align-items:center;justify-content:center}
    button:active{opacity:1} svg{width:18px;height:18px}</style>
    <button aria-label="Ask Keel to change this app"><svg viewBox="0 0 24 24" fill="#e6fffb"><path d="M11 2 4 15h7zm2 3v10h7zM3 17h18l-2.5 4h-13z"/></svg></button>`;
  root.querySelector("button").onclick = () => browser.runtime.sendMessage({ op: "panel" });
  document.documentElement.appendChild(el);
}

// A private page whose stub was not swapped for the phone's copy (background.js): say so instead of the stub's "Open in Seafox",
// which would only loop back here.
if (window.top === window && /^(seafox|crownest)\.arizerner\.com$/.test(location.host) && /^\/p\/[0-9a-f]{32}$/.test(location.pathname)
    && !document.querySelector("header .lock")) {
  document.body.textContent = "Seafox couldn't put this private page in the tab. Send Keel a screenshot in #browser.";
}

if (window.top === window) {
  connect();
  keelButton();
  browser.runtime.sendMessage({ op: "loaded" }).then(r => {
    if (r && r.kept) bar("Keel's changes for this site", true, 4000);
  }, () => {});
}
