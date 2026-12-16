// Text view: any PDF reflowed into plain, phone-sized text, on the phone (Ari, #browser 7548/7549: "Build both").
// Opened from Seafox's menu as textview.html?src=<pdf address>. Works on the text layer only; scanned PDFs have none.
import * as pdfjs from "./pdfjs/pdf.min.mjs";

pdfjs.GlobalWorkerOptions.workerSrc = "./pdfjs/pdf.worker.min.mjs";
const out = document.getElementById("text");
const src = new URLSearchParams(location.search).get("src") || "";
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

async function render() {
  if (!/^https?:\/\//.test(src)) return status("No PDF address given.");
  const orig = document.getElementById("orig");
  orig.href = src;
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
  out.innerHTML = "";
  let para = "";
  const flush = () => { if (para) { const p = document.createElement("p"); p.textContent = para; out.append(p); para = ""; } };
  for (let k = 0; k < all.length; k++) {
    const l = all[k], prev = all[k - 1];
    const newPara = !prev ||
      (prev.page === l.page && prev.y - l.y > gap * 1.5) ||
      l.x - left > h * 0.8 ||
      prev.right < left + (right - left) * 0.7;   // a short line ends its paragraph (ragged right too)
    if (/^\s*(\*\s*){1,3}$|^#$/.test(l.text)) { flush(); out.append(document.createElement("hr")); continue; }
    if (newPara) flush();
    if (para.endsWith("-") && /^[a-z]/.test(l.text)) para = para.slice(0, -1) + l.text;
    else para = para ? para + " " + l.text : l.text;
  }
  flush();
  document.title = (await doc.getMetadata().catch(() => null))?.info?.Title || decodeURIComponent(src.split("/").pop() || "Text view");
}

function size(d) {
  const now = parseInt(localStorage.getItem(SIZE_KEY) || "19", 10);
  const next = Math.min(32, Math.max(13, now + d));
  localStorage.setItem(SIZE_KEY, String(next));
  document.documentElement.style.setProperty("--size", next + "px");
}
document.getElementById("smaller").onclick = () => size(-2);
document.getElementById("bigger").onclick = () => size(2);
size(0);
render();
