"use strict";
async function show(change) {
  const s = await browser.runtime.sendMessage({ op: "settings", ...change });
  document.getElementById("status").textContent = s.paired ? "Connected to Keel." : "Not connected: ask Keel in #browser for a pairing link and open it in Firefox.";
  document.getElementById("on").checked = s.on;
  document.getElementById("on").disabled = !s.paired;
  document.getElementById("unpair").hidden = !s.paired;
  document.getElementById("shortcuts").textContent = s.shortcuts.split("\n").filter(l => l.trim() && !l.trim().startsWith("#")).join("\n") || "None yet: they arrive from your phone.";
}
document.getElementById("on").addEventListener("change", e => show({ on: e.target.checked }));
document.getElementById("unpair").addEventListener("click", async () => { await browser.runtime.sendMessage({ op: "unpair" }); show({}); });
show({});
