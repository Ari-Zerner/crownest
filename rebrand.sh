#!/bin/bash
# Seafox's (was CrowNest) changes to upstream Fenix, applied in CI to a fresh upstream checkout (run from the checkout's root).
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
# App name (release channel): Seafox everywhere, home screen included (Ari, #browser 6754: "keeping the Firefox connection with Keel's nautical flavor"). Package and repo keep the old name crownest.
S=$F/src/release/res/values/static_strings.xml
grep -n 'app_name' $S
perl -pi -e 's#(<string name="app_name"[^>]*>)[^<]*(</string>)#${1}Seafox${2}#' $S
grep -q '>Seafox</string>' $S
python3 "$K/brand-strings.py"   # every "Firefox" in the app's text (Ari, #browser 6784: "ALL references")
python3 "$K/branding/palette.py" apply mobile/android/android-components/components/ui/colors   # sea foam, not purple (Ari, #browser 6927)
# Text written into code rather than string files: the marketing-consent onboarding page's Spanish, French and German.
M=$F/src/main/java/org/mozilla/fenix/onboarding/view/MarketingDataOnboardingPage.kt
grep -q '"Ayude a Firefox a crecer"' $M || { echo "rebrand: marketing page text moved" >&2; exit 1; }
perl -pi -e 's/Firefox(?!Theme)/Seafox/g' $M
# Seafox's own icon and wordmarks in place of Firefox's (branding/make.py), including every alternative app icon.
cp -r "$K/branding/out/." "$F/src/"
for f in "$F"/src/main/res/drawable/ic_launcher_foreground_*.xml; do cp "$K/branding/out/main/res/drawable/ic_launcher_foreground.xml" "$f"; done
rep $F/src/main/res/values/colors.xml '<color name="ic_launcher_background">#FDFDFD</color>' '<color name="ic_launcher_background">#C9E9F2</color>'
# The release build overrides it with a dark grey, which hid the crow on the home screen (Ari, #browser 6663).
rep $F/src/release/res/values/colors.xml '<color name="ic_launcher_background">@color/photonInk80</color>' '<color name="ic_launcher_background">#C9E9F2</color>'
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
# No "N trackers blocked" pill in the tab view or on the home screen (Ari, #browser 7301: "I don't need the "N trackers blocked" message").
off showPrivacyReportInTabManager pref_key_privacy_report_tab_manager true
off showPrivacyReportFeature pref_key_privacy_report '{ homescreenSections[HomeScreenSection.PRIVACY_REPORT] == true }'
# Nicer defaults (Ari, #browser 6739: "make the UX nicer where you can"). Defaults only: each stays a switch in Settings.
# Every tab stays in the tab grid: no "inactive tabs" section folding away tabs unused for 2 weeks (Ari #browser: they showed when swiping but not in the grid, with no way to close them).
rep $T '            appContext.getPreferenceKey(R.string.pref_key_inactive_tabs),
            default = true,' '            appContext.getPreferenceKey(R.string.pref_key_inactive_tabs),
            default = false,'
rep $F/src/main/res/xml/tabs_preferences.xml '            android:defaultValue="true"
            android:key="@string/pref_key_inactive_tabs"' '            android:defaultValue="false"
            android:key="@string/pref_key_inactive_tabs"'
# Opening Seafox goes back to the last tab, as Chrome does (Firefox shows the homepage after 4 idle hours).
rep $T '            default = { openingScreenDefault == OpeningScreenOption.HOMEPAGE_FOUR_HOURS },' '            default = { false },'
rep $T '            default = { openingScreenDefault == OpeningScreenOption.LAST_TAB },' '            default = { true },'
# No sponsored tiles, stories or search suggestions, and no Pocket stories on the new-tab page.
rep $T '            defaultValue = { homescreenSections[HomeScreenSection.POCKET] == true },' '            defaultValue = { false },'
rep $T '            defaultValue = { homescreenSections[HomeScreenSection.POCKET_SPONSORED_STORIES] == true },' '            defaultValue = { false },'
rep $T '            key = appContext.getPreferenceKey(R.string.pref_key_enable_contile),
            default = true,' '            key = appContext.getPreferenceKey(R.string.pref_key_enable_contile),
            default = false,'
