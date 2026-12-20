#!/usr/bin/env python3
"""Before signing: does this APK hold what this repo says, and nothing new at its edges? Compares the built-in extension with
git at the build's commit, and the permissions and exported components with the last signed release.
  apk-check.py NEW.apk COMMIT [LAST.apk]     exit 1 and a list if something differs
A deliberate new permission or exported component: APK_CHANGES_OK=1 ./publish.sh RUN, after reading the list."""
import os, pathlib, re, subprocess, sys, zipfile
REPO = pathlib.Path(__file__).resolve().parent.parent
PRE = 'assets/extensions/seafox/'
run = lambda *a: subprocess.run(a, check=True, capture_output=True).stdout


def extension(apk, commit):
    version = re.compile(rb'"version": "[0-9.]+"')   # CI writes the build's number into the manifest
    names = run('git', '-C', str(REPO), 'ls-tree', '-r', '--name-only', commit, 'extension/').decode().split('\n')[:-1]
    want = {n.removeprefix('extension/'): run('git', '-C', str(REPO), 'show', f'{commit}:{n}') for n in names}
    with zipfile.ZipFile(apk) as z:
        got = {n.removeprefix(PRE): z.read(n) for n in z.namelist() if n.startswith(PRE) and not n.endswith('/')}
    for d in (want, got):
        if 'manifest.json' in d:
            d['manifest.json'] = version.sub(b'"version": ""', d['manifest.json'])
    return [f'extension file {n} differs from git' for n in sorted(want.keys() | got.keys()) if want.get(n) != got.get(n)]


def edges(apk):
    out, comp, name = set(), None, None
    for l in run('aapt', 'dump', 'xmltree', str(apk), 'AndroidManifest.xml').decode(errors='replace').splitlines():
        e = re.match(r'\s*E: ([\w-]+)', l)
        if e:
            comp, name = e[1], None
        n = re.search(r'A: android:name\(\w+\)="([^"]+)"', l)
        if n and name is None:
            name = n[1]
            if comp and comp.startswith('uses-permission'):
                out.add(f'permission {name}')
        if re.search(r'A: android:exported\(\w+\)=\(type 0x12\)0x(ffffffff|1)\b', l):
            out.add(f'exported {comp} {name or l.strip()}')
    return out


new, commit = sys.argv[1], sys.argv[2]
bad = extension(new, commit)
if len(sys.argv) > 3:
    had, has = edges(sys.argv[3]), edges(new)
    assert has, 'no permissions or components read from the APK'
    bad += [] if os.environ.get('APK_CHANGES_OK') == '1' else [f'new: {x}' for x in sorted(has - had)]
for b in bad:
    print('refusing to sign:', b, file=sys.stderr)
sys.exit(bool(bad))
