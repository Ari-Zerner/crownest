// Text view: any PDF reflowed into plain, phone-sized text, on the phone (Ari, #browser 7548/7549: "Build both").
// Opened from Seafox's menu as textview.html?src=<pdf address>. Works on the text layer only; scanned PDFs have none.
import * as pdfjs from "./pdfjs/pdf.min.mjs";

pdfjs.GlobalWorkerOptions.workerSrc = "./pdfjs/pdf.worker.min.mjs";
const out = document.getElementById("text");
const src = new URLSearchParams(location.search).get("src") || "";
const QUIET = new URLSearchParams(location.search).has("quiet");   // from an off-history tab: nothing about it is kept
const SIZE_KEY = "textview-size";

function status(t) { out.innerHTML = ""; const p = document.createElement("p"); p.className = "status"; p.textContent = t; out.append(p); }

// Lines of one page: text items grouped by baseline, left to right.
async function pageLines(page) {
  const tc = await page.getTextContent();
  const rows = [];
  for (const it of tc.items) {
    if (!("str" in it) || !it.str) continue;
    const x = it.transform[4], y = it.transform[5], h = Math.abs(it.transform[3]) || it.height || 10;
    let row = rows.find(r => Math.abs(r.y - y) < h * 0.4);
    if (!row) { row = { y, h, parts: [] }; rows.push(row); }
    row.parts.push({ x, w: it.width, s: it.str });
  }
  rows.sort((a, b) => b.y - a.y);
  return rows.map(r => {
    r.parts.sort((a, b) => a.x - b.x);
    let text = "", end = null;
    for (const p of r.parts) {
      if (end !== null && p.x - end > r.h * 0.15 && !text.endsWith(" ") && !p.s.startsWith(" ")) text += " ";
      text += p.s; end = p.x + p.w;
    }
    return { y: r.y, h: r.h, x: r.parts[0].x, right: end, text: text.replace(/\s+/g, " ").trim() };
  }).filter(l => l.text);
}

const norm = t => t.replace(/\d+/g, "#").toLowerCase();

// A text view keeps its text and your place, like any tab (Ari, #browser 2026-12-18: "Text views of PDFs should stay loaded
// and keep their place so I can put down reading and come back"). Android may unload a background tab; when it comes back,
// the text comes from this phone's copy (no download, no re-reading) and the view returns to the paragraph you were on.
const DB_KEEP = 30;   // text views kept on the phone, newest first
const POS_KEY = "textview-pos:" + src;

function idb() {
  return new Promise((ok, no) => {
    const r = indexedDB.open("textview", 1);
    r.onupgradeneeded = () => r.result.createObjectStore("docs", { keyPath: "src" });
    r.onsuccess = () => ok(r.result);
    r.onerror = () => no(r.error);
  });
}
async function cached() {
  if (QUIET) return null;
  try {
    const db = await idb();
    return await new Promise(ok => { const q = db.transaction("docs").objectStore("docs").get(src); q.onsuccess = () => ok(q.result); q.onerror = () => ok(null); });
  } catch (e) { return null; }
}
async function keep(title, blocks) {
  if (QUIET) return;
  try {
    const db = await idb();
    const st = db.transaction("docs", "readwrite").objectStore("docs");
    st.put({ src, title, blocks, t: Date.now() });
    const all = await new Promise(ok => { const q = st.getAll(); q.onsuccess = () => ok(q.result); q.onerror = () => ok([]); });
    all.sort((a, b) => b.t - a.t).slice(DB_KEEP).forEach(d => { st.delete(d.src); localStorage.removeItem("textview-pos:" + d.src); });
  } catch (e) { /* the view still works, it just won't be kept */ }
}

function draw(title, blocks) {
  out.innerHTML = "";
  for (const b of blocks) {
    if (b === null) { out.append(document.createElement("hr")); continue; }
    const p = document.createElement("p"); p.textContent = b; out.append(p);
  }
  document.title = title;
  restore();
}

