#!/usr/bin/env python3
"""End to end: a fake phone against the real server and the real CLI, in a temp folder. Localhost only."""
import base64, hashlib, http.client, json, os, pathlib, re, socket, sqlite3, subprocess, sys, tempfile, time, urllib.error, urllib.request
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
ENV = {**os.environ, 'SEAFOX_STATE': str(R), 'SEAFOX_LOG': str(R / 'log'), 'SEAFOX_QUIET': '1', 'PORT': str(PORT)}


def cli(*a, ok=True, stdin=''):
    p = subprocess.run([sys.executable, HERE / 'seafox-tabs', *a], env=ENV, capture_output=True, text=True, input=stdin)
    assert (p.returncode == 0) == ok, (a, p.stdout, p.stderr)
    return p.stdout


def call(path, body=None, hdr={}):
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
        return call('/v1/pair', json.dumps({'code': code, 'key': s.pub, 'name': 'Pixel'}).encode())[0]

    def spooled(s, data, t):
        # What the web side would put in the spool for this request.
        b = json.dumps(data).encode()
        msg = f'POST\n/v1/sync\n{s.id}\n{t}\n{hashlib.sha256(b).hexdigest()}'.encode()
        return {'device': s.id, 'time': str(t), 'sig': base64.b64encode(s.k.sign(msg, ec.ECDSA(hashes.SHA256()))).decode(),
                'body': base64.b64encode(b).decode()}

    def sync(s, data, stamp=None, tamper=False):
        clock[0] += 1
        t, b = str(stamp or clock[0]), json.dumps(data).encode()
        msg = f'POST\n/v1/sync\n{s.id}\n{t}\n{hashlib.sha256(b).hexdigest()}'.encode()
        sig = base64.b64encode(s.k.sign(msg, ec.ECDSA(hashes.SHA256()))).decode()
        c, r = call('/v1/sync', b + b' ' if tamper else b, {'X-Device': s.id, 'X-Time': t, 'X-Sig': sig})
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
            call('/pair')
            break
        except OSError:
            time.sleep(.1)
    c, page = call('/pair')
    assert c == 200 and b'intent://pair' in page
    assert call('/pair/') == (c, page)
    assert call('/')[0] == call('/v1/sync')[0] == 404

    # Pairing: a code works once, unknown and expired ones never, and the answer never says which.
    A, B = Phone(), Phone()
    first = new_code()
    assert A.sync({})[0] == 401
    assert (B.pair('x' * 32), A.pair(first), B.pair(first)) == (202, 202, 202)
    cli('ingest')
    assert set(json.load(open(R / 'pub/devices.json'))) == {A.id}
    M = Phone()   # the Mac, paired now (before the rate-limit test below fills the window); used further down
    assert M.pair(new_code()) == 202
    cli('ingest')
    assert call('/v1/pair', b'{"code":"short"}')[0] == 400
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
    A.sync({'app': {'code': 2016201900, 'compiled': 'compiled'}}); A.sync({'app': {'code': 'x', 'compiled': 'rm -rf'}}); cli('ingest')
    assert 'app 2016201900 compiled' in cli('status')
    A.sync({'usage': [{'path': '/submit/com-arizerner-crownest/events/1/x', 'ping': {'events': [{'category': 'menu', 'name': 'opened'}] * 3,
            'metrics': {'counter': {'tabs.opened': 4}}}}, {'path': 'x', 'ping': 'not a dict'}]}); cli('ingest')
    u = cli('usage')
    assert '3  menu.opened' in u and '4  tabs.opened' in u and 'events 1' in u, u

    q = sqlite3.connect(R / 'private/trail.db')
    q.execute('UPDATE usage SET t=t-200*86400000'); q.commit(); q.close()
    cli('ingest')
    u = cli('usage', '--since', '365d')
    assert '3  menu.opened' in u and '4  tabs.opened' in u, u
    q = sqlite3.connect(R / 'private/trail.db')
    assert q.execute('SELECT count(*) FROM usage').fetchone()[0] == 0 and q.execute('SELECT count(*) FROM usage_daily').fetchone()[0] == 2
    cli('reopen', saved)
    back = A.sync({})[1]['commands'][0]
    assert (back['do'], back['urls']) == ('open', ['https://a.example/x'])

    # Limits, broken spool files, a planted symlink, and a repeat that gets past a restarted web process.
    # Only the headers are sent: the refusal comes before the body is read, so sending it would race the hang-up.
    h = http.client.HTTPConnection('127.0.0.1', PORT, timeout=10)
    h.putrequest('POST', '/v1/sync')
    for k, v in {'X-Device': A.id, 'X-Time': str(clock[0] + 1), 'X-Sig': 'x', 'Content-Length': '1000001'}.items():
        h.putheader(k, v)
    h.endheaders()
    assert h.getresponse().status == 413
    h.close()
    (R / 'spool/1-sync-x.json').write_text('{')
    os.symlink('/etc/passwd', R / 'spool/2-sync-x.json')
    cli('ingest')
    assert not os.listdir(R / 'spool') and os.path.exists('/etc/passwd')
    A.sync({'tabs': []})
    cli('ingest')
    def drop(m):
        (R / 'spool/3-sync-x.json').write_text(json.dumps(m))
        cli('ingest')
        return len(json.loads(cli('tabs', '--json')))
    assert drop(A.spooled({'tabs': tabs}, clock[0] - 1)) == 0

    # A broken-into web side can't invent syncs: root wants the phone's signature over this body and time.
    good = A.spooled({'tabs': tabs}, clock[0] + 1)
    forged = {**B.spooled({'tabs': tabs}, clock[0] + 1), 'device': A.id}
    for m in (forged, {**good, 'time': str(clock[0] + 2)}, {**good, 'time': 'zzz'}, {**good, 'time': clock[0] + 1}, {**good, 'sig': ''},
              {**good, 'body': base64.b64encode(b'{"tabs":[1]}').decode()}, {'device': A.id, 'time': clock[0] + 1, 'data': {'tabs': tabs}}):
        assert drop(m) == 0, m
    assert drop(good) == 2   # the same request, untouched, is stored
    clock[0] += 1
    for _ in range(25):
        z = call('/v1/pair', b'{}')[0]
    assert z == 429
    # Asking Keel about a page: stored root-only; a change needs that ask, and goes out signed by the box's key.
    key = ec.generate_private_key(ec.SECP256R1())
    (R / 'change.pem').write_bytes(key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
    ENV['SEAFOX_CHANGE_KEY'] = str(R / 'change.pem')
    (R / 'c.css').write_text('body{font-size:20px}')
    cli('change', 't1', '--css', str(R / 'c.css'), ok=False)   # not asked about
    A.sync({'pages': [{'tab': 't1', 't': clock[0], 'url': 'https://a.example/x', 'title': 'Alpha page', 'html': '<p>hi</p>'},
                      {'tab': 'bad tab!', 'url': 'https://a.example/y'}, {'tab': 't2', 'url': 'javascript:1'}]})
    cli('ingest')
    out = cli('page')
    assert 'tab t1' in out and 'https://a.example/x' in out and (R / 'private/pages/t1.html').read_text() == '<p>hi</p>', out
    cli('change', 't1', ok=False)   # nothing to change
    assert 'queued' in cli('change', 't1', '--css', str(R / 'c.css'), '--note', 'Bigger text')
    cmd = [x for x in A.sync({})[1]['commands'] if x['do'] == 'page'][0]
    p = json.loads(cmd['payload'])
    assert p['id'] == cmd['id'] and p['tab'] == 't1' and p['css'] == 'body{font-size:20px}' and p['note'] == 'Bigger text' and p['origin'] == 'https://a.example'
    key.public_key().verify(base64.b64decode(cmd['sig']), cmd['payload'].encode(), ec.ECDSA(hashes.SHA256()))   # raises if not
    assert p['do'] == 'page'
    A.sync({'acks': [{'id': cmd['id'], 'ok': True, 'note': 'changed'}]})
    # The Keel panel: Ari's words are stored; Keel's reply goes out signed; a panel message about a tab counts as asking.
    A.sync({'said': [{'t': clock[0], 'tab': 't9', 'url': 'https://b.example/p', 'title': 'Beta', 'text': 'make it bigger'},
                     {'t': clock[0], 'tab': 't9', 'url': 'file:///x', 'text': 'no'}, {'tab': 't9', 'url': 'https://b.example/p', 'text': ''}]})
    cli('ingest')
    assert 'make it bigger' in cli('chat') and 'no\n' not in cli('chat')
    assert 'queued' in cli('change', 't9', '--css', str(R / 'c.css'))
    assert 'queued' in cli('reply', 'Done:', 'bigger', 'text')
    cmds = A.sync({})[1]['commands']
    rp = [x for x in cmds if x['do'] == 'reply'][0]
    key.public_key().verify(base64.b64decode(rp['sig']), rp['payload'].encode(), ec.ECDSA(hashes.SHA256()))
    assert json.loads(rp['payload'])['text'] == 'Done: bigger text' and json.loads(rp['payload'])['do'] == 'reply'
    assert json.loads(rp['payload'])['url'] == 'https://b.example/p'   # the panel files it under that site
    assert [json.loads(x['payload'])['origin'] for x in cmds if x['do'] == 'page'] == ['https://b.example']
    assert 'Keel Done: bigger text' in cli('chat')
    A.sync({'acks': [{'id': x['id'], 'ok': True} for x in cmds]})
    cli('ingest')
    cli('ingest')
    assert not [x for x in A.sync({})[1]['commands'] if x['do'] == 'page']

    # Save for later: kept on the box, listed by `later`; non-web addresses dropped.
    assert 'nothing saved' in cli('later')
    A.sync({'diag': [{'t': clock[0], 'e': 'page', 'page': 'share.arizerner.com/abc', 'why': 'filled', 'early': True}, {'t': clock[0], 'e': 'BAD E'},
                     {'t': clock[0], 'e': 'start', 'watch': 'kept', 'secret': 'x' * 99}]}); cli('ingest')
    d = cli('diag')
    assert 'page share.arizerner.com/abc filled early=True' in d and 'start' in d and 'watch=kept' in d and 'BAD' not in d and 'xxx' not in d, d
    A.sync({'later': [{'t': clock[0], 'url': 'https://c.example/long-read', 'title': 'Long read'}, {'t': clock[0], 'url': 'javascript:x'}]})
    cli('ingest')
    out = cli('later')
    assert 'Long read' in out and 'c.example/long-read' in out and 'javascript' not in out, out
    assert 'untrusted' in out
    A.sync({'later_keep': []})   # Ari removed it from the folder, but it was saved under 10 minutes ago: kept
    cli('ingest')
    assert 'Long read' in cli('later')
    A.sync({'later': [{'t': clock[0] - 11 * 60_000, 'url': 'https://d.example/old', 'title': 'Old read'}]})
    A.sync({'later_keep': [hashlib.sha256(b'https://d.example/old').hexdigest()]})   # still in the folder: kept; the new one is in its grace
    cli('ingest')
    out = cli('later')
    assert 'Old read' in out and 'Long read' in out, out
    A.sync({'later_keep': []})   # Ari removed both: the old one goes
    cli('ingest')
    out = cli('later')
    assert 'Old read' not in out and 'Long read' in out, out

    # Private pages: signed to the phone inside the sync; the link's server shows only a stub.
    (R / 'portrait.md').write_text('# Secret portrait\n\nAri is **kind** <b>raw</b>.\n')
    cli('doc', 'publish', str(R / 'portrait.md'), '--from', 'general', ok=False)   # this phone hasn't said it can take them
    A.sync({'can': ['doc', 'BAD!']})
    cli('ingest')
    link = cli('doc', 'publish', str(R / 'portrait.md'), '--from', 'general').splitlines()[0]
    did = link.rsplit('/', 1)[1]
    assert re.fullmatch(r'[0-9a-f]{32}', did), link
    assert link.startswith('https://crownest.arizerner.com/p/'), link   # this Seafox doesn't know seafox.arizerner.com links yet
    dc = [x for x in A.sync({})[1]['commands'] if x['do'] == 'doc'][0]
    key.public_key().verify(base64.b64decode(dc['sig']), dc['payload'].encode(), ec.ECDSA(hashes.SHA256()))
    dp = json.loads(dc['payload'])
    assert dp['doc'] == did and dp['title'] == 'Secret portrait' and '<strong>kind</strong> &lt;b&gt;raw' in dp['html'], dp
    code, page = call('/p/' + did)
    assert code == 200 and b'only in Seafox' in page and b'Secret' not in page and b'kind' not in page
    assert call('/p/' + did + 'x')[0] == 404
    assert call('/p/' + did + '/') == (code, page)   # with a trailing slash too (301 to the bare link)
    assert call('/p/' + did + 'x/')[0] == 404
    assert 'Secret portrait' in cli('doc', 'list')
    cli('doc', 'rm', link)
    gone = [json.loads(x['payload']) for x in A.sync({})[1]['commands'] if x['do'] == 'doc' and x['id'] != dc['id']]
    assert gone and gone[0]['gone'] is True and 'html' not in gone[0]
    assert '(removed)' in cli('doc', 'list')
    assert not sqlite3.connect(R / 'private' / 'trail.db').execute("SELECT 1 FROM commands WHERE body LIKE '%kind%'").fetchall()
    A.sync({'acks': [{'id': x['id'], 'ok': True} for x in A.sync({})[1]['commands']]})
    cli('ingest')
    # A Seafox that knows seafox.arizerner.com/p/ links gets those (Ari: "URL should be seafox not crownest").
    A.sync({'can': ['doc', 'seafoxlink']})
    cli('ingest')
    link = cli('doc', 'publish', str(R / 'portrait.md'), '--from', 'general').splitlines()[0]
    assert link.startswith('https://seafox.arizerner.com/p/'), link
    assert link in cli('doc', 'list')
    cli('doc', 'rm', link)
    A.sync({'can': ['doc', 'seafoxlink', 'seafoxscheme']})   # and then seafox:// links (Ari: "more like seafox://")
    cli('ingest')
    link = cli('doc', 'publish', str(R / 'portrait.md'), '--from', 'general').splitlines()[0]
    assert re.fullmatch(r'seafox://p/[0-9a-f]{32}', link), link
    cli('doc', 'rm', link)
    A.sync({'acks': [{'id': x['id'], 'ok': True} for x in A.sync({})[1]['commands']]})
    cli('ingest')

    # The Mac (Firefox + the Seafox extension) pairs as a second device: tab plans stay the phone's; panel replies and page
    # changes go to whichever device Ari asked from; private pages go to both.
    assert M.sync({'can': ['doc', 'desktop'], 'tabs': [{'id': 'm-7', 'url': 'https://m.example/', 'title': 'Mac page'}]})[0] == 200
    cli('ingest')
    assert 'Mac page' not in cli('tabs')   # still the phone's tabs
    M.sync({'said': [{'t': clock[0], 'tab': 'm-7', 'url': 'https://m.example/doc', 'title': 'Mac page', 'text': 'tidy this'}]})
    cli('ingest')
    assert 'queued' in cli('reply', 'Tidied')
    assert 'queued' in cli('change', 'm-7', '--css', str(R / 'c.css'))
    mc = M.sync({})[1]['commands']
    assert {x['do'] for x in mc} == {'reply', 'page'} and json.loads([x for x in mc if x['do'] == 'page'][0]['payload'])['origin'] == 'https://m.example'
    assert not [x for x in A.sync({})[1]['commands'] if x['do'] in ('reply', 'page')]
    link = cli('doc', 'publish', str(R / 'portrait.md'), '--from', 'general').splitlines()[0]
    assert [x['do'] for x in M.sync({})[1]['commands'] if x['do'] == 'doc'] and [x for x in A.sync({})[1]['commands'] if x['do'] == 'doc']
    cli('doc', 'rm', link)
    for D in (A, M):
        D.sync({'acks': [{'id': x['id'], 'ok': True} for x in D.sync({})[1]['commands']]})
    cli('ingest')

    # Address shortcuts: the phone's list reaches the Mac signed; only the newest waits; the Mac can't change it.
    A.sync({'shortcuts': 'az arizerner.com\n'})
    cli('ingest')
    M.sync({'can': ['doc', 'desktop', 'shortcuts']})   # just learned to take them: gets the current list
    cli('ingest')
    sc = [x for x in M.sync({})[1]['commands'] if x['do'] == 'shortcuts']
    assert len(sc) == 1 and json.loads(sc[0]['payload'])['text'] == 'az arizerner.com\n', sc
    key.public_key().verify(base64.b64decode(sc[0]['sig']), sc[0]['payload'].encode(), ec.ECDSA(hashes.SHA256()))
    A.sync({'shortcuts': 'az arizerner.com\nw x/%s\n'})
    cli('ingest')
    A.sync({'shortcuts': 'zz newest.example\n'})
    M.sync({'shortcuts': 'az evil.example\n'})   # ignored: the phone's list is the one Ari edits
    cli('ingest')
    sc = [json.loads(x['payload'])['text'] for x in M.sync({})[1]['commands'] if x['do'] == 'shortcuts']
    assert sc == ['zz newest.example\n'], sc
    assert not [x for x in A.sync({})[1]['commands'] if x['do'] == 'shortcuts']   # the phone has no 'shortcuts' in can
    for D in (A, M):
        D.sync({'acks': [{'id': x['id'], 'ok': True} for x in D.sync({})[1]['commands']]})
    cli('ingest')

    # Keys to locked share pages: kept here, signed to each Seafox that takes them, and all sent to one that's new or just updated.
    k1, k2 = 'k1' + 'A' * 41, 'k2' + 'B' * 41
    waits = lambda D: [json.loads(x['payload']) for x in D.sync({})[1]['commands'] if x['do'] == 'sharekey']
    cli('sharekey', 'set', 'trip-1', stdin='short\n', ok=False)
    cli('sharekey', 'set', '../x', stdin=k1, ok=False)
    out = cli('sharekey', 'set', 'trip-1', stdin=k1 + '\n')
    assert 'no Seafox takes these yet' in out and not waits(A)
    cli('sharekey', 'set', 'trip-2', stdin=k1)
    A.sync({'can': ['doc', 'sharekeys']})
    cli('ingest')
    assert {(p['page'], p['k']) for p in waits(A)} == {('trip-1', k1), ('trip-2', k1)} and not waits(M)
    out = cli('sharekey', 'set', 'trip-1', stdin=k2) + cli('sharekey', 'list')   # a new password: only the new key waits
    assert k1 not in out and k2 not in out and 'trip-1\ntrip-2\n' in out, out
    assert sorted((p['page'], p['k']) for p in waits(A)) == [('trip-1', k2), ('trip-2', k1)]
    cli('sharekey', 'gone', 'trip-2')
    assert {p['page']: p.get('k') for p in waits(A)} == {'trip-1': k2, 'trip-2': None} and cli('sharekey', 'list') == 'trip-1\n'
    cs = [x for x in A.sync({})[1]['commands'] if x['do'] == 'sharekey']
    for x in cs:
        key.public_key().verify(base64.b64decode(x['sig']), x['payload'].encode(), ec.ECDSA(hashes.SHA256()))
    A.sync({'acks': [{'id': x['id'], 'ok': True} for x in cs]})
    cli('ingest')
    rows = sqlite3.connect(R / 'private' / 'trail.db').execute("SELECT body FROM commands WHERE body LIKE '%sharekey%'").fetchall()
    assert rows and not any(k2 in r[0] or k1 in r[0] for r in rows) and k2 not in (R / 'pub' / 'commands.json').read_text()
    A.sync({'can': ['doc', 'sharekeys']})
    cli('ingest')
    assert not waits(A)   # still takes them: nothing to send again
    cli('unpair', M.id[:8])

    # Tab changes are signed too for a Seafox that asks for it, and every signed command names its device.
    A.sync({'can': ['doc', 'sharekeys', 'signedtabs'], 'tabs': [{'id': 't9', 'url': 'https://a.example/z', 'title': 'Z'}]})
    cli('ingest')
    cli('queue', plan([{'do': 'close', 'tabs': ['t9']}]))
    x = [x for x in A.sync({})[1]['commands'] if x['do'] == 'close'][0]
    key.public_key().verify(base64.b64decode(x['sig']), x['payload'].encode(), ec.ECDSA(hashes.SHA256()))
    p = json.loads(x['payload'])
    assert 'tabs' not in x and p['tabs'] == ['t9'] and p['do'] == 'close' and p['id'] == x['id'] and p['device'] == A.id, (x, p)
    # Grants: the same keys, and sites Seafox may answer. A Seafox that says what it holds gets the whole list when that differs.
    class Seafox(Phone):
        def __init__(s):
            super().__init__()
            s.held, s.sk = {}, ec.generate_private_key(ec.SECP256R1())
            s.signer = base64.b64encode(s.sk.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)).decode()

        def has(s):
            return hashlib.sha256(''.join(f'{i} {s.held[i]["rev"]}\n' for i in sorted(s.held)).encode()).hexdigest()

        def round(s, take=True, **x):
            """One sync: the grants it was sent, taken and acknowledged."""
            full = {'can': ['doc', 'grants'], 'grants': s.has(), 'signer': s.signer, **x}
            s.sync(full); cli('ingest')
            cs = [x for x in s.sync(full)[1]['commands'] if x['do'] in ('grant', 'sharekey')]
            ps = [json.loads(x['payload']) for x in cs]
            for c, p in zip(cs, ps):
                key.public_key().verify(base64.b64decode(c['sig']), c['payload'].encode(), ec.ECDSA(hashes.SHA256()))
                assert p['device'] == s.id and p['do'] == 'grant'
                if take and p['rev'] > s.held.get(p['grant'], {'rev': 0})['rev']:
                    s.held[p['grant']] = p
            if take and cs:
                s.sync({**full, 'grants': s.has(), 'acks': [{'id': c['id'], 'ok': True} for c in cs]}); cli('ingest')
            return {p['grant']: p for p in ps}

    G = Seafox()   # (straight into the spool: the rate-limit test above has used up the web side's pairings)
    (R / 'spool/1-pair-x.json').write_text(json.dumps({'code': new_code(), 'key': G.pub, 'name': 'Pixel'}))
    cli('ingest')
    got = G.round()
    assert got['share:trip-1']['data'] == {'k': k2} and got['share:trip-1']['path'] == '/trip-1/' and got['share:trip-1']['origin'] == 'https://share.arizerner.com'
    assert got['share:trip-2']['gone'] is True and 'data' not in got['share:trip-2'] and len(got) == 2   # a removal is sent, not left out
    assert G.round() == {}
    for bad in (['x'], ['x', '--type', 'sign'], ['X', '--type', 'sign', '--origin', 'https://tasks.arizerner.com'], ['share:x', '--type', 'sign', '--origin', 'https://tasks.arizerner.com'],
                *[['x', '--type', 'sign', '--origin', o] for o in ('http://tasks.arizerner.com', 'tasks.arizerner.com', 'https://tasks.arizerner.com/', 'https://tasks.arizerner.com:8443', 'https://evil.example',
                  'https://arizerner.com.evil.example', 'https://evilarizerner.com', 'https://u@tasks.arizerner.com', 'https://tasks.arizerner.com\n', 'https://notaricooks.com', 'https://app.arizerner.com', 'https://share.arizerner.com')],
                ['x', '--type', 'sign', '--origin', 'https://tasks.arizerner.com', '--path', 'x'], ['x', '--type', 'key', '--origin', 'https://tasks.arizerner.com'],
                ['x', '--type', 'key', '--origin', 'https://tasks.arizerner.com', '--path', '/a/*'], ['x', '--type', 'key', '--origin', 'https://share.arizerner.com', '--path', '/trip-1/']):
        cli('grant', 'add', *bad, ok=False, stdin=k1)
    cli('grant', 'add', 'shared', '--type', 'sign', '--origin', 'https://app.arizerner.com', '--force')
    cli('grant', 'add', 'cook', '--type', 'key', '--origin', 'https://www.aricooks.com', '--path', '/menu/', stdin=k1)
    cli('grant', 'add', 'site', '--type', 'sign', '--origin', 'https://tasks.arizerner.com')
    out = cli('grant', 'list')
    assert 'site sign https://tasks.arizerner.com/*\n' in out and 'cook key https://www.aricooks.com/menu/\n' in out and k1 not in out
    got = G.round()
    assert set(got) == {'shared', 'cook', 'site'} and got['cook']['data'] == {'k': k1} and 'data' not in got['site'] and got['site']['v'] == 1
    revs = [got[x]['rev'] for x in ('shared', 'cook', 'site')]
    assert revs == sorted(set(revs)) and revs[0] > max(G.held['share:trip-1']['rev'], G.held['share:trip-2']['rev'])
    cli('grant', 'rm', 'shared'); cli('grant', 'add', 'shared', '--type', 'sign', '--origin', 'https://app.arizerner.com', '--force'); cli('grant', 'rm', 'shared')
    got = G.round()
    assert list(got) == ['shared'] and got['shared']['gone'] and got['shared']['rev'] > revs[2]   # only the newest word waits
    G.held = {}   # reinstalled: everything again, once
    assert len(G.round(take=False)) == 5
    G.sync({'acks': [{'id': c['id'], 'ok': False} for c in G.sync({})[1]['commands']]}); cli('ingest')
    assert G.round(take=False) == {}   # it refused them all: not sent for ever
    q = sqlite3.connect(R / 'private/trail.db')
    q.execute("UPDATE devices SET grants_sent=substr(grants_sent, 1, 129) || '1' WHERE id=?", (G.id,)); q.commit(); q.close()
    assert len(G.round()) == 5 and G.round() == {}   # but tried again the next day
    rows = sqlite3.connect(R / 'private/trail.db').execute('SELECT body FROM commands').fetchall()
    assert not any(k1 in r[0] or k2 in r[0] for r in rows)
    got = cli('sharekey', 'set', 'trip-3', stdin=k1)
    assert '2 Seafox' in got and [p['page'] for p in waits(A)] == ['trip-3'] and list(G.round()) == ['share:trip-3']   # an older Seafox still gets sharekey
    cli('sharekey', 'gone', 'trip-3')

    # What servers read: paired devices' answering keys and standing sign grants, good with the real checker until unpaired.
    sys.path.insert(0, str(HERE.parent / 'server'))
    from seafox_sign import SeafoxSign
    sf = R / 'signers/signers.json'
    assert oct(sf.stat().st_mode)[-3:] == '644' and oct(sf.parent.stat().st_mode)[-3:] == '755'
    assert json.loads(sf.read_text()) == {'v': 1, 'signers': {hashlib.sha256(G.signer.encode()).hexdigest()[:32]: G.signer}, 'grants': {'site': 'https://tasks.arizerner.com'}}
    for junk in ('x', 7, None, k1, base64.b64encode(ec.generate_private_key(ec.SECP384R1()).public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)).decode()):
        G.round(signer=junk)
        assert G.signer in sf.read_text()
    S = SeafoxSign('site', 'https://tasks.arizerner.com', sf)

    def asks():
        ch, t, me = S.challenge('s'), int(time.time() * 1000), hashlib.sha256(G.signer.encode()).hexdigest()[:32]
        sig = G.sk.sign(f'seafox-site-sign v1\nhttps://tasks.arizerner.com\nsite\n{ch}\n{t}\n{t + 60000}\n{me}'.encode(), ec.ECDSA(hashes.SHA256()))
        return S.check('s', {'v': 1, 'grant': 'site', 'challenge': ch, 'time': t, 'expires': t + 60000, 'signer': me, 'sig': base64.b64encode(sig).decode()})
    assert asks()
    cli('grant', 'rm', 'site')
    assert not asks()   # at once, before any sync
    cli('grant', 'add', 'site', '--type', 'sign', '--origin', 'https://tasks.arizerner.com')
    assert asks()
    out = cli('unpair', G.id[:8])
    assert 'cook, trip-1' in out and not asks() and G.signer not in sf.read_text()
    q = sqlite3.connect(R / 'private/trail.db')
    assert not q.execute('SELECT 1 FROM commands WHERE device=? AND done IS NULL', (G.id,)).fetchone()
    # The first version's table of keys becomes grants, once.
    q.execute('CREATE TABLE share_keys(id TEXT PRIMARY KEY, t INT, k TEXT)'); q.execute('INSERT INTO share_keys VALUES(?,1,?)', ('old_Page', k1)); q.commit(); q.close()
    assert cli('sharekey', 'list') == 'old_Page\ntrip-1\n' == cli('sharekey', 'list')

    out = cli('unpair', A.id[:8])
    assert 'trip-1' in out and 'change their passwords' in out, out
    assert A.sync({})[0] == 401

    logs = (R / 'log').read_text() + (R / 'web.log').read_text()
    assert logs and not any(w in logs for w in ('example', 'Alpha', 'Cat', 'bigger', 'Long read', 'Old read', 'Secret', 'portrait', 'trip-', 'cook', 'tasks.arizerner', 'old_Page', k1, k2, first, late))
    # install.sh's once-only rename block must name the crownest units, never the live seafox ones (@ops's catch).
    inst = (HERE / 'install.sh').read_text()
    once = inst[inst.index('# The rename, once'):inst.index('rm -f /etc/caddy/conf.d/crownest.caddy')]
    assert 'crownest-web.socket' in once and 'seafox-web.' not in once and 'seafox-tabs-ingest' not in once, once
    print('hub tests passed')
finally:
    srv.terminate()
    srv.wait()
    TMP.cleanup()
