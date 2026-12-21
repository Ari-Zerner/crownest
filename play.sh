#!/bin/bash
# Sign the Google Play build (AAB, no self-updater) of a CI run with CrowNest's key, for upload to Play internal testing.
# The same key is Play's app signing key (registered with pepk). Usage: play.sh [RUN_ID]; prints the signed AAB's path.
set -euo pipefail
. "$(dirname "$0")/ci-guard.sh"   # sets REPO, R, SHA
for d in /root/.cache/crownest/play-*/; do [[ "$d" =~ ^/root/\.cache/crownest/play-[0-9]+/$ ]] && rm -rf -- "$d"; done   # only the newest AAB (disk)
OUT=/root/.cache/crownest/play-$R; rm -rf "$OUT"; mkdir -p -m 700 "$OUT"
gh run download "$R" -R $REPO -n crownest-play-unsigned -D "$OUT/in" >/dev/null
IN=$(ls "$OUT"/in/*.aab | head -1)
if unzip -l "$IN" | grep -qE 'META-INF/.*\.(RSA|DSA|EC)$'; then echo "refusing: the AAB is already signed" >&2; exit 1; fi
AAB=$OUT/CrowNest-play-$R.aab; cp "$IN" "$AAB"
set -a; . /root/.config/crownest-android/keystore.env; set +a
jarsigner -keystore /root/.config/crownest-android/crownest.keystore -storepass:env KEYSTORE_PASS -keypass:env KEYSTORE_PASS \
  -sigalg SHA256withRSA -digestalg SHA-256 "$AAB" browser >/dev/null
unset KEYSTORE_PASS
jarsigner -verify "$AAB" | tail -1
echo "$AAB"