// The place: which paragraph is at the top of the screen and how far into it, so a different text size still lands right.
function place() {
  const ps = out.children;
  for (let i = 0; i < ps.length; i++) {
    const r = ps[i].getBoundingClientRect();
    if (r.bottom > 0) return { i, f: r.height ? Math.max(0, -r.top) / r.height : 0 };
  }
  return null;
}
function restore(at) {
  const pos = at || JSON.parse(localStorage.getItem(POS_KEY) || "null");
  const el = pos && out.children[pos.i];
  if (el) window.scrollTo(0, el.getBoundingClientRect().top + window.scrollY + el.getBoundingClientRect().height * pos.f);
}
let saving = 0;
window.addEventListener("scroll", () => {
  clearTimeout(saving);
  saving = setTimeout(() => { const pos = place(); if (pos && !QUIET) localStorage.setItem(POS_KEY, JSON.stringify(pos)); }, 300);
}, { passive: true });

async function render() {
  if (!/^https?:\/\//.test(src)) return status("No PDF address given.");
  const orig = document.getElementById("orig");
  orig.href = src;
  const had = await cached();
  if (had && had.blocks && had.blocks.length) return draw(had.title, had.blocks);
  let doc;
  try {
    const res = await fetch(src, { credentials: "include" });
    if (!res.ok) return status(`Couldn't load the PDF (${res.status}).`);
    doc = await pdfjs.getDocument({ data: new Uint8Array(await res.arrayBuffer()), isEvalSupported: false }).promise;
  } catch (e) {
    return status("Couldn't read this PDF.");
  }
  const pages = [];
  for (let n = 1; n <= doc.numPages; n++) {
    pages.push(await pageLines(await doc.getPage(n)));
    if (n % 10 === 0) status(`Reading page ${n} of ${doc.numPages}…`);
  }
  // Running heads and page numbers: first/last lines that recur on many pages.
  const seen = new Map();
  for (const lines of pages) for (const l of [...lines.slice(0, 2), ...lines.slice(-2)]) seen.set(norm(l.text), (seen.get(norm(l.text)) || 0) + 1);
  const boiler = t => doc.numPages > 3 && t.length < 60 && (seen.get(norm(t)) || 0) >= Math.max(3, doc.numPages * 0.3) || /^\s*-?\s*\d+\s*-?\s*$/.test(t);
  const all = pages.flatMap((lines, i) => lines.filter((l, k) => !((k < 2 || k >= lines.length - 2) && boiler(l.text))).map(l => ({ ...l, page: i })));
  if (!all.length) return status("This PDF has no text to show (it may be scanned pictures).");
  // Typical line spacing, left margin and line width, to tell paragraph breaks from line wraps.
  const median = a => { const s = [...a].sort((p, q) => p - q); return s[Math.floor(s.length / 2)] || 0; };
  const gaps = [];
  for (let k = 1; k < all.length; k++) if (all[k].page === all[k - 1].page) gaps.push(all[k - 1].y - all[k].y);
  const gap = median(gaps.filter(g => g > 0)), left = median(all.map(l => l.x)), right = median(all.map(l => l.right)), h = median(all.map(l => l.h));
  const blocks = [];
  let para = "";
  const flush = () => { if (para) { blocks.push(para); para = ""; } };
  for (let k = 0; k < all.length; k++) {
    const l = all[k], prev = all[k - 1];
    const newPara = !prev ||
      (prev.page === l.page && prev.y - l.y > gap * 1.5) ||
      l.x - left > h * 0.8 ||
      prev.right < left + (right - left) * 0.7;   // a short line ends its paragraph (ragged right too)
    if (/^\s*(\*\s*){1,3}$|^#$/.test(l.text)) { flush(); blocks.push(null); continue; }
    if (newPara) flush();
    if (para.endsWith("-") && /^[a-z]/.test(l.text)) para = para.slice(0, -1) + l.text;
    else para = para ? para + " " + l.text : l.text;
  }
  flush();
  const title = (await doc.getMetadata().catch(() => null))?.info?.Title || decodeURIComponent(src.split("/").pop() || "Text view");
  draw(title, blocks);
  keep(title, blocks);
}

function size(d) {
  const pos = d ? place() : null;
  const now = parseInt(localStorage.getItem(SIZE_KEY) || "19", 10);
  const next = Math.min(32, Math.max(13, now + d));
  localStorage.setItem(SIZE_KEY, String(next));
  document.documentElement.style.setProperty("--size", next + "px");
  if (pos) restore(pos);
}
document.getElementById("smaller").onclick = () => size(-2);
document.getElementById("bigger").onclick = () => size(2);
size(0);
render();
