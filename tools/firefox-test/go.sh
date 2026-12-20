#!/bin/bash
# Real Firefox test of the locked-page key hand-over and of signing for a site (locked.js, sign.js, sites.js, and the Mac's grants.js and keys.js), in a free bigbox sandbox (~2 min, made-up pages only).
# The extension runs as it is, except that https sites become local test servers (and the site in SITE-SIGN.md runs its own code). Prints what each page saw.
set -euo pipefail
cd "$(dirname "$0")"; T=$(mktemp -d)/ff; mkdir -p "$T/ext"; trap 'rm -rf "$(dirname "$T")"' EXIT
cp t.py run.sh ../../SITE-SIGN.md ../../server/seafox_sign.py "$T/"; cp ext/* ../../desktop/{keys,grants,sites,locked,sign}.js "$T/ext/"
edit() { sed -i "$2" "$T/ext/$1"; grep -qF "$3" "$T/ext/$1" || { echo "go.sh: $1 has changed"; exit 1; }; }
edit sites.js 's#/^https:#/^http:#' '/^http:'
edit grants.js 's#GRANT_ORIGIN = [^,]*,#GRANT_ORIGIN = /^http:[/][/]localhost:8123$/,#' 'localhost:8123$/,'
edit locked.js 's#"https://\*/\*"#"http://*/*"#; s#o + "/\*"#"http://localhost/*"#' '=> "http://localhost/*")'
bigbox run --from browser --up "$T" --hours 0.3 -- bash ff/run.sh 2>&1 | sed -n '/^Firefox /,$p'
echo 'Expected: KEY for trip-1, trip-cut, trip-slow and reload; FORM for other, trip-v1 and "opened by another page".'
echo 'Sign: FORM, heard 0 and no answers for no grant and frame; heard 1 for bare, 0 for bare-box (sandboxed); SIGNED IN with one good answer for the last.'
