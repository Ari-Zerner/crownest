// A private page (com.arizerner.crownest.trail.PrivatePages): shown from the copy on this phone. If it hasn't arrived yet,
// Seafox fetches it from Keel and this keeps asking for a minute.
"use strict";

const id = location.hash.slice(1);
const doc = document.getElementById("doc");

function note(text) {
  doc.replaceChildren(Object.assign(document.createElement("p"), { className: "note", textContent: text }));
}

async function show(tries) {
  if (!/^[0-9a-f]{32}$/.test(id)) return note("This isn't a private page link.");
  const p = await browser.runtime.sendMessage({ op: "doc", id }).catch(() => null);
  if (p && p.html) {
    document.title = p.title || "Private page";
    // Written by Keel on the box and signed; this page's policy blocks scripts and anything from the network regardless.
    doc.innerHTML = p.html;
    return;
  }
  if (tries <= 0) return note("This page isn't on this phone yet. Seafox gets it at its next sync with Keel (\"Share tabs with Keel\" must be on); try again in a minute.");
  note("Fetching it from Keel…");
  setTimeout(() => show(tries - 1), 2000);
}

show(30);
