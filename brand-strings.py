#!/usr/bin/env python3
"""Firefox -> Seafox in all of the app's text, every language, Firefox's own and its components' (run by rebrand.sh from the upstream
checkout's root). No exceptions (Ari, #browser 6784: "Please make sure ALL references to Firefox are replaced with Seafox"); web
addresses such as firefox.com/pair are lower case and stay working."""
import pathlib, re, sys
RES = pathlib.Path('mobile/android/fenix/app/src/main/res')
EL = re.compile(r'(<!--.*?-->)|(<string\b[^>]*?\bname="([^"]+)"[^>]*>)(.*?)(</string>)', re.S)
done = {}; ac = set()
def sub(m):
    if m[1]: return m[0]
    t = m[4].replace('Firefox', 'Seafox')
    if t != m[4]: done.setdefault(path.parent.name, set()).add(m[3]) if path.is_relative_to(RES) else ac.add('/'.join(path.parts[4:6]))
    return m[2] + t + m[5]
AC = pathlib.Path('mobile/android/android-components/components')
for path in sorted(RES.glob('values*/*strings.xml')) + sorted(AC.glob('*/*/src/main/res/values*/*strings.xml')):
    s = path.read_text(encoding='utf-8'); n = EL.sub(sub, s)
    if n != s: path.write_text(n, encoding='utf-8')
en = done.get('values', set())
# These name the app in popups and prompts; if upstream renames them, fail rather than ship "Firefox" again.
missing = {'firefox', 'app_name_firefox', 'firefox_suggest_header', 'nimbus_notification_default_browser_text'} - en
if missing or len(en) < 50: sys.exit(f'brand-strings: expected strings not found: {sorted(missing)} ({len(en)} changed)')
print(f'brand-strings: {len(en)} English strings, {len(done)} languages; components: {len(ac)}')
