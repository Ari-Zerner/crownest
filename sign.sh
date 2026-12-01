#!/bin/bash
# Fetch the latest (or given) unsigned CI build, align and sign it on the box with the browser key (which never leaves
# /root/.config/crownest-android), verify, and print the signed APK's path. Usage: sign.sh [RUN_ID]
set -euo pipefail
REPO=Ari-Zerner/crownest
R=${1:-$(gh run list -R $REPO -L 1 --status success --json databaseId -q '.[0].databaseId')}
OUT=/root/.cache/crownest/$R; rm -rf "$OUT"; mkdir -p -m 700 "$OUT"
gh run download "$R" -R $REPO -n crownest-unsigned -D "$OUT/in" >/dev/null
IN=$(find "$OUT/in" -name '*arm64*.apk' | head -1)
zipalign -f -p 4 "$IN" "$OUT/aligned.apk"
set -a; . /root/.config/crownest-android/keystore.env; set +a
apksigner sign --ks /root/.config/crownest-android/crownest.keystore --ks-key-alias browser \
  --ks-pass env:KEYSTORE_PASS --key-pass env:KEYSTORE_PASS --out "$OUT/CrowNest-$R.apk" "$OUT/aligned.apk"
unset KEYSTORE_PASS
rm -f "$OUT/aligned.apk"
apksigner verify "$OUT/CrowNest-$R.apk"
echo "$OUT/CrowNest-$R.apk"
