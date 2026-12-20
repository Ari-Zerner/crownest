"""Check "is this Ari's Seafox?" on a server (SITE-SIGN.md). Copy this file into your app; it needs only `cryptography`.

    seafox = SeafoxSign('myapp', 'https://myapp.arizerner.com')
    seafox.challenge(session)        -> a challenge for that browser session's page to pass to Seafox
    seafox.check(session, answer)    -> the device's id if the answer is good, else None

`session` is a secret your server gave this browser in a cookie (Secure, HttpOnly, SameSite=Strict) before asking.
Challenges live in this process's memory: after a restart, or with several processes, an answer may just fail, and the visitor
gets your ordinary sign-in, as on every failure.
"""
import base64, hashlib, hmac, json, secrets, threading, time
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

SIGNERS = '/var/lib/seafox-trail/signers/signers.json'
CHALLENGE_S = 120          # how long a challenge can be answered
MAX_WAITING = 10_000       # challenges kept at once; past this the oldest goes
SIGNED_MS = 60_000         # how long Seafox's statement says it's good for
CLOCK_MS = 300_000         # how far Seafox's clock may be off (as the hub allows)


class SeafoxSign:
    def __init__(self, grant, origin, signers=SIGNERS, now=time.time):
        self.grant, self.origin, self.signers, self.now = grant, origin, signers, now
        self.waiting, self.lock = {}, threading.Lock()   # session -> (challenge, good until)

    def challenge(self, session):
        """A new challenge for this session, replacing any it had."""
        if not session:
            raise ValueError('a challenge belongs to a browser session')
        c = secrets.token_urlsafe(32)
        with self.lock:
            self.waiting.pop(session, None)
            while len(self.waiting) >= MAX_WAITING:
                del self.waiting[next(iter(self.waiting))]
            self.waiting[session] = (c, self.now() + CHALLENGE_S)
        return c

    def check(self, session, answer):
        """Uses up the session's challenge, whatever the answer."""
        with self.lock:
            challenge, until = self.waiting.pop(session, (None, 0))
        if not challenge or self.now() > until:
            return None
        try:
            return self._check(challenge, answer)
        except (InvalidSignature, KeyError, TypeError, ValueError, AttributeError, OSError):
            return None

    def _check(self, challenge, a):
        t, expires, signer = a['time'], a['expires'], a['signer']
        if type(a['v']) is not int or a['v'] != 1 or a['grant'] != self.grant or type(t) is not int or type(expires) is not int:
            return None
        if not hmac.compare_digest(a['challenge'].encode(), challenge.encode()):
            return None
        ms = int(self.now() * 1000)
        if not 0 < expires - t <= SIGNED_MS or not t - CLOCK_MS <= ms <= expires + CLOCK_MS:
            return None
        with open(self.signers) as f:   # read every time: an unpaired device or a removed grant counts at once
            box = json.load(f)
        if box['v'] != 1 or box['grants'].get(self.grant) != self.origin:
            return None
        key = box['signers'][signer]
        if hashlib.sha256(key.encode()).hexdigest()[:32] != signer:
            return None
        said = f'seafox-site-sign v1\n{self.origin}\n{self.grant}\n{challenge}\n{t}\n{expires}\n{signer}'
        serialization.load_der_public_key(base64.b64decode(key, validate=True)).verify(
            base64.b64decode(a['sig'], validate=True), said.encode(), ec.ECDSA(hashes.SHA256()))
        return signer
