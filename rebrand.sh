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
# App name (release channel). The home screen says "Browser" (below, keel_app_label) like Keel's other apps (Ari, #browser 6663);
# app_name stays CrowNest because about 40 sentences inside the app are built from it.
S=$F/src/release/res/values/static_strings.xml
grep -n 'app_name' $S
perl -pi -e 's#(<string name="app_name"[^>]*>)[^<]*(</string>)#${1}CrowNest${2}#' $S
grep -q '>CrowNest</string>' $S
python3 "$K/brand-strings.py"   # "Firefox" in popups, settings and notifications
# CrowNest's own icon and wordmarks in place of Firefox's (branding/make.py), including every alternative app icon.
cp -r "$K/branding/out/." "$F/src/"
for f in "$F"/src/main/res/drawable/ic_launcher_foreground_*.xml; do cp "$K/branding/out/main/res/drawable/ic_launcher_foreground.xml" "$f"; done
rep $F/src/main/res/values/colors.xml '<color name="ic_launcher_background">#FDFDFD</color>' '<color name="ic_launcher_background">#CBB2E6</color>'
# The release build overrides it with a dark grey, which hid the crow on the home screen (Ari, #browser 6663).
rep $F/src/release/res/values/colors.xml '<color name="ic_launcher_background">@color/photonInk80</color>' '<color name="ic_launcher_background">#CBB2E6</color>'
# No usage data to Mozilla (Ari, #browser 6596: "Turn it off"). Fixed to off in code, whatever an earlier version saved on the phone;
# TELEMETRY=false also makes the app's metric switches do nothing. Crash reports stay on upstream's default: ask each time.
rep $G "buildConfigField 'boolean', 'TELEMETRY', 'true'" "buildConfigField 'boolean', 'TELEMETRY', 'false'"
T=$F/src/main/java/org/mozilla/fenix/utils/Settings.kt
off() { # property, preference key, default, extra lines
  rep $T "    var $1 by
        booleanPreference(
            appContext.getPreferenceKey(R.string.$2),
            default = $3,
${4:-}        )
" "    var $1: Boolean
        get() = false
        set(value) {}
"
}
off isTelemetryEnabled pref_key_telemetry true
off isMarketingTelemetryEnabled pref_key_marketing_telemetry false
off isDailyUsagePingEnabled pref_key_daily_usage_ping isTelemetryEnabled '            persistDefaultIfNotExists = true,
'
off isExperimentationEnabled pref_key_experimentation_v2 isTelemetryEnabled
# Keel: tabs and browsing trail (trail/). One line in the tab store, one activity, one settings switch; the rest is our own package.
mkdir -p $F/src/main/java/com/arizerner/crownest
cp -r "$K/trail/java/com/arizerner/crownest/trail" $F/src/main/java/com/arizerner/crownest/
cp "$K/trail/res/values/keel_strings.xml" $F/src/main/res/values/
rep $F/src/main/java/org/mozilla/fenix/components/Core.kt '                PictureInPictureMiddleware(),
            )' '                PictureInPictureMiddleware(),
                com.arizerner.crownest.trail.TrailMiddleware(context),
            )'
rep $F/src/main/AndroidManifest.xml '        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"' '        android:icon="@mipmap/ic_launcher"
        android:label="@string/keel_app_label"'
rep $F/src/main/AndroidManifest.xml '    </application>' '        <activity
            android:name="com.arizerner.crownest.trail.PairActivity"
            android:excludeFromRecents="true"
            android:exported="true"
            android:launchMode="singleTop"
            android:theme="@style/Theme.AppCompat.DayNight.Dialog">
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="crownest" android:host="pair" />
            </intent-filter>
        </activity>
    </application>'
rep $F/src/main/res/xml/preferences.xml '            android:key="@string/pref_key_tabs"
            android:title="@string/preferences_tabs" />
' '            android:key="@string/pref_key_tabs"
            android:title="@string/preferences_tabs" />

        <androidx.preference.SwitchPreferenceCompat
            app:iconSpaceReserved="false"
            android:defaultValue="true"
            android:key="@string/pref_key_keel_trail"
            android:summary="@string/keel_trail_summary"
            android:title="@string/keel_trail_title" />
'
# DIST=apk (default): for the Keel app store, which installs and updates it (so no updater inside).
# DIST=play: the AAB for Google Play (a backup only); arm64 only, as the APK already is through upstream's splits.
DIST=${DIST:-apk}
if [ "$DIST" = play ]; then
  rep $G '        targetSdk config.targetSdkVersion
' '        targetSdk config.targetSdkVersion
        ndk { abiFilters "arm64-v8a" }
'
  rep $G 'enable = !isAppBundle' 'enable = false'   # Gradle refuses splits next to abiFilters
fi
echo "rebrand: ok ($DIST)"