rep $T '            key = appContext.getPreferenceKey(R.string.pref_key_show_sponsored_suggestions),
            defaultValue = { enableFxSuggest },' '            key = appContext.getPreferenceKey(R.string.pref_key_show_sponsored_suggestions),
            defaultValue = { false },'
# Links go to an installed app that handles them (a web app from the home screen, YouTube…), as they did with Chrome (Ari, #browser 6735), without Firefox's "open in app?" prompt each time.
rep $T '                    true -> appContext.getString(R.string.pref_key_open_links_in_apps_ask)' '                    true -> appContext.getString(R.string.pref_key_open_links_in_apps_always)'
# Firefox's fox pictures (error pages, empty states, AI and alert screens) become the Seafox badge.
for d in fox_ai_on_state fox_exclamation_alert fox_expressive_face_tail expressive_firefox illustration_fox_box_inside_light; do
  test -f "$F/src/main/res/drawable/$d.xml" || { echo "rebrand: $d.xml is gone upstream" >&2; exit 1; }
  cp "$K/branding/out/main/res/drawable/ic_firefox.xml" "$F/src/main/res/drawable/$d.xml"
done
# Keel: tabs and browsing trail (trail/). One line in the tab store, one activity, one settings switch; the rest is our own package.
mkdir -p $F/src/main/java/com/arizerner/seafox
cp -r "$K/trail/java/com/arizerner/seafox/trail" $F/src/main/java/com/arizerner/seafox/
cp "$K/trail/res/values/keel_strings.xml" $F/src/main/res/values/
cp "$K/trail/res/values/keel_styles.xml" $F/src/main/res/values/
# Seafox's built-in extension (extension/): PDF text view, pages shown to Keel and Keel's changes to them.
mkdir -p $F/src/main/assets/extensions
cp -r "$K/extension" $F/src/main/assets/extensions/seafox
rep $F/src/main/java/org/mozilla/fenix/components/Core.kt '                WebCompatFeature.install(it)
' '                WebCompatFeature.install(it)
                com.arizerner.seafox.trail.SeafoxExtension.install(it, context)
                com.arizerner.seafox.trail.MenuLayout.init(context)
'
# Menu items (Ari, #browser 7565: reorder/hide): the tools section follows Ari's order (trail/MenuLayout.kt). Firefox's own
# section customizing (long-press the menu) is switched on too.
MC=$F/src/main/java/org/mozilla/fenix/components/menu
rep $MC/configuration/BrowserMenuConfiguration.kt '                    id = TOOLS_GROUP_ID,
                    presentationMode = Row,
                    items =
                        listOf(' '                    id = TOOLS_GROUP_ID,
                    presentationMode = Row,
                    items =
                        com.arizerner.seafox.trail.MenuLayout.tools(listOf('
rep $MC/configuration/BrowserMenuConfiguration.kt '                            Bookmark,
                            FindInPage,
' '                            Bookmark,
                            FenixMenuItem.KeelLater,
                            FindInPage,
'
rep $MC/configuration/BrowserMenuConfiguration.kt '                                    Print,
                                )
                            ),
                        ),' '                                    Print,
                                )
                            ),
                        )),'
rep $F/src/main/java/org/mozilla/fenix/utils/Settings.kt 'getPreferenceKey(R.string.pref_key_enable_menu_customization_screen),
            default = { false },' 'getPreferenceKey(R.string.pref_key_enable_menu_customization_screen),
            default = { true },'
rep $F/src/main/java/org/mozilla/fenix/components/Core.kt '                PictureInPictureMiddleware(),
            )' '                PictureInPictureMiddleware(),
                com.arizerner.seafox.trail.TrailMiddleware(context),
            )'
