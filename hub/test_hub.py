#!/usr/bin/env python3
"""End to end: a fake phone against the real server and the real CLI, in a temp folder. Localhost only."""
import base64, hashlib, json, os, pathlib, re, socket, sqlite3, subprocess, sys, tempfile, time, urllib.error, urllib.request
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

HERE = pathlib.Path(__file__).resolve().parent
TMP = tempfile.TemporaryDirectory()
R = pathlib.Path(TMP.name)
for d in ('pub', 'spool', 'private'):
    (R / d).mkdir()
with socket.socket() as s:
    s.bind(('127.0.0.1', 0))
    PORT = s.getsockname()[1]
ENV = {**os.environ, 'CROWNEST_STATE': str(R), 'CROWNEST_LOG': str(R / 'log'), 'CROWNEST_QUIET': '1', 'PORT': str(PORT)}


def cli(*a, ok=True):
    p = subprocess.run([sys.executable, HERE / 'crownest-tabs', *a], env=ENV, capture_output=True, text=True)
    assert (p.returncode == 0) == ok, (a, p.stdout, p.stderr)
    return p.stdout


def http(path, body=None, hdr={}):
    try:
        with urllib.request.urlopen(urllib.request.Request(f'http://127.0.0.1:{PORT}{path}', data=body, headers=hdr), timeout=10) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


clock = [int(time.time() * 1000)]


class Phone:
    def __init__(s):
        s.k = ec.generate_private_key(ec.SECP256R1())
        der = s.k.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
        s.pub = base64.b64encode(der).decode()
        s.id = hashlib.sha256(s.pub.encode()).hexdigest()[:32]

    def pair(s, code):
        return http('/v1/pair', json.dumps({'code': code, 'key': s.pub, 'name': 'Pixel'}).encode())[0]

    def sync(s, data, stamp=None, tamper=False):
        clock[0] += 1
        t, b = str(stamp or clock[0]), json.dumps(data).encode()
        msg = f'POST\n/v1/sync\n{s.id}\n{t}\n{hashlib.sha256(b).hexdigest()}'.encode()
        sig = base64.b64encode(s.k.sign(msg, ec.ECDSA(hashes.SHA256()))).decode()
        c, r = http('/v1/sync', b + b' ' if tamper else b, {'X-Device': s.id, 'X-Time': t, 'X-Sig': sig})
        return c, json.loads(r)


def new_code():
    return re.search(r'#(\S+)', cli('pair'))[1]


def plan(x):
    (R / 'plan.json').write_text(json.dumps(x))
    return str(R / 'plan.json')


