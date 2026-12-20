// Seafox on the Mac, page side: pairing with Ari's box from the pairing link, private-page links, the Keel button on Ari's
// own apps, and the note/Undo bar for Keel's changes. Same behaviour as Seafox on the phone (extension/content.js).
"use strict";

const NOT_APPS = /^(auth|url|s|download|hooks|ccupload|box|feedback|login|agent)\.arizerner\.com$/;   // keep in step with extension/content.js
const PRIVATE = (location.host === "seafox.arizerner.com" || location.host === "crownest.arizerner.com") && /^\/p\/([0-9a-f]{32})$/.exec(location.pathname);
const PAIR = (location.host === "seafox.arizerner.com" || location.host === "crownest.arizerner.com") && location.pathname === "/pair" && /^#[A-Za-z0-9_-]{22,64}$/.test(location.hash);

function bar(text, sticky, fade) {
  const old = document.getElementById("seafox-keel-bar");
  if (old) old.remove();
  const host = document.createElement("div");
  host.id = "seafox-keel-bar";
  const root = host.attachShadow({ mode: "closed" });
  root.innerHTML = `<style>
    .b{position:fixed;left:50%;transform:translateX(-50%);bottom:16px;z-index:2147483647;display:flex;gap:12px;align-items:center;
       padding:10px 14px;border-radius:12px;background:#0f3d3e;color:#e6fffb;font:14px/1.3 system-ui,sans-serif;
       box-shadow:0 4px 16px rgba(0,0,0,.35);max-width:90vw}
    .t{flex:1} button{font:inherit;border:0;border-radius:8px;padding:6px 12px;background:#7fd8c8;color:#062a2b;cursor:pointer}
    .x{background:transparent;color:#e6fffb;padding:6px}</style>
    <div class="b"><span class="t"></span><button class="u">Undo</button><button class="x" aria-label="Close">✕</button></div>`;
  root.querySelector(".t").textContent = text;
  root.querySelector(".u").onclick = async () => {
    if (sticky) await browser.runtime.sendMessage({ op: "forget" });
    location.reload();
  };
  root.querySelector(".x").onclick = () => host.remove();
  document.documentElement.appendChild(host);
  if (fade) setTimeout(() => host.remove(), fade);
}

function keelButton() {
  if (location.protocol !== "https:" || !/(^|\.)arizerner\.com$/.test(location.hostname) || NOT_APPS.test(location.hostname)) return;
  const el = document.createElement("div");
  const root = el.attachShadow({ mode: "closed" });
  root.innerHTML = `<style>button{position:fixed;right:14px;bottom:14px;z-index:2147483646;width:34px;height:34px;border-radius:50%;border:0;
    background:#0f6e66;opacity:.55;padding:7px;cursor:pointer;box-shadow:0 2px 8px rgba(0,0,0,.3)} button:hover{opacity:1}</style>
    <button aria-label="Ask Keel to change this app" title="Ask Keel to change this app"><svg viewBox="0 0 24 24" fill="#e6fffb"><path d="M11 2 4 15h7zm2 3v10h7zM3 17h18l-2.5 4h-13z"/></svg></button>`;
  root.querySelector("button").onclick = () => browser.runtime.sendMessage({ op: "panel" });
  document.documentElement.appendChild(el);
}

async function pairPage() {
  const say = t => { document.body.replaceChildren(Object.assign(document.createElement("p"), { textContent: t })); };
  // Any site can open this page, so nothing happens without a click.
  say("Connect Seafox on this Mac to Keel? Only if you just asked Keel for this link.");
  const go = Object.assign(document.createElement("button"), { textContent: "Connect" });
  go.style.cssText = "font:inherit;font-weight:600;padding:.7em 1.4em;border:0;border-radius:2em;background:#590896;color:#fff";
  document.body.append(go);
  await new Promise(ok => go.addEventListener("click", e => { if (e.isTrusted) ok(); }));
  say("Connecting Seafox on this Mac to Keel…");
  browser.runtime.sendMessage({ op: "pair", code: location.hash.slice(1) }).then(
    ok => say(ok ? "Connected. Seafox on this Mac now talks to Keel: open the Keel panel with the sail button or ⌥K." : "That didn't work: the link may be used or expired. Ask Keel for a new one."),
    () => say("That didn't work. Ask Keel for a new link."));
}

browser.runtime.onMessage.addListener(msg => { if (msg.op === "bar") bar(msg.text, msg.sticky); });

if (window.top === window) {
  if (PRIVATE) browser.runtime.sendMessage({ op: "private", id: PRIVATE[1] });
  else if (PAIR) pairPage();
  else {
    keelButton();
    browser.runtime.sendMessage({ op: "loaded" }).then(r => { if (r && r.kept) bar("Keel's changes for this site", true, 4000); }, () => {});
  }
}
