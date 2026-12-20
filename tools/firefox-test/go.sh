#!/bin/bash
# Real Firefox test of the locked-page key hand-over (extension/locked.js), in a free bigbox sandbox (~2 min, made-up pages only).
# The extension runs as it is, except that share.arizerner.com becomes a local test server. Prints what each page saw.
set -euo pipefail
cd "$(dirname "$0")"; T=$(mktemp -d)/ff; mkdir -p "$T/ext"; trap 'rm -rf "$(dirname "$T")"' EXIT
cp t.py run.sh "$T/"; cp ext/* "$T/ext/"
sed 's/share\\\.arizerner\\\.com/localhost/g; s/share\.arizerner\.com/localhost/g; s#https:\\/\\/localhost#http:\\/\\/localhost:8123#g; s#"https://localhost/\*"#"http://localhost/*"#' ../../extension/locked.js > "$T/ext/locked.js"
bigbox run --from browser --up "$T" --hours 0.3 -- bash ff/run.sh 2>&1 | sed -n '/^Firefox /,$p'
echo 'Expected: KEY for trip-1, trip-cut, trip-slow and reload; FORM for other, trip-v1 and "opened by another page".'
