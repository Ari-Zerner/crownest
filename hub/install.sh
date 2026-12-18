#!/bin/bash
# Install or update Seafox's hub (ops runs it after review; browser owns the code). Safe to re-run.
#   hub/install.sh [seafox.arizerner.com]   (the DNS record must exist first)
# The hub answers at seafox.arizerner.com and, for Seafox builds from before the rename, at crownest.arizerner.com
# (Ari, #browser 2026-12-18: "Make sure crownest is replaced with seafox everywhere it's used").
# - unprivileged user seafox-web; code in /opt/seafox-web (root-owned); CLI /root/bin/seafox-tabs (crownest-tabs: a link to it)
# - /var/lib/seafox-trail: pub/ (root writes, web reads), spool/ (web writes, root empties), private/ (root only: the trail)
# - socket-activated on 127.0.0.1:8799, exits after 5 min idle; seafox-tabs-ingest.path (root) empties the spool
# - first run after the rename moves the crownest-named user, data, log and units over (once)
set -euo pipefail
HOST=${1:-seafox.arizerner.com}
OLD_HOST=crownest.arizerner.com
SRC=$(cd "$(dirname "$0")" && pwd)
ST=/var/lib/seafox-trail
U=seafox-web
python3 "$SRC/test_hub.py"
# The rename, once: stop the old units, then move the user, data and log under their seafox names (uid and files unchanged).
if [ -e /etc/systemd/system/seafox-web.socket ]; then
  systemctl disable --now seafox-tabs-ingest.path seafox-web.socket 2>/dev/null || true
  systemctl stop seafox-web.service seafox-tabs-ingest.service 2>/dev/null || true
  rm -f /etc/systemd/system/seafox-web.socket /etc/systemd/system/seafox-web.service \
        /etc/systemd/system/seafox-tabs-ingest.path /etc/systemd/system/seafox-tabs-ingest.service
  systemctl daemon-reload
fi
if id crownest-web &>/dev/null && ! id $U &>/dev/null; then usermod -l $U crownest-web; groupmod -n $U crownest-web; fi
if [ -d /var/lib/crownest-trail ] && [ ! -e $ST ]; then mv /var/lib/crownest-trail $ST; fi
if [ -f /var/log/crownest-tabs.log ] && [ ! -e /var/log/seafox-tabs.log ]; then mv /var/log/crownest-tabs.log /var/log/seafox-tabs.log; fi
rm -rf /opt/crownest-web
rm -f /etc/caddy/conf.d/crownest.caddy
id $U &>/dev/null || useradd --system --no-create-home --shell /usr/sbin/nologin $U
install -d -m 755 /opt/seafox-web
install -m 644 "$SRC/server.py" /opt/seafox-web/
install -m 700 "$SRC/seafox-tabs" /root/bin/seafox-tabs
ln -sfn seafox-tabs /root/bin/crownest-tabs   # the old name still works
install -d -m 711 $ST
install -d -m 750 -o root -g $U $ST/pub
install -d -m 700 -o $U -g $U $ST/spool
install -d -m 700 $ST/private

cat > /etc/systemd/system/seafox-web.socket <<UNIT
[Unit]
Description=Seafox hub (socket)

[Socket]
ListenStream=127.0.0.1:8799

[Install]
WantedBy=sockets.target
UNIT

cat > /etc/systemd/system/seafox-web.service <<UNIT
[Unit]
Description=Seafox hub (browser project)
Requires=seafox-web.socket

[Service]
User=$U
ExecStart=/usr/bin/python3 -I /opt/seafox-web/server.py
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

cat > /etc/systemd/system/seafox-tabs-ingest.path <<UNIT
[Unit]
Description=Seafox hub: new requests to store

[Path]
DirectoryNotEmpty=$ST/spool

[Install]
WantedBy=paths.target
UNIT

# The sleep keeps a half-written file, which ingest leaves alone, from making this spin.
cat > /etc/systemd/system/seafox-tabs-ingest.service <<UNIT
[Unit]
Description=Seafox hub: store new requests

[Service]
Type=oneshot
Environment=HOME=/root PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
ExecStart=/root/bin/seafox-tabs ingest
ExecStartPost=/bin/sleep 3
UNIT

cat > /etc/caddy/conf.d/seafox.caddy <<CADDY
$HOST, $OLD_HOST {
	request_body {
		max_size 1MB
	}
	header Strict-Transport-Security "max-age=31536000"
	reverse_proxy 127.0.0.1:8799
}
CADDY
caddy validate --config /etc/caddy/Caddyfile >/dev/null 2>&1 ||
  { echo "Caddy config is invalid; check /etc/caddy/conf.d/seafox.caddy" >&2; exit 1; }

/root/bin/seafox-tabs ingest
systemctl daemon-reload
systemctl enable --now seafox-web.socket seafox-tabs-ingest.path
systemctl stop seafox-web.service 2>/dev/null || true
systemctl reload caddy
echo "Seafox hub installed at https://$HOST (and https://$OLD_HOST)"
