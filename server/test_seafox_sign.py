#!/usr/bin/env python3
"""Run: python3 server/test_seafox_sign.py"""
import base64, hashlib, json, pathlib, sys, tempfile
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import seafox_sign
from seafox_sign import SeafoxSign

O = 'https://myapp.arizerner.com'
clock = [1_800_000_000.0]


def new_key():
    k = ec.generate_private_key(ec.SECP256R1())
    pub = base64.b64encode(k.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)).decode()
    return k, pub, hashlib.sha256(pub.encode()).hexdigest()[:32]


def answer(k, signer, challenge, origin=O, grant='myapp', t=None, life=60_000, label="seafox-site-sign v1", also=None, **other):
    t = int(clock[0] * 1000) if t is None else t
    sig = k.sign(f'{label}\n{origin}\n{grant}\n{challenge}\n{t}\n{t + life}\n{signer}'.encode(), ec.ECDSA(hashes.SHA256()))
    return {'v': 1, 'grant': grant, 'challenge': challenge, 'time': t, 'expires': t + life, 'signer': signer, 'sig': base64.b64encode(sig).decode(), **other, **(also or {})}


with tempfile.TemporaryDirectory() as d:
    f = pathlib.Path(d) / 'signers.json'
    (k, pub, me), (k2, pub2, other) = new_key(), new_key()
    write = lambda signers, grants: f.write_text(json.dumps({'v': 1, 'signers': signers, 'grants': grants}))
    write({me: pub}, {'myapp': O, 'second': O})
    S = SeafoxSign('myapp', O, f, lambda: clock[0])
    c = S.challenge('s1')
    good = answer(k, me, c)
    assert S.check('s2', good) is None           # another browser session
    assert S.check('s1', good) == me
    assert S.check('s1', good) is None           # once
    c1 = S.challenge('s1'); S.challenge('s1')
    assert S.check('s1', answer(k, me, c1)) is None   # replaced
    c = S.challenge('s1')
    assert S.check('s1', answer(k2, other, c)) is None and S.check('s1', answer(k, me, c)) is None   # a bad answer uses it up

    def bad(**x):
        c = S.challenge('s')
        key, who = x.pop('key', k), x.pop('who', me)
        assert S.check('s', answer(key, who, x.pop('challenge', c), **x)) is None, x
    now = int(clock[0] * 1000)
    bad(key=k2); bad(key=k2, who=other); bad(origin='https://evil.example'); bad(origin=O + '.evil.example'); bad(grant='second')
    bad(challenge='x' * 43); bad(label='seafox-site-sign v2'); bad(v=2); bad(v=True); bad(sig='AAAA'); bad(sig=None); bad(time=now + 1); bad(expires=now + 59_999)
    bad(t=now - 400_000); bad(t=now + 400_000); bad(life=3_600_000); bad(life=0); bad(also={"signer": other}); bad(time=str(now)); bad(grant=['myapp'])
    for junk in (None, [], 'x', {}, 7, {'v': 1}):
        S.challenge('s')
        assert S.check('s', junk) is None
    assert S.check('never', good) is None
    for off in (-240_000, 240_000):              # a clock a few minutes out is fine
        c = S.challenge('s')
        assert S.check('s', answer(k, me, c, t=now + off)) == me
    c = S.challenge('s'); clock[0] += 121
    assert S.check('s', answer(k, me, c)) is None
    for signers, grants in (({}, {'myapp': O}), ({other: pub2}, {'myapp': O}), ({me: pub}, {}), ({me: pub}, {'myapp': 'https://other.arizerner.com'}), ({me: pub2}, {'myapp': O})):
        c = S.challenge('s'); write(signers, grants)   # unpaired, removed or moved since the challenge
        assert S.check('s', answer(k, me, c)) is None
    c = S.challenge('s'); f.unlink()
    assert S.check('s', answer(k, me, c)) is None
    seafox_sign.MAX_WAITING = 3
    for i in range(9): S.challenge(f'n{i}')
    assert list(S.waiting) == ['n6', 'n7', 'n8']
print('seafox_sign ok')
