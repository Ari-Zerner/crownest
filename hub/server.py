#!/usr/bin/env python3
"""Seafox's hub, web side (seafox.arizerner.com; crownest.arizerner.com is its old name). Runs unprivileged and can only:
  - read PUB (root-written): devices.json (paired phones' public keys), commands.json (what each phone should do next)
  - write SPOOL: one file per accepted request, which root's `seafox-tabs ingest` moves into a root-only database
So this process never holds the browsing trail, and root checks every signature again before storing: it's only a mailbox.

  GET  /pair     a static page whose button opens Seafox with the pairing code (the code is in the #fragment: never sent here)
  POST /v1/pair  {code, key, name}: spooled; root checks the single-use code and adds the phone's key
  POST /v1/sync  signed by the phone's key; spooled; answers with that phone's waiting commands
Signature: ECDSA P-256/SHA-256 over "POST\\n/v1/sync\\n<device>\\n<time ms>\\n<sha256 hex of body>"; the time must be within
5 minutes and later than the last one seen from that phone (kept in memory here; root rejects repeats for good)."""
import base64, hashlib, json, os, re, secrets, socket, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

ROOT = os.environ.get('SEAFOX_STATE', '/var/lib/seafox-trail')
PUB, SPOOL = ROOT + '/pub', ROOT + '/spool'
MAX_BODY, MAX_PAIR, SKEW_MS = 1_000_000, 2_000, 300_000
MAX_SPOOL_FILES, MAX_SPOOL_BYTES = 500, 50_000_000
IDLE = 300
SCRIPT = """var c=location.hash.slice(1),a=document.getElementById('go');
if(/^[A-Za-z0-9_-]{22,64}$/.test(c)){a.href='intent://pair?code='+c+'#Intent;scheme=seafox;package=com.arizerner.crownest;end'}
else{a.remove();document.getElementById('t').textContent='This link is incomplete. Ask Keel for a new one.'}"""
PRIVATE = """<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="color-scheme" content="light dark"><meta name="robots" content="noindex"><title>Private page</title>
<style>body{font:18px/1.5 system-ui,sans-serif;max-width:26em;margin:20vh auto;padding:0 1.2em;text-align:center}
a{display:inline-block;background:#590896;color:#fff;text-decoration:none;padding:.8em 1.4em;border-radius:2em;font-weight:600}</style>
<p>This private page opens only in Seafox on Ari's phone.</p>
<p><a href="intent://p/ID#Intent;scheme=seafox;package=com.arizerner.crownest;end">Open in Seafox</a></p></html>"""

PAGE = """<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="color-scheme" content="light dark"><meta name="robots" content="noindex"><title>Connect Seafox</title>
<style>body{font:18px/1.5 system-ui,sans-serif;max-width:26em;margin:20vh auto;padding:0 1.2em;text-align:center}
a{display:inline-block;background:#590896;color:#fff;text-decoration:none;padding:.8em 1.4em;border-radius:2em;font-weight:600}</style>
<p id="t">Connect Seafox to Keel, so Keel can help with your tabs.</p><p><a id="go" href="#">Connect Seafox</a></p>
<script>""" + SCRIPT + """</script></html>"""
CSP = ("default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'; script-src 'sha256-"
       + base64.b64encode(hashlib.sha256(SCRIPT.encode()).digest()).decode() + "'")

PAGE_CSP = CSP.replace("style-src", "img-src data:; style-src")   # /p/ID: Seafox shows its own copy under this, photos inside the page; still no network
MAX_REPLY = 1_200_000   # commands sent at once; a private page with photos comes in parts over several syncs

lock = threading.Lock()
seen, acked, pairs, last = {}, {}, [], [time.monotonic()]


def load(name, default):
    try:
        with open(f'{PUB}/{name}') as f:
            return json.load(f)
    except FileNotFoundError:
        return default


def spool(kind, obj):
    """One complete file or none: written under a dot name, then renamed."""
    with lock:
        sizes = [e.stat().st_size for e in os.scandir(SPOOL) if e.is_file()]
        if len(sizes) >= MAX_SPOOL_FILES or sum(sizes) > MAX_SPOOL_BYTES:
            return False
        name = f'{time.time_ns()}-{kind}-{secrets.token_hex(4)}.json'
        with open(f'{SPOOL}/.{name}', 'w') as f:
            json.dump(obj, f)
            f.flush()
            os.fsync(f.fileno())
        os.rename(f'{SPOOL}/.{name}', f'{SPOOL}/{name}')
        return True


def verify(dev, stamp, sig, body):
    key = load('devices.json', {}).get(dev, {}).get('key')
    if not key:
        return False
    msg = f'POST\n/v1/sync\n{dev}\n{stamp}\n{hashlib.sha256(body).hexdigest()}'.encode()
    try:
        pub = serialization.load_der_public_key(base64.b64decode(key))
        pub.verify(base64.b64decode(sig, validate=True), msg, ec.ECDSA(hashes.SHA256()))
        return True
    except (InvalidSignature, ValueError, TypeError):
        return False


