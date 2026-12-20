---
name: seafox-release
description: Build and publish a new Seafox for Ari's phone (commit, CI build, watcher, sign and publish, update card). Use whenever a change under trail/, extension/, branding/ or rebrand.sh is ready to ship.
---
1. Check first: `bash -n rebrand.sh`, `node --check` on changed JS, `node tools/locked-test.js` and `node tools/sign-test.js`, `python3 hub/test_hub.py` if hub/ changed. If extension/ changed, run the real Firefox tests in a free bigbox sandbox (~2-3 min each): `tools/firefox-test/go.sh` (pages loaded while running, site sign) and `tools/firefox-test/cold.sh` (a link from another app while Seafox is closed: what Ari usually does, and what node and go.sh can't show). There's no Kotlin compiler here; CI's `rules` job runs trail/test.
2. If the app needs a hub change, send the commit to @ops for review and install. Gate new command kinds behind a word in the phone's `can` list, so an older app never gets one.
3. Commit and push. Only the paths listed in .github/workflows/build.yml start a build; `[skip ci]` in the message prevents one.
4. `build-time start "WHAT" --kind other --est 17m --from browser`, wait about 12 s, then `./watch-build.sh "what" BUILDTIME_ID SHA`. It wakes this session when the build ends.
5. Green: `build-time done ID`, `./publish.sh RUN` (it refuses a build that isn't ours or has new permissions or exported components: read the list, then `APK_CHANGES_OK=1` if they're meant), then `keel-chat post --action '{"kind":"apps","app":"crownest"}' browser "Seafox update: ..."` (short, what Ari will notice).
6. `seafox-tabs status` shows which version the phone runs. Say "on your phone" only once it does. To be woken when it does: edit the message in `/root/.cache/crownest/wait-phone.sh`, then `systemctl stop seafox-wait-phone; systemd-run -q --unit=seafox-wait-phone --setenv=HOME=/root --setenv=PATH="$PATH" /root/.cache/crownest/wait-phone.sh CODE`.

Cancelling a build: `systemctl stop crownest-build-RUN.service`, `gh run cancel RUN -R Ari-Zerner/crownest`, `build-time cancel ID` (not `done`, which skews the estimates).
