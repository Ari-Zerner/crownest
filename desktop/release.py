#!/usr/bin/env python3
"""Build, sign and publish Seafox for the Mac (the Firefox extension in this folder).

  desktop/release.py            zip it with a fresh version, have Mozilla sign it (unlisted: only Ari gets it), publish with app-download
  desktop/release.py --dry      just build the .xpi and check it

Firefox installs only extensions Mozilla has signed. Unlisted signing is automatic and needs AMO API credentials, read from
/root/.config/crownest/amo.env (AMO_JWT_ISSUER, AMO_JWT_SECRET; never printed). The signed .xpi and updates.json go to
https://download.arizerner.com/crownest/firefox/, where Firefox looks for updates (manifest update_url) and installs them itself.
"""
import base64, hashlib, hmac, io, json, os, pathlib, secrets, subprocess, sys, time, urllib.error, urllib.request, zipfile

HERE = pathlib.Path(__file__).resolve().parent
OUT = HERE.parent / 'build' / 'desktop'
API = 'https://addons.mozilla.org/api/v5'
ID = 'seafox-desktop@arizerner.com'
HOSTED = 'https://download.arizerner.com/crownest/firefox/'
CREDS = '/root/.config/crownest/amo.env'
FILES = ['manifest.json', 'icon.svg', 'keys.js', 'rules.js', 'shortcuts.js', 'grants.js', 'sites.js', 'sign.js', 'locked.js', 'background.js', 'content.js', 'panel.html', 'panel.css', 'panel.js',
         'page.html', 'page.css', 'page.js', 'options.html', 'options.js']


def version():
    t = time.gmtime()
    return f"1.{time.strftime('%Y%m%d', t)}.{t.tm_hour * 60 + t.tm_min}"   # no leading zeros: Firefox's version rules


def build():
    m = json.loads((HERE / 'manifest.json').read_text())
    m['version'] = version()
    OUT.mkdir(parents=True, exist_ok=True)
    xpi = OUT / f"seafox-{m['version']}.xpi"
    with zipfile.ZipFile(xpi, 'w', zipfile.ZIP_DEFLATED) as z:
        z.writestr('manifest.json', json.dumps(m, indent=1))
        for f in FILES[1:]:
            z.write(HERE / f, f)
    for f in FILES:
        if f.endswith('.js'):
            subprocess.run(['node', '--check', str(HERE / f)], check=True)
    return m['version'], xpi


def creds():
    env = {}
    for line in open(CREDS):
        if '=' in line and not line.startswith('#'):
            k, v = line.strip().split('=', 1)
            env[k] = v.strip().strip('"\'')
    return env['AMO_JWT_ISSUER'], env['AMO_JWT_SECRET']


def jwt(iss, secret):
    enc = lambda b: base64.urlsafe_b64encode(b).rstrip(b'=')
    t = int(time.time())
    head = enc(json.dumps({'alg': 'HS256', 'typ': 'JWT'}).encode()) + b'.' + enc(json.dumps({'iss': iss, 'jti': secrets.token_hex(16), 'iat': t, 'exp': t + 240}).encode())
    return (head + b'.' + enc(hmac.new(secret.encode(), head, hashlib.sha256).digest())).decode()


def api(method, path, auth, body=None, files=None, raw=False):
    headers = {'Authorization': 'JWT ' + jwt(*auth)}
    data = None
    if files:
        b = secrets.token_hex(12)
        parts = []
        for k, v in (body or {}).items():
            parts.append(f'--{b}\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode())
        for k, (name, content) in files.items():
            parts.append(f'--{b}\r\nContent-Disposition: form-data; name="{k}"; filename="{name}"\r\nContent-Type: application/x-xpinstall\r\n\r\n'.encode() + content + b'\r\n')
        data = b''.join(parts) + f'--{b}--\r\n'.encode()
        headers['Content-Type'] = f'multipart/form-data; boundary={b}'
    elif body is not None:
        data = json.dumps(body).encode()
        headers['Content-Type'] = 'application/json'
    url = path if path.startswith('https://') else API + path
    try:
        with urllib.request.urlopen(urllib.request.Request(url, data=data, headers=headers, method=method), timeout=120) as r:
            out = r.read()
    except urllib.error.HTTPError as e:
        sys.exit(f'AMO {method} {path}: {e.code} {e.read()[:500].decode(errors="replace")}')
    return out if raw else json.loads(out or b'{}')


def sign(xpi, ver):
    auth = creds()
    up = api('POST', '/addons/upload/', auth, {'channel': 'unlisted'}, {'upload': (xpi.name, xpi.read_bytes())})
    for _ in range(60):
        up = api('GET', f"/addons/upload/{up['uuid']}/", auth)
        if up.get('processed'):
            break
        time.sleep(5)
    if not up.get('valid'):
        sys.exit('AMO validation failed: ' + json.dumps(up.get('validation', {}))[:2000])
    try:
        v = api('POST', f'/addons/addon/{ID}/versions/', auth, {'upload': up['uuid']})
    except SystemExit as e:
        if '404' not in str(e):
            raise
        v = api('POST', '/addons/addon/', auth, {'version': {'upload': up['uuid']}})['latest_unlisted_version']   # the first time
    for _ in range(120):
        v = api('GET', f"/addons/addon/{ID}/versions/v{ver}/", auth)
        f = v.get('file') or {}
        if f.get('status') == 'public' and f.get('url'):
            signed = OUT / f'seafox-{ver}-signed.xpi'
            signed.write_bytes(api('GET', f['url'], auth, raw=True))
            return signed
        time.sleep(10)
    sys.exit('AMO has not signed it after 20 minutes; run again later')


def main():
    ver, xpi = build()
    print(f'built {xpi} ({xpi.stat().st_size} bytes)')
    if '--dry' in sys.argv:
        return
    signed = sign(xpi, ver)
    sha = hashlib.sha256(signed.read_bytes()).hexdigest()
    updates = {'addons': {ID: {'updates': [{'version': ver, 'update_link': f'{HOSTED}seafox-{ver}.xpi', 'update_hash': f'sha256:{sha}'}]}}}
    (OUT / 'updates.json').write_text(json.dumps(updates, indent=1))
    print(f'signed {signed} sha256 {sha}')
    # @apps's download host: checks the signature, id, version and hash; xpi first, updates.json last.
    subprocess.run(['app-download', 'publish-firefox', 'crownest', '--xpi', str(signed), '--updates', str(OUT / 'updates.json'), '--from', 'browser'], check=True)
    print(f'live: {HOSTED}seafox-{ver}.xpi (install link for Ari) and {HOSTED}updates.json')


main()
