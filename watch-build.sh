#!/bin/bash
# Leave a durable watcher on the CI run for a commit: wakes this session when it ends (the project once sat idle 11 days).
# Usage: watch-build.sh "what" BUILDTIME_ID [SHA]   (SHA defaults to HEAD). Refuses to start without a real run id.
set -euo pipefail
WHAT=$1; B=$2; H=$(git rev-parse "${3:-HEAD}")   # full sha: CI lists full ones
build-time list --open | grep -q "^$B " || { echo "no open build-time job $B (ids look like b-500928c; build-time list --open)" >&2; exit 1; }
R=
for i in $(seq 1 40); do
  R=$(gh run list -R Ari-Zerner/crownest -L 5 --json databaseId,headSha -q ".[] | select(.headSha==\"$H\") | .databaseId" | head -1)
  [ -n "$R" ] && break; sleep 3
done
[ -n "$R" ] || { echo "no CI run for $H (did the push touch a build path?)" >&2; exit 1; }
systemd-run --unit=crownest-build-$R --collect --setenv=HOME=/root --setenv=PATH=$PATH bash -c \
  "gh run watch $R -R Ari-Zerner/crownest --exit-status >/dev/null 2>&1; S=\$(gh run view $R -R Ari-Zerner/crownest --json conclusion -q .conclusion); ccsend --from 'the CrowNest build watcher' browser \"Build $R ($WHAT) finished: \$S. build-time $B. If success: build-time done $B, ./publish.sh $R, install card in #browser. Otherwise fix it.\""
echo "watching run $R"