rep $F/src/main/AndroidManifest.xml '    </application>' '        <activity
            android:name="com.arizerner.seafox.trail.PairActivity"
            android:excludeFromRecents="true"
            android:exported="true"
            android:launchMode="singleTop"
            android:theme="@style/Theme.AppCompat.DayNight.Dialog">
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="crownest" android:host="pair" />
                <data android:scheme="seafox" android:host="pair" />
            </intent-filter>
        </activity>
        <activity
            android:name="com.arizerner.seafox.trail.PrivatePageActivity"
            android:exported="true"
            android:excludeFromRecents="true"
            android:noHistory="true"
            android:theme="@android:style/Theme.NoDisplay">
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="seafox" android:host="p" />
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
# versionCode from CI's clock (-PversionCode, minutes since 2026-12-13 on top of upstream's last code), not upstream's
# generator: its value came back unchanged from Gradle's cache on two builds an hour apart (2016201842 twice, 2026-12-13).
rep $G '                def versionCodeOverride = Config.generateFennecVersionCode(abi)' '                def versionCodeOverride = project.hasProperty("versionCode") ? (project.property("versionCode") as Integer) : Config.generateFennecVersionCode(abi)'
# Usage records for Keel, never Mozilla (Ari, #browser 6895: "redesign the UI based on how I actually interact with the browser,
# so make sure you're logging"; trail/UsageUploader.kt). Firefox's own Glean records keep running while "Share tabs with Keel" is on,
# and their uploader hands each ping to the signed Keel sync instead of the network. Everything else stays off: Mozilla's crash
# pings (isTelemetryEnabled stays false), marketing, experiments.
rep $F/src/main/java/org/mozilla/fenix/components/GleanHelper.kt '                ConceptFetchHttpUploader(
                    lazy(LazyThreadSafetyMode.NONE) { client },
                    supportsOhttp = true,
                ),' '                com.arizerner.seafox.trail.UsageUploader(applicationContext),'
rep $F/src/main/java/org/mozilla/fenix/FenixApplication.kt '            initializeGlean(this, logger, components.settings.isTelemetryEnabled, components.core.client)' '            initializeGlean(this, logger, com.arizerner.seafox.trail.Trail.get(this).usageOn(), components.core.client)'
# The toolbar's shortcut button is Share, as in Chrome (Ari shares from the menu far more than opening tabs from the toolbar; Ari #browser:
# "ways Firefox feels clunky compared to Chrome"). Firefox saves its first default, so phones that have New tab saved switch once.
rep $T '            key = appContext.getPreferenceKey(R.string.pref_key_toolbar_simple_shortcut),
            default = { ShortcutType.NEW_TAB.value },' '            key = appContext.getPreferenceKey(R.string.pref_key_toolbar_simple_shortcut),
            default = { ShortcutType.SHARE.value },'
rep $F/src/main/java/org/mozilla/fenix/FenixApplication.kt '            initializeGlean(this, logger, com.arizerner.seafox.trail.Trail.get(this).usageOn(), components.core.client)' '            initializeGlean(this, logger, com.arizerner.seafox.trail.Trail.get(this).usageOn(), components.core.client)
            components.settings.run {
                if (!preferences.getBoolean("seafox_share_shortcut", false)) {
                    if (toolbarSimpleShortcutKey == org.mozilla.fenix.settings.ShortcutType.NEW_TAB.value) {
                        toolbarSimpleShortcutKey = org.mozilla.fenix.settings.ShortcutType.SHARE.value
                    }
                    preferences.edit().putBoolean("seafox_share_shortcut", true).apply()
                }
            }'
