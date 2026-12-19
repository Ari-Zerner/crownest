// The Keel panel in Firefox's sidebar: a chat with Keel about the page in the current tab, each site's conversation on its
// own (Ari, #browser: "Site changes panel should be per-site, it's bad UX to open it and see unrelated messages").
"use strict";

const list = document.getElementById("list");
const input = document.getElementById("input");
const title = document.getElementById("title");

const note = t => Object.assign(document.createElement("p"), { className: "note", textContent: t });

async function render() {
  const s = await browser.runtime.sendMessage({ op: "state" });
  if (!s) return;
  title.textContent = s.title ? "Keel · " + s.title : "Keel";
  list.replaceChildren();
  if (!s.paired) {
    list.append(note("Seafox on this Mac isn't connected to Keel yet. Ask Keel in #browser for a pairing link and open it here."));
  } else if (!s.on) {
    list.append(note("Sharing with Keel is off (Seafox's settings), so Keel can't see or change pages."));
  } else if (!s.shareable) {
    list.append(note("This page stays on the Mac: Keel can't see it."));
  } else if (!s.lines.length) {
    list.append(note(s.own ? "Tell Keel how this app should be different. The session that owns it makes the change."
      : "Ask about this page, or ask Keel to change it: bigger text, hide the clutter, summarise it, add it to your tasks."));
  }
  for (const l of s.lines) {
    const row = document.createElement("div");
    row.className = "row " + (l.who === "ari" ? "ari" : "keel");
    row.append(Object.assign(document.createElement("div"), { className: "bubble", textContent: l.text, title: new Date(l.t).toLocaleString() }));
    list.append(row);
  }
  if (s.waiting) list.append(note("Keel is working…"));
  list.scrollTop = list.scrollHeight;
}

async function send(e) {
  if (e) e.preventDefault();
  const text = input.value.trim();
  if (!text) return;
  input.value = "";
  const r = await browser.runtime.sendMessage({ op: "say", text });
  if (r && !r.ok) list.append(note(r.why === "private" ? "Private windows stay on the Mac." : r.why));
  render();
}

document.getElementById("form").addEventListener("submit", send);
input.addEventListener("keydown", e => { if (e.key === "Enter" && !e.shiftKey) send(e); });
input.addEventListener("input", () => {   // grows to 120px, then scrolls inside; the list gives up the room and keeps its newest line in view
  const atEnd = list.scrollHeight - list.scrollTop - list.clientHeight < 8;
  input.style.height = "auto";
  input.style.height = Math.min(input.scrollHeight + 2, 120) + "px";
  if (atEnd) list.scrollTop = list.scrollHeight;
});
browser.runtime.onMessage.addListener(m => { if (m.op === "lines") render(); });
browser.runtime.sendMessage({ op: "panel-open", open: true });
addEventListener("pagehide", () => browser.runtime.sendMessage({ op: "panel-open", open: false }));
render();
input.focus();
