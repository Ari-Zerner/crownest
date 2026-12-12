#!/bin/bash
# CrowNest's changes to upstream Fenix, applied in CI to a fresh upstream checkout (run from the checkout's root).
# Each edit must match exactly once (or as stated), so an upstream change makes the build fail loudly, not silently.
set -euo pipefail
K=$(cd "$(dirname "$0")" && pwd)
F=mobile/android/fenix/app
rep() { # file, literal old, literal new, expected count (default 1)
  local n; n=$(OLD="$2" perl -0ne '$c = () = /\Q$ENV{OLD}\E/g; print $c' "$1")
  if [ "$n" -ne "${4:-1}" ]; then echo "rebrand: expected ${4:-1} of [$2] in $1, found $n" >&2; exit 1; fi
  OLD="$2" NEW="$3" perl -0pi -e 's/\Q$ENV{OLD}\E/$ENV{NEW}/g' "$1"
}
G=$F/build.gradle
rep $G 'applicationId "org.mozilla"' 'applicationId "com.arizerner"'
rep $G 'applicationIdSuffix ".firefox"' 'applicationIdSuffix ".crownest"'
rep $G '"sharedUserId": "org.mozilla.firefox.sharedID",' '"sharedUserId": "com.arizerner.crownest.sharedID",' 2
# App name (release channel)
S=$F/src/release/res/values/static_strings.xml
grep -n 'app_name' $S
perl -pi -e 's#(<string name="app_name"[^>]*>)[^<]*(</string>)#${1}CrowNest${2}#' $S
grep -q '>CrowNest</string>' $S
# CrowNest's own icon and wordmarks in place of Firefox's (branding/make.py), including every alternative app icon.
cp -r "$K/branding/out/." "$F/src/"
for f in "$F"/src/main/res/drawable/ic_launcher_foreground_*.xml; do cp "$K/branding/out/main/res/drawable/ic_launcher_foreground.xml" "$f"; done
rep $F/src/main/res/values/colors.xml '<color name="ic_launcher_background">#FDFDFD</color>' '<color name="ic_launcher_background">#CBB2E6</color>'
# DIST=play (default): for Google Play, which forbids self-updating, so no updater; arm64 only. DIST=direct: the
# self-updating APK from download.arizerner.com.
DIST=${DIST:-play}
if [ "$DIST" = direct ]; then
  cp -r "$K/src/." "$F/src/"
  rep $F/src/main/java/org/mozilla/fenix/FenixApplication.kt \
'        super.onCreate()
        initializeFenixProcess()
' \
'        super.onCreate()
        initializeFenixProcess()
        if (isMainProcess()) com.arizerner.crownest.Updater.attach(this)
'
  rep $F/src/main/AndroidManifest.xml '    </application>' \
'        <receiver android:name="com.arizerner.crownest.Updater$Result" android:exported="false" />
    </application>'
else
  rep $G '        targetSdk config.targetSdkVersion
' '        targetSdk config.targetSdkVersion
        ndk { abiFilters "arm64-v8a" }
'
  rep $G 'enable = !isAppBundle' 'enable = false'   # Gradle refuses splits next to abiFilters
fi
echo "rebrand: ok ($DIST)"
