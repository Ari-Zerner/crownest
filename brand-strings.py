#!/usr/bin/env python3
"""Firefox -> CrowNest in the app's own text, every language (run by rebrand.sh from the upstream checkout's root).
Kept as Firefox: text that means Mozilla's Firefox itself (the browser on Ari's computer, Sync, Mozilla's terms)."""
import pathlib, re, sys
RES = pathlib.Path('mobile/android/fenix/app/src/main/res')
KEEP = re.compile(r'^(sign_in_instructions|sign_in_create_account_text|synced_tabs_no_tabs|fxa_received_tab_channel_description'
                  r'|sync_connect_device_dialog|sync_send_tab_empty_state_description|onboarding_redesign_sync_title'
                  r'|.*tou_body.*link_text|profiler_filter_.*)$')
EL = re.compile(r'(<!--.*?-->)|(<string\b[^>]*?\bname="([^"]+)"[^>]*>)(.*?)(</string>)', re.S)
done = {}
def sub(m):
    if m[1] or KEEP.match(m[3]): return m[0]
    t = m[4].replace('Firefox', 'CrowNest')
    if t != m[4]: done.setdefault(path.parent.name, set()).add(m[3])
    return m[2] + t + m[5]
for path in sorted(RES.glob('values*/*strings.xml')):
    s = path.read_text(encoding='utf-8'); n = EL.sub(sub, s)
    if n != s: path.write_text(n, encoding='utf-8')
en = done.get('values', set())
# These name the app in popups and prompts; if upstream renames them, fail rather than ship "Firefox" again.
missing = {'firefox', 'app_name_firefox', 'firefox_suggest_header', 'nimbus_notification_default_browser_text'} - en
if missing or len(en) < 50: sys.exit(f'brand-strings: expected strings not found: {sorted(missing)} ({len(en)} changed)')
print(f'brand-strings: {len(en)} English strings, {len(done)} languages')
