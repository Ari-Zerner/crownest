#!/bin/bash
# Install or update CrowNest's hub (ops runs it after review; browser owns the code). Safe to re-run.
#   hub/install.sh crownest.arizerner.com [seafox.arizerner.com]   (the DNS records must exist first)
#   The second host serves only private-page links, /p/<32 hex> (a stub; Seafox shows the page): Ari #general 7835,
#   "URL should be seafox not crownest". crownest's /p/ links keep working.
# - unprivileged user crownest-web; code in /opt/crownest-web (root-owned); CLI /root/bin/crownest-tabs
# - /var/lib/crownest-trail: pub/ (root writes, web reads), spool/ (web writes, root empties), private/ (root only: the trail)
# - socket-activated on 127.0.0.1:8799, exits after 5 min idle; crownest-tabs-ingest.path (root) empties the spool
set -euo pipefail
HOST=${1:?usage: install.sh <hostname> [private-pages hostname]}
PAGES=${2:-seafox.arizerner.com}
SRC=$(cd "$(dirname "$0")" && pwd)
ST=/var/lib/crownest-trail
U=crownest-web
python3 "$SRC/test_hub.py"
id $U &>/dev/null || useradd --system --no-create-home --shell /usr/sbin/nologin $U
install -d -m 755 /opt/crownest-web
install -m 644 "$SRC/server.py" /opt/crownest-web/
install -m 700 "$SRC/crownest-tabs" /root/bin/crownest-tabs
install -d -m 711 $ST
install -d -m 750 -o root -g $U $ST/pub
install -d -m 700 -o $U -g $U $ST/spool
install -d -m 700 $ST/private

cat > /etc/systemd/system/crownest-web.socket <<UNIT
[Unit]
Description=CrowNest hub (socket)

[Socket]
ListenStream=127.0.0.1:8799

[Install]
WantedBy=sockets.target
UNIT

cat > /etc/systemd/system/crownest-web.service <<UNIT
[Unit]
Description=CrowNest hub (browser project)
Requires=crownest-web.socket

[Service]
User=$U
ExecStart=/usr/bin/python3 -I /opt/crownest-web/server.py
MemoryMax=120M
TasksMax=40
UMask=0077
NoNewPrivileges=yes
ProtectSystem=strict
ProtectHome=yes
PrivateTmp=yes
PrivateDevices=yes
PrivateNetwork=yes
ProtectKernelTunables=yes
ProtectKernelModules=yes
ProtectControlGroups=yes
CapabilityBoundingSet=
RestrictAddressFamilies=AF_INET
RestrictNamespaces=yes
LockPersonality=yes
ProtectClock=yes
MemoryDenyWriteExecute=yes
SystemCallFilter=@system-service
InaccessiblePaths=$ST/private
ReadWritePaths=$ST/spool
UNIT

cat > /etc/systemd/system/crownest-tabs-ingest.path <<UNIT
[Unit]
Description=CrowNest hub: new requests to store

[Path]
DirectoryNotEmpty=$ST/spool

[Install]
WantedBy=paths.target
UNIT

# The sleep keeps a half-written file, which ingest leaves alone, from making this spin.
cat > /etc/systemd/system/crownest-tabs-ingest.service <<UNIT
[Unit]
Description=CrowNest hub: store new requests

[Service]
Type=oneshot
Environment=HOME=/root PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
ExecStart=/root/bin/crownest-tabs ingest
ExecStartPost=/bin/sleep 3
UNIT

cat > /etc/caddy/conf.d/crownest.caddy <<CADDY
$HOST {
	request_body {
		max_size 1MB
	}
	header Strict-Transport-Security "max-age=31536000"
	reverse_proxy 127.0.0.1:8799
}

$PAGES {
	header Strict-Transport-Security "max-age=31536000"
	@page {
		method GET HEAD
		path_regexp ^/p/[0-9a-f]{32}$
	}
	handle @page {
		reverse_proxy 127.0.0.1:8799
	}
	handle {
		respond 404
	}
}
CADDY
caddy validate --config /etc/caddy/Caddyfile >/dev/null 2>&1 ||
  { echo "Caddy config is invalid; check /etc/caddy/conf.d/crownest.caddy" >&2; exit 1; }

/root/bin/crownest-tabs ingest
systemctl daemon-reload
systemctl enable --now crownest-web.socket crownest-tabs-ingest.path
systemctl stop crownest-web.service 2>/dev/null || true
systemctl reload caddy
echo "CrowNest hub installed at https://$HOST (private-page links also at https://$PAGES/p/)"
