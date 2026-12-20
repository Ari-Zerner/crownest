# Sourced by sign.sh and play.sh: sets R to the CI run to sign (the given one, or the latest) and refuses any run that isn't
# our own build. The repo is public, so: this workflow, in this repo, on main, from a commit this box has on main.
REPO=Ari-Zerner/crownest
WF=.github/workflows/build.yml
HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
R=${1:-$(gh run list -R $REPO -L 1 --status success --branch main --workflow build.yml --json databaseId -q '.[0].databaseId')}
[[ "$R" =~ ^[0-9]+$ ]] || { echo "refusing: no build run to sign" >&2; exit 1; }
read -r EV BR FROM FILE STATE SHA < <(gh api "repos/$REPO/actions/runs/$R" -q '[.event,.head_branch,.head_repository.full_name,.path,.conclusion,.head_sha]|join(" ")')
case "$EV" in push|workflow_dispatch) ;; *) echo "refusing: run $R was started by '$EV'" >&2; exit 1;; esac
[ "$BR $FROM $FILE $STATE" = "main $REPO $WF success" ] || { echo "refusing: run $R is $FROM $BR $FILE $STATE" >&2; exit 1; }
git -C "$HERE" merge-base --is-ancestor "$SHA" main || { echo "refusing: $SHA isn't a commit on this box's main" >&2; exit 1; }
