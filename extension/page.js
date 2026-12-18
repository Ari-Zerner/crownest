// A private page (com.arizerner.crownest.trail.PrivatePages): shown from the copy on this phone. If it hasn't arrived yet,
// Seafox fetches it from Keel and this keeps asking for a minute.
"use strict";

const id = location.hash.slice(1);
const doc = document.getElementById("doc");

function note(text) {
  doc.replaceChildren(Object.assign(document.createElement("p"), { className: "note", textContent: text }));
}

// Each wait has a limit and every failure says what it was, so a page can't sit on "Opening…" with no clue why.
const within = (ms, promise) => Promise.race([promise, new Promise((_, no) => setTimeout(() => no(new Error("no answer in " + ms / 1000 + " s")), ms))]);

async function show(tries) {
  if (!/^[0-9a-f]{32}$/.test(id)) return note("This isn't a private page link.");
  let p;
  try {
    p = await within(8000, browser.runtime.sendMessage({ op: "doc", id }));
  } catch (e) {
    p = { error: String(e && e.message || e) };
  }
  if (p && p.html) {
    document.title = p.title || "Private page";
    // Written by Keel on the box and signed; this page's policy blocks scripts and anything from the network regardless.
    doc.innerHTML = p.html;
    return;
  }
  if (tries <= 0) return note(p && p.error ? `Seafox couldn't open this page (${p.error}). Send Keel a screenshot in #browser.`
    : "This page isn't on this phone yet. Seafox gets it at its next sync with Keel (\"Share tabs with Keel\" must be on); try again in a minute.");
  note(p && p.error ? "Still trying…" : "Fetching it from Keel…");
  setTimeout(() => show(tries - 1), 2000);
}

try { show(30); } catch (e) { note("Seafox couldn't open this page (" + e.message + ")."); }
