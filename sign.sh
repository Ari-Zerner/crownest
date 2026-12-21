#!/bin/bash
# Fetch the latest (or given) unsigned CI build, align and sign it on the box with the browser key (which never leaves
# /root/.config/crownest-android), verify, and print the signed APK's path. Usage: sign.sh [RUN_ID]
set -euo pipefail
. "$(dirname "$0")/ci-guard.sh"   # sets REPO, R, SHA
LAST=$(ls -t /root/.cache/crownest/[0-9]*/CrowNest-*.apk 2>/dev/null | grep -v "/$R/" | head -1 || true)   # the last release signed here
OUT=/root/.cache/crownest/$R; rm -rf "$OUT"; mkdir -p -m 700 "$OUT"
gh run download "$R" -R $REPO -n crownest-unsigned -D "$OUT/in" >/dev/null
IN=$(find "$OUT/in" -name '*arm64*.apk' | head -1)
[ -n "$IN" ] && python3 "$HERE/tools/apk-check.py" "$IN" "$SHA" ${LAST:+"$LAST"}
zipalign -f -p 4 "$IN" "$OUT/aligned.apk"
set -a; . /root/.config/crownest-android/keystore.env; set +a
apksigner sign --ks /root/.config/crownest-android/crownest.keystore --ks-key-alias browser \
  --ks-pass env:KEYSTORE_PASS --key-pass env:KEYSTORE_PASS --out "$OUT/CrowNest-$R.apk" "$OUT/aligned.apk"
unset KEYSTORE_PASS
rm -f "$OUT/aligned.apk"
apksigner verify "$OUT/CrowNest-$R.apk"
rm -rf "$OUT/in"   # the signed APK is all that's kept
# Keep the newest 3 signed builds (apk-check compares with the last); each is ~134 MB and the box's disk is small (@ops, 2026-12-21).
ls -dt /root/.cache/crownest/[0-9]*/ 2>/dev/null | tail -n +4 | while read -r d; do [[ "$d" =~ ^/root/\.cache/crownest/[0-9]+/$ ]] && rm -rf -- "$d"; done
echo "$OUT/CrowNest-$R.apk"
