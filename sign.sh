#!/bin/bash
# Fetch the latest (or given) unsigned CI build, align and sign it on the box with the browser key (which never leaves
# /root/.config/crownest-android), verify, and print the signed APK's path. Usage: sign.sh [RUN_ID]
set -euo pipefail
REPO=Ari-Zerner/crownest
WF=.github/workflows/build.yml
R=${1:-$(gh run list -R $REPO -L 1 --status success --branch main --workflow build.yml --json databaseId -q '.[0].databaseId')}
# The repo is public, so sign only our own build: this workflow, in this repo, on main, from a commit this box has on main.
[[ "$R" =~ ^[0-9]+$ ]] || { echo "refusing: no build run to sign" >&2; exit 1; }
read -r EV BR FROM FILE STATE SHA < <(gh api "repos/$REPO/actions/runs/$R" -q '[.event,.head_branch,.head_repository.full_name,.path,.conclusion,.head_sha]|join(" ")')
case "$EV" in push|workflow_dispatch) ;; *) echo "refusing: run $R was started by '$EV'" >&2; exit 1;; esac
[ "$BR $FROM $FILE $STATE" = "main $REPO $WF success" ] || { echo "refusing: run $R is $FROM $BR $FILE $STATE" >&2; exit 1; }
git -C "$(dirname "$0")" merge-base --is-ancestor "$SHA" main || { echo "refusing: $SHA isn't a commit on this box's main" >&2; exit 1; }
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