# Tab groups live in the tab grid as group tiles, as in Chrome (Ari, #browser 7940: "Groups should show up in the grid like Chrome
# does, not in a separate page"). Firefox's "closed" groups vanished from the grid while their tabs stayed open (still reached by
# swiping the toolbar); here every group keeps its tile, "Close group" asks to close the group's tabs, and there is no Groups page.
TT=$F/src/main/java/org/mozilla/fenix/tabstray
rep $TT/data/TabsSnapshotMapper.kt '                if (!assignedGroup.metaData.closed) {
                    normalTabCount++
                }' '                normalTabCount++'
rep $TT/data/TabsSnapshotMapper.kt '    if (!assignedGroup.metaData.closed && assignedGroup.metaData.id !in groupsIncludedInNormalItems) {' '    if (assignedGroup.metaData.id !in groupsIncludedInNormalItems) {'
rep $TT/redux/middleware/TabStorageMiddleware.kt '                scope.launch { tabDataCoordinator.closeTabGroup(tabGroupId = action.group.id) }' '                mainScope.launch { store.dispatch(TabGroupAction.DeleteClicked(action.group)) }'
rep $TT/ui/tabstray/TabsTray.kt '    val shouldShowTabGroupsPage = state.config.tabGroupsEnabled' '    val shouldShowTabGroupsPage = false'
rep $TT/ui/banner/TabsTrayBanner.kt '                shouldShowTabGroupsPage = state.config.tabGroupsEnabled,' '                shouldShowTabGroupsPage = false,'
# A group left with one tab turns back into a plain tab (Ari, #browser 2026-12-22: "Tab groups should automatically ungroup when they
# have only one tab"); trail/LoneTabGroups.kt has the rule, trail/LoneTabGroupWatch.kt follows the tab data from app start.
rep $F/src/main/java/org/mozilla/fenix/FenixApplication.kt '        components.tabDataCoordinator.initialize()' '        components.tabDataCoordinator.initialize()
        com.arizerner.seafox.trail.LoneTabGroupWatch.start(components.tabDataCoordinator, applicationScope)'
# Off-history tabs get their own section at the top of the tab grid (Ari, #browser 7940: "it should be clearer when a tab is
# off-history, maybe a separate section like private tabs get"). It is Firefox's inactive-tabs section, retitled and open by
# default (Seafox turns inactive tabs off): no auto-close prompt or tip; its close-all button closes the off-history tabs.
rep $TT/data/TabsSnapshotMapper.kt '            inactiveTabsEnabled && displayTab.inactive -> inactiveTabs.add(displayTab)' '            com.arizerner.seafox.trail.QuietTabs.isQuiet(tab.id) -> inactiveTabs.add(displayTab)'
NTP=$TT/ui/tabpage/NormalTabsPage.kt
rep $NTP '                        expanded = inactiveTabsState.isExpanded,' '                        expanded = !inactiveTabsState.isExpanded,'
rep $NTP '                        showAutoCloseDialog = showAutoCloseDialog,' '                        showAutoCloseDialog = false,'
rep $NTP '                        showCFR = shouldShowInactiveTabsCFR,' '                        showCFR = false,'
rep $NTP '                        onHeaderClick = onInactiveTabsHeaderClick,' '                        onHeaderClick = { onInactiveTabsHeaderClick(!it) },'
rep $TT/controller/TabManagerController.kt '        browserStore.state.potentialInactiveTabs
            .map { it.id }' '        browserStore.state.tabs
            .filter { !it.content.private && com.arizerner.seafox.trail.QuietTabs.isQuiet(it.id) }
            .map { it.id }'
