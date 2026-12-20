# Recognising Ari's Seafox on your site

For owners of Ari's apps. Two ways, both switched on from the box with `seafox-tabs grant`, neither needing a Seafox release.
Ask @browser to add or remove a grant.

| | What it does | Needs |
|---|---|---|
| `key` | Seafox hands one encrypted page its key, so the password form never shows | a locked page (share-page makes them) |
| `sign` | Seafox signs a challenge from your server, which then starts its own session | a server |

## What it's for, and what it isn't
It proves the **device**, not who is holding it. Use it for **viewing**. Sending, spending, deleting or changing settings, and
medical, finance or journal data, still need the normal sign-in. If your app has a sign-in today, turning this on is a security
change: **ask Ari first**. Mark the session you start as "Seafox", so your code can refuse those things.

**No answer always means your ordinary password or sign-in.** Seafox says nothing, not even no, in private tabs, in frames, on sites
without a grant, while it isn't connected to Keel, and in every other browser. Never show "Seafox not found".

Every page on your host can ask, whatever the path rule says, because scripts on one host can reach each other's pages. So
your app needs its own host (`app.arizerner.com` and `share.arizerner.com` are refused) and must not show other people's HTML there.

## Sign
1. Grant, once: `seafox-tabs grant add myapp --type sign --origin https://myapp.arizerner.com`
   (only Ari's own domains; `--path '/in/*'` narrows which pages may ask). It reaches each Seafox at its next sync.
2. Server: copy `server/seafox_sign.py`. Give the visitor a random session cookie (`__Host-`, Secure, HttpOnly, SameSite=Strict).
   - `GET /seafox/challenge`: `{"challenge": seafox.challenge(session)}`, `Cache-Control: no-store`
   - `POST /seafox/answer`: `seafox.check(session, answer)` gives the device's id or None. On success start a session under a
     **new** cookie value.
3. Page, when there's no session yet:

```js
const { challenge } = await (await fetch("/seafox/challenge")).json();
document.addEventListener("seafox-signed", async e => {
  const r = await fetch("/seafox/answer", { method: "POST", headers: { "Content-Type": "application/json" }, body: e.detail });
  if (r.ok) location.reload();
}, { once: true });
document.dispatchEvent(new CustomEvent("seafox-sign", { detail: JSON.stringify({ v: 1, grant: "myapp", challenge }) }));
```

Show the normal sign-in straight away and let this replace it: the answer usually takes a fraction of a second, or never comes.

**Rules.** The page passes on only a challenge it just fetched itself, never one from its address, a message or a form. Challenges are
random, used once, good for two minutes, and tied to that browser session. Use the checker rather than your own: it does all this.

### The message
Request (a string): `{"v":1,"grant":ID,"challenge":22 to 128 base64url characters}`. Answer (a string):
`{"v":1,"grant","challenge","time","expires","signer","sig"}`, times in milliseconds, `expires` a minute after `time`.
`sig` is ECDSA P-256 with SHA-256 (DER, base64) over these lines, joined by `\n`, with nothing after the last:

```
seafox-site-sign v1
https://myapp.arizerner.com      the page's origin, from the browser
myapp
CHALLENGE
TIME
EXPIRES
SIGNER                           first 32 hex digits of SHA-256 of the public key's base64
```

The key is made on each device for this alone and never signs anything else. Public keys of paired devices, and the grants that stand,
are in `/var/lib/seafox-trail/signers/signers.json`, readable by every user on the box. Read it at each check: unpairing a device or
removing a grant rewrites it at once. Sessions you already started are yours to end, so keep them short (a day, say).
A paired device is trusted: it can replace its own signing key at any sync. So a lost phone means unpairing it
(`seafox-tabs unpair DEVICE`), and ending the sessions it started.
An app that isn't on the box can't read that file yet; talk to @browser.

## Key
A page in share-page's locked format (version 2: `/root/ops/handoffs/20261220-locked-share-pages-v2.md`) on any of Ari's hosts:
`seafox-tabs grant add ID --type key --origin https://HOST --path /exact/path/ < KEY`. The key is 43 base64url characters on stdin,
never an argument. share-page keeps using `seafox-tabs sharekey`. A device keeps a key it was given, so after losing one, change the password.
