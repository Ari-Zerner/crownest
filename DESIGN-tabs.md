# Browsing trail + tab management: first version (Ari OK'd it 2026-12-12, #browser 6633)

Ari's words are in CLAUDE.md (5282, 5288, 5297, 5298). Everything below is Keel's proposal.

## What Ari gets
- "Sort my tabs" in #browser: Keel proposes groups and a list of stale tabs; one tap applies it in CrowNest.
- "What was that page about X last week?": Keel finds it in the trail.
- Closed tabs are never lost: each sweep is saved as a list, with Reopen.

## Phone
- Firefox 162 already has tab groups (`fenix/tabgroups`, DefaultTabGroupRepository), so Keel fills in its groups instead of inventing a UI.
- New code in one package (`com.arizerner.crownest.trail`), hooked into Core.kt's BrowserStore middleware list with one line, so rebases stay cheap.
- Sends: open tabs (id, URL, title, last used, group) when they change, at most once a minute; pages visited (URL, title, time).
- Private tabs are filtered out before anything is queued (`content.private`), with a test that fails the build if one gets through.
  Query strings and fragments on sign-in/reset-style URLs are dropped.
- Offline: a small queue on the phone, sent later. A "Share with Keel" switch in Settings turns it all off.

## Box
- Small hub on its own address (proposed crownest.arizerner.com): unprivileged, socket-activated, like the reader and journal apps.
- The phone's requests are signed with a key made in the phone's secure hardware. Pairing: a single-use link card in #browser.
  Nothing secret in the APK, since its download address is public.
- The reply to each send carries waiting commands: group, ungroup, close, open. Nothing else can be asked of the phone.
- The web process can't read the trail: it only drops requests in a spool that root empties into /var/lib/crownest-trail/private, read only by
  this session. Page text is never sent in this version.
- `hooks.arizerner.com` isn't enough: it's one-way, so Keel couldn't change tabs.

## Order
1. Ari OKs the address. 2. ops reviews the hub design. 3. Hub + pairing. 4. Phone sends tabs and visits. 5. Commands back. 6. "Sort my tabs".

## Open
- Closing tabs: always on Ari's tap in this version.