STR=$F/src/main/res/values/strings.xml
rep $STR '    <string name="inactive_tabs_title">Inactive tabs</string>' '    <string name="inactive_tabs_title">Off-history tabs</string>'
rep $STR '    <string name="inactive_tabs_delete_all">Close all inactive tabs</string>' '    <string name="inactive_tabs_delete_all">Close all off-history tabs</string>'
rep $STR '    <string name="inactive_tabs_expand_content_description">Expand inactive tabs</string>' '    <string name="inactive_tabs_expand_content_description">Expand off-history tabs</string>'
rep $STR '    <string name="inactive_tabs_collapse_content_description">Collapse inactive tabs</string>' '    <string name="inactive_tabs_collapse_content_description">Collapse off-history tabs</string>'
# Long press on the tab grid's + button: New off-history tab / New private tab (Ari, #browser 2026-12-19:
# "Let's do it as long press on the + tab button instead, and also allow that to open private"; trail/NewTabChooser.kt).
rep $TT/ui/fab/TabManagerFloatingToolbar.kt '    FloatingActionButton(
        modifier = Modifier.testTag(TabsTrayTestTag.FAB),
        icon = {
            Icon(' '    var seafoxNewTabMenu by remember { mutableStateOf(false) }
    val seafoxChooser = state.selectedPage == Page.NormalTabs || state.selectedPage == Page.PrivateTabs
    FloatingActionButton(
        modifier = Modifier.testTag(TabsTrayTestTag.FAB)
            .then(if (seafoxChooser) com.arizerner.seafox.trail.longPress { seafoxNewTabMenu = true } else Modifier),
        icon = {
            com.arizerner.seafox.trail.NewTabChooser(
                seafoxNewTabMenu, { seafoxNewTabMenu = false }, onOpenNewNormalTabClicked, onOpenNewPrivateTabClicked,
            )
            Icon('
# A private page's tab shows, copies and shares its own seafox://p/ID link (Ari, #browser: "Why can't the address be the
# seafox:// link?"); the engine loads https://seafox.arizerner.com/p/ID underneath (trail/TrailRules.privateLink).
BTM=$F/src/main/java/org/mozilla/fenix/components/toolbar/BrowserToolbarMiddleware.kt
rep $BTM '                URLStringUtils.toDisplayUrl(originalUrl)' '                com.arizerner.seafox.trail.TrailRules.privateLink(originalUrl.toString()) ?: URLStringUtils.toDisplayUrl(originalUrl)'
rep $BTM '                val url = selectedTab?.readerState?.activeUrl ?: selectedTab?.content?.url' '                val url = (selectedTab?.readerState?.activeUrl ?: selectedTab?.content?.url)
                    ?.let { com.arizerner.seafox.trail.TrailRules.privateLink(it) ?: it }'
rep $F/src/main/java/org/mozilla/fenix/components/usecases/ShareUseCases.kt '                    id = id,
                    url = url,
                    title = title,
                    text = text,' '                    id = id,
                    url = com.arizerner.seafox.trail.TrailRules.privateLink(url) ?: url,
                    title = title,
                    text = text,'
# Off-history tabs (Ari, #browser 6821/6823; trail/QuietTabs.kt): normal logins, nothing saved to history, autofill, the home
# page, Recently closed or Keel. A switch in the menu's More list, a "Off-history tab" home-screen shortcut, a mark in the tabs list.
MC=$F/src/main/java/org/mozilla/fenix/components/menu
rep $MC/configuration/FenixMenuItem.kt '    data object MoveToNormalTabs : FenixMenuItem
' '    data object MoveToNormalTabs : FenixMenuItem

    /** Seafox: keep the current tab out of history (com.arizerner.seafox.trail.QuietTabs). */
    data object KeelQuietTab : FenixMenuItem

    /** Seafox: follow this site in the reader app (com.arizerner.seafox.trail.ReaderMenuItemProvider). */
    data object KeelReader : FenixMenuItem

    /** Seafox: ask Keel about this page (com.arizerner.seafox.trail.PageMenuItemProvider). */
    data object KeelAsk : FenixMenuItem

    /** Seafox: a PDF as plain text (com.arizerner.seafox.trail.PageMenuItemProvider). */
    data object KeelTextView : FenixMenuItem

    /** Seafox: close the tab, keeping it in Bookmarks > Later and on the list Keel gets (com.arizerner.seafox.trail.LaterMenuItemProvider). */
    data object KeelLater : FenixMenuItem
'
rep $MC/configuration/BrowserMenuConfiguration.kt '                                    MoveToNormalTabs,
' '                                    MoveToNormalTabs,
                                    FenixMenuItem.KeelQuietTab,
                                    FenixMenuItem.KeelReader,
                                    FenixMenuItem.KeelAsk,
                                    FenixMenuItem.KeelTextView,
'
rep $MC/MenuItemProvidersFactory.kt '            FenixMenuItem.MoveToNormalTabs ->
' '            FenixMenuItem.KeelAsk, FenixMenuItem.KeelTextView ->
                com.arizerner.seafox.trail.PageMenuItemProvider(
                    context = context.applicationContext,
                    browserStore = browserStore,
                    tabsUseCases = useCases.tabsUseCases,
                    target = target,
                    kind = if (item == FenixMenuItem.KeelAsk) com.arizerner.seafox.trail.PageMenuItemProvider.Kind.ASK
                        else com.arizerner.seafox.trail.PageMenuItemProvider.Kind.TEXT,
                    scope = menuViewScope,
                )

            FenixMenuItem.KeelLater ->
                com.arizerner.seafox.trail.LaterMenuItemProvider(
                    context = context.applicationContext,
                    browserStore = browserStore,
                    tabsUseCases = useCases.tabsUseCases,
                    target = target,
                    scope = menuViewScope,
                )

            FenixMenuItem.KeelReader ->
                com.arizerner.seafox.trail.ReaderMenuItemProvider(
                    browserStore = browserStore,
                    tabsUseCases = useCases.tabsUseCases,
                    target = target,
                    scope = menuViewScope,
                )

            FenixMenuItem.KeelQuietTab ->
                com.arizerner.seafox.trail.QuietTabMenuItemProvider(
                    context = context.applicationContext,
                    browserStore = browserStore,
                    target = target,
                    scope = menuViewScope,
                )

            FenixMenuItem.MoveToNormalTabs ->
'
TI=$F/src/main/java/org/mozilla/fenix/tabstray/ui/tabitems
for f in $TI/TabGridTabItem.kt $TI/TabListTabItem.kt; do
  rep $f 'text = tab.title.take(MAX_URI_LENGTH),' 'text = com.arizerner.seafox.trail.QuietTabs.mark(tab.id, tab.title.take(MAX_URI_LENGTH)),'
done
rep $F/src/main/java/org/mozilla/fenix/ext/BrowserState.kt '    lastOpenedNormalTab(excludedTabIds = excludedTabIds)?.let {' '    lastOpenedNormalTab(excludedTabIds = excludedTabIds + com.arizerner.seafox.trail.QuietTabs.ids.value)?.let {'
rep $F/src/main/AndroidManifest.xml '    </application>' '        <activity
            android:name="com.arizerner.seafox.trail.QuietTabActivity"
            android:excludeFromRecents="true"
            android:exported="false"
            android:noHistory="true"
            android:theme="@android:style/Theme.NoDisplay" />
    </application>'
# Home-screen shortcuts: upstream's point at Firefox's package, so Seafox's did nothing; plus the off-history one.
SC=$F/src/release/res/xml/shortcuts.xml
rep $SC 'android:targetPackage="org.mozilla.firefox"' 'android:targetPackage="com.arizerner.crownest"' 3
rep $SC '</shortcuts>' '    <shortcut
        android:shortcutId="keel_off_history_tab"
        android:enabled="true"
        android:icon="@drawable/ic_static_shortcut_tab"
        android:shortcutShortLabel="@string/keel_quiet_shortcut"
        android:shortcutLongLabel="@string/keel_quiet_shortcut_long">
        <intent
            android:action="android.intent.action.VIEW"
            android:targetPackage="com.arizerner.crownest"
            android:targetClass="com.arizerner.seafox.trail.QuietTabActivity" />
    </shortcut>
</shortcuts>'
# Edge swipes like Chrome (Ari, #browser 7057): the left edge goes back as before; the right edge goes forward when the page has
# somewhere to go forward to (Android reports which edge a back swipe came from). Anywhere else it is the usual back.
H=$F/src/main/java/org/mozilla/fenix/HomeActivity.kt
rep $H '            override fun handleOnBackPressed() {
                if (shouldUsePredictiveBackLongPress()) {' '            // Seafox: true while a back swipe from the right edge is in progress.
            private var fromRightEdge = false

            override fun handleOnBackPressed() {
                if (fromRightEdge) {
                    fromRightEdge = false
                    val tab = components.core.store.state.selectedTab
                    if (tab != null && tab.content.canGoForward &&
                        navHost.navController.currentDestination?.id == R.id.browserFragment
                    ) {
                        components.useCases.sessionUseCases.goForward(tab.id)
                        return
                    }
                }
                if (shouldUsePredictiveBackLongPress()) {'
rep $H '            override fun handleOnBackStarted(backEvent: BackEventCompat) {
' '            override fun handleOnBackStarted(backEvent: BackEventCompat) {
                fromRightEdge = backEvent.swipeEdge == BackEventCompat.EDGE_RIGHT && !isButtonPress(backEvent)
'
rep $H '            override fun handleOnBackCancelled() {
' '            override fun handleOnBackCancelled() {
                fromRightEdge = false
'
# Address shortcuts (Ari, #browser 7315: "az(/|$) expand to arizerner.com/ ... make a general way to do shortcuts"): the phone's own
# list in Settings → Address shortcuts (trail/ShortcutRules.kt), applied to whatever is typed in the address bar before it opens.
rep $F/src/main/java/org/mozilla/fenix/search/BrowserToolbarSearchMiddleware.kt '    private fun handleCommitingUrl(url: String) {
' '    private fun handleCommitingUrl(typed: String) {
        val url = com.arizerner.seafox.trail.PrivatePageActivity.idOf(android.net.Uri.parse(typed.trim()))
            ?.let { "https://${com.arizerner.seafox.trail.TrailRules.HOST}/p/$it" }
            ?: com.arizerner.seafox.trail.Shortcuts.expand(uiContext, typed)
'
rep $F/src/main/AndroidManifest.xml '    </application>' '        <activity
            android:name="com.arizerner.seafox.trail.PanelActivity"
            android:exported="false"
            android:windowSoftInputMode="adjustNothing"
            android:theme="@style/Theme.SeafoxPanel" />
        <activity
            android:name="com.arizerner.seafox.trail.MenuLayoutActivity"
            android:exported="false"
            android:theme="@style/Theme.AppCompat.DayNight.Dialog" />
        <activity
            android:name="com.arizerner.seafox.trail.ShortcutsActivity"
            android:excludeFromRecents="true"
            android:exported="false"
            android:theme="@style/Theme.AppCompat.DayNight.Dialog" />
    </application>'
rep $F/src/main/res/xml/preferences.xml '            android:title="@string/keel_trail_title" />
' '            android:title="@string/keel_trail_title" />

        <androidx.preference.Preference
            app:iconSpaceReserved="false"
            android:key="@string/pref_key_keel_shortcuts"
            android:summary="@string/keel_shortcuts_summary"
            android:title="@string/keel_shortcuts_title">
            <intent
                android:targetPackage="com.arizerner.crownest"
                android:targetClass="com.arizerner.seafox.trail.ShortcutsActivity" />
        </androidx.preference.Preference>

        <androidx.preference.Preference
            app:iconSpaceReserved="false"
            android:key="@string/pref_key_keel_menu"
            android:summary="@string/keel_menu_summary"
            android:title="@string/keel_menu_title">
            <intent
                android:targetPackage="com.arizerner.crownest"
                android:targetClass="com.arizerner.seafox.trail.MenuLayoutActivity" />
        </androidx.preference.Preference>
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
