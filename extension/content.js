// Seafox's built-in extension, page side. Talks to Seafox (native messaging, this tab only): sends the page when Ari asked
// Keel about it, and applies the changes Keel sends back for it, with an Undo bar. Nothing runs unless Seafox asks.
"use strict";

const MAX_HTML = 600000;
let port = null;

function bar(text, sticky) {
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
    } else if (msg.op === "change") {
      const r = await browser.runtime.sendMessage({ op: "apply", change: msg.change });
      if (r && r.ok) bar(msg.change.note || "Keel changed this page", !!msg.change.sticky);
      port.postMessage({ op: "changed", id: msg.id, ok: !!(r && r.ok), note: (r && r.note) || "" });
    }
  });
  port.onDisconnect.addListener(() => { port = null; });
}

if (window.top === window) {
  connect();
  browser.runtime.sendMessage({ op: "loaded" }).then(r => {
    if (r && r.kept) bar("Keel's changes for this site", true);
  }, () => {});
}
