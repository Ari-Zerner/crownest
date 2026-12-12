#!/bin/bash
# Sign the latest (or given) successful CI build and publish it for CrowNest's self-update at
# https://download.arizerner.com/crownest/android/ (app-download, ops's). Installed copies pick it up next time CrowNest
# comes to the front and install it after 2 min in the background. Usage: publish.sh [RUN_ID]
set -euo pipefail
cd "$(dirname "$0")"
APK=$(./sign.sh "${1:-}" | tail -1)
read -r PKG CODE NAME < <(aapt dump badging "$APK" | sed -n "s/^package: name='\([^']*\)' versionCode='\([^']*\)' versionName='\([^']*\)'.*/\1 \2 \3/p")
[ "$PKG" = com.arizerner.crownest ] || { echo "refusing: package is $PKG" >&2; exit 1; }
[[ "$NAME" =~ ^[0-9]+\.[0-9] ]] || { echo "refusing: version name is '$NAME'" >&2; exit 1; }
LIVE=$(curl -fsS https://download.arizerner.com/crownest/android/latest.json 2>/dev/null | python3 -c "import sys,json;print(json.load(sys.stdin)['versionCode'])" 2>/dev/null || echo 0)
[ "$CODE" -gt "$LIVE" ] || { echo "refusing: versionCode $CODE is not higher than the live $LIVE" >&2; exit 1; }
D=$(mktemp -d); F="CrowNest-$NAME-$CODE.apk"
cp "$APK" "$D/$F"
printf '{"versionCode": %s, "versionName": "%s", "url": "https://download.arizerner.com/crownest/android/%s"}\n' "$CODE" "$NAME" "$F" > "$D/latest.json"
app-download publish crownest --apk "$D/$F" --latest "$D/latest.json" --from browser
rm -rf "$D"
echo "published CrowNest $NAME ($CODE)"