class H(BaseHTTPRequestHandler):
    timeout = 20
    server_version, sys_version = 'seafox', ''

    def log_message(self, *a):
        pass

    def out(self, code, obj=None, html=None, csp=CSP):
        data = html.encode() if html else json.dumps(obj or {}).encode()
        self.send_response(code)
        for k, v in {'Content-Type': 'text/html; charset=utf-8' if html else 'application/json', 'Content-Length': str(len(data)),
                     'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer',
                     'Content-Security-Policy': csp}.items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(data)
        print(f'{self.command} {code} {len(data)}', flush=True)   # never a path, URL or title

    def moved(self, to):   # `to` is one of the fixed shapes matched in do_GET, never free text
        self.send_response(301)
        self.send_header('Location', to)
        self.send_header('Content-Length', '0')
        self.send_header('Cache-Control', 'no-store')
        self.end_headers()
        print(f'{self.command} 301', flush=True)

    def do_GET(self):
        last[0] = time.monotonic()
        if re.fullmatch(r'/pair/|/p/[0-9a-f]{32}/', self.path):   # every address works with or without a trailing slash (Ari via @apps)
            return self.moved(self.path[:-1])
        if self.path == '/pair':
            return self.out(200, html=PAGE)
        if re.fullmatch(r'/p/[0-9a-f]{32}', self.path):   # a private page's link: the page itself only ever reaches Seafox, inside the sync
            return self.out(200, html=PRIVATE.replace('ID', self.path[3:]), csp=PAGE_CSP)   # the id is 32 hex characters (checked above)
        self.out(404)

    def body(self, limit):
        try:
            n = int(self.headers.get('Content-Length', ''))
        except ValueError:
            return None
        if not 0 < n <= limit:
            return None
        b = self.rfile.read(n)
        return b if len(b) == n else None

    def do_POST(self):
        last[0] = time.monotonic()
        self.close_connection = True
        if self.path == '/v1/pair':
            return self.pair()
        if self.path == '/v1/sync':
            return self.sync()
        self.out(404)

    def pair(self):
        with lock:
            now = time.monotonic()
            pairs[:] = [t for t in pairs if now - t < 600]
            full = len(pairs) >= 20
            if not full:
                pairs.append(now)
        if full:
            return self.out(429)
        b = self.body(MAX_PAIR)
        try:
            d = json.loads(b)
            code, key, name = d['code'], d['key'], str(d.get('name', ''))[:60]
            pub = serialization.load_der_public_key(base64.b64decode(key, validate=True))
            good = re.fullmatch(r'[A-Za-z0-9_-]{22,64}', code) and isinstance(pub, ec.EllipticCurvePublicKey) and pub.curve.name == 'secp256r1'
        except Exception:
            good = False
        if not good:
            return self.out(400)
        self.out(202 if spool('pair', {'code': code, 'key': key, 'name': name}) else 503)   # says nothing about the code

    def sync(self):
        dev, stamp, sig = (self.headers.get(h, '') for h in ('X-Device', 'X-Time', 'X-Sig'))
        if not (re.fullmatch(r'[0-9a-f]{32}', dev) and re.fullmatch(r'[0-9]{13}', stamp) and len(sig) < 200):
            return self.out(401)
        if dev not in load('devices.json', {}):
            return self.out(401)
        if abs(int(stamp) - time.time() * 1000) > SKEW_MS:
            return self.out(401, {'now': int(time.time() * 1000)})
        b = self.body(MAX_BODY)
        if b is None:
            return self.out(413)
        if not verify(dev, stamp, sig, b):
            return self.out(401)
        with lock:
            repeat = int(stamp) <= seen.get(dev, 0)
            if not repeat:
                seen[dev] = int(stamp)
        if repeat:
            return self.out(409)
        try:
            data = json.loads(b)
        except ValueError:
            data = None
        if not isinstance(data, dict) or not isinstance(data.get('acks', []), list):
            return self.out(400)
        if not spool('sync', {'device': dev, 'time': stamp, 'sig': sig, 'body': base64.b64encode(b).decode()}):
            return self.out(503)
        new = {a.get('id') for a in data.get('acks', []) if isinstance(a, dict) and isinstance(a.get('id'), str)}
        cmds = load('commands.json', {}).get(dev, [])
        with lock:   # root drops done commands a moment later; until then, don't send them again
            acked[dev] = done = (acked.get(dev, set()) | new) & {c['id'] for c in cmds}
        send, size = [], 0
        for c in sorted((c for c in cmds if c['id'] not in done), key=lambda c: c['do'] == 'doc'):   # pages after everything else
            size += len(c.get('payload', ''))
            if send and size > MAX_REPLY:
                break
            send.append(c)
        self.out(200, {'commands': send})


class Srv(ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self):
        if os.environ.get('LISTEN_FDS') == '1':   # systemd socket activation
            super().__init__(('127.0.0.1', 0), H, bind_and_activate=False)
            self.socket.close()
            self.socket = socket.socket(fileno=3)
            self.server_address = self.socket.getsockname()
        else:
            super().__init__(('127.0.0.1', int(os.environ.get('PORT', '8799'))), H)


def idle(s):
    while time.monotonic() - last[0] < IDLE:
        time.sleep(5)
    s.shutdown()


if __name__ == '__main__':
    s = Srv()
    threading.Thread(target=idle, args=(s,), daemon=True).start()
    s.serve_forever()
