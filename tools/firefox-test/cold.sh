#!/bin/bash
# A locked page opened from outside Firefox while it's closed (as Ari taps a link in another app), in a free bigbox sandbox (~3 min).
# Firefox Developer Edition, the add-on installed for good: extension/{sites,locked}.js plus the Mac's grants.js, with the list arriving
# 0.3 s and 3 s after start, as it does from Seafox. Expected: start 1 FORM then KEY (reloaded once), starts 2 and 3 KEY.
set -euo pipefail
cd "$(dirname "$0")"; T=$(mktemp -d)/ff; trap 'rm -rf "$(dirname "$T")"' EXIT
for n in quick late; do
  mkdir -p "$T/$n"; cp ext/manifest.json ../../desktop/{keys,grants,sign}.js ../../extension/{sites,locked}.js "$T/$n/"
  sed "s/LATE/$([ $n = quick ] && echo 300 || echo 3000)/" ext/cold-bg.js > "$T/$n/bg.js"
  sed -i 's#GRANT_ORIGIN = [^,]*,#GRANT_ORIGIN = /^http:[/][/]localhost:8123$/,#' "$T/$n/grants.js"
  sed -i 's#"https://\*/\*"#"http://*/*"#; s#o + "/\*"#"http://localhost/*"#' "$T/$n/locked.js"
  grep -q 'http://localhost/\*' "$T/$n/locked.js" || { echo "cold.sh: locked.js has changed"; exit 1; }
done
cp cold.py "$T/"; sed 's/firefox-latest-ssl/firefox-devedition-latest-ssl/; s#v/bin/python t.py#v/bin/python cold.py quick late#' run.sh > "$T/run.sh"
bigbox run --from browser --up "$T" --hours 0.3 -- bash ff/run.sh 2>&1 | grep -E '^(quick|late)|Error|bigbox: command'