srv = subprocess.Popen([sys.executable, HERE / 'server.py'], env=ENV, stdout=open(R / 'web.log', 'w'))
try:
    for _ in range(50):
        try:
            http('/pair')
            break
        except OSError:
            time.sleep(.1)
    c, page = http('/pair')
    assert c == 200 and b'intent://pair' in page
    assert http('/')[0] == http('/v1/sync')[0] == 404

    # Pairing: a code works once, unknown and expired ones never, and the answer never says which.
    A, B = Phone(), Phone()
    first = new_code()
    assert A.sync({})[0] == 401
    assert (B.pair('x' * 32), A.pair(first), B.pair(first)) == (202, 202, 202)
    cli('ingest')
    assert set(json.load(open(R / 'pub/devices.json'))) == {A.id}
    assert http('/v1/pair', b'{"code":"short"}')[0] == 400
    late = new_code()
    q = sqlite3.connect(R / 'private/trail.db')
    q.execute('UPDATE codes SET expires=1 WHERE used=0')
    q.commit()
    q.close()
    B.pair(late)
    cli('ingest')
    assert B.sync({})[0] == 401

    # A sync is stored; junk and non-web addresses are dropped.
    tabs = [{'id': 't1', 'url': 'https://a.example/x', 'title': 'Alpha page', 'last': clock[0], 'created': 1},
            {'id': 't2', 'url': 'https://b.example/', 'title': 'Beta', 'last': 5, 'created': 1, 'group': 'g1'},
            {'id': 'bad', 'url': 'javascript:alert(1)', 'title': 'no'}, 'junk']
    got = A.sync({'tabs': tabs, 'groups': [{'id': 'g1', 'title': 'Trip', 'theme': 'Blue'}],
                  'visits': [{'url': 'https://v.example/cats', 'title': 'Cat facts', 't': clock[0]}]})
    assert got == (200, {'commands': []}), got

    # Signature, clock and replay checks.
    assert A.sync({}, tamper=True)[0] == 401
    assert A.sync({}, stamp=clock[0] - 900_000)[0] == 401
    t = clock[0] + 1
    assert A.sync({}, stamp=t)[0] == 200 and A.sync({}, stamp=t)[0] == 409
    clock[0] = t
    cli('ingest')
    assert not os.listdir(R / 'spool')
    have = {x['id']: x for x in json.loads(cli('tabs', '--json'))}
    assert set(have) == {'t1', 't2'} and have['t2']['gname'] == 'Trip'
    assert 'v.example/cats' in cli('search', 'CAT', 'facts') and 'cats' not in cli('search', 'cat', 'nothing')

    # Commands are checked, sent until acknowledged, then gone. Closed tabs are saved first and can be reopened.
    for bad in ([], [{'do': 'close', 'tabs': ['nope']}], [{'do': 'open', 'urls': ['file:///etc/passwd']}], [{'do': 'rm'}], [{'do': 'group', 'tabs': ['t1']}]):
        cli('queue', plan(bad), ok=False)
    assert 'not queued' in cli('queue', '--dry', plan([{'do': 'close', 'tabs': ['t1']}]))
    saved = re.search(r'list (\S+)', cli('queue', plan([{'do': 'group', 'title': 'Work', 'tabs': ['t1', 't2']}, {'do': 'close', 'tabs': ['t1']}])))[1]
    cmds = A.sync({})[1]['commands']
    assert [x['do'] for x in cmds] == ['group', 'close'] and A.sync({})[1]['commands'] == cmds
    assert A.sync({'acks': [{'id': cmds[0]['id'], 'ok': True}]})[1]['commands'] == cmds[1:]
    A.sync({'acks': [{'id': cmds[1]['id'], 'ok': False, 'note': 'gone'}]})
    cli('ingest')
    assert A.sync({})[1]['commands'] == [] and '1 failed' in cli('status')
    cli('reopen', saved)
    back = A.sync({})[1]['commands'][0]
    assert (back['do'], back['urls']) == ('open', ['https://a.example/x'])

    # Limits, broken spool files, a planted symlink, and a repeat that gets past a restarted web process.
    assert A.sync({'visits': 'x' * 1_000_001})[0] == 413
    (R / 'spool/1-sync-x.json').write_text('{')
    os.symlink('/etc/passwd', R / 'spool/2-sync-x.json')
    cli('ingest')
    assert not os.listdir(R / 'spool') and os.path.exists('/etc/passwd')
    A.sync({'tabs': []})
    cli('ingest')
    (R / 'spool/3-sync-x.json').write_text(json.dumps({'device': A.id, 'time': clock[0] - 1, 'data': {'tabs': tabs}}))
    cli('ingest')
    assert json.loads(cli('tabs', '--json')) == []
    for _ in range(25):
        z = http('/v1/pair', b'{}')[0]
    assert z == 429
    cli('unpair', A.id[:8])
    assert A.sync({})[0] == 401

    logs = (R / 'log').read_text() + (R / 'web.log').read_text()
    assert logs and not any(w in logs for w in ('example', 'Alpha', 'Cat', first, late))
    print('hub tests passed')
finally:
    srv.terminate()
    srv.wait()
    TMP.cleanup()
