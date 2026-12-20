cd "$(dirname "$0")"
set -e
SUDO=$(command -v sudo || true)
(command -v dnf >/dev/null && $SUDO dnf install -y -q gtk3 dbus-glib libXt alsa-lib xz bzip2 tar python3-pip || { $SUDO apt-get update -qq; $SUDO apt-get install -y -qq libx11-xcb1 libgtk-3-0 libdbus-glib-1-2 libxt6 libasound2t64 xz-utils python3-pip; }) 2>&1 | tail -4 || echo "deps step failed"
curl -sL "https://download.mozilla.org/?product=firefox-latest-ssl&os=linux64&lang=en-US" | tar xJ
V=$(curl -sI https://github.com/mozilla/geckodriver/releases/latest | tr -d '\r' | sed -n 's#^location: .*/tag/##Ip'); curl -sL "https://github.com/mozilla/geckodriver/releases/download/$V/geckodriver-$V-linux64.tar.gz" | tar xz
miss(){ ldd firefox/*.so firefox/firefox 2>/dev/null | awk '/not found/{print $1}' | sort -u; }
for i in 1 2 3; do M=$(miss | grep -v -E "^lib(moz|xul|nss|nspr|ssl3|smime|plc|plds|lgpl|gkcodecs)" || true); [ -n "$M" ] || break; echo "missing:" $M; for l in $M; do $SUDO dnf install -y -q "$l()(64bit)" 2>&1 | tail -1 || true; done; done
firefox/firefox --version || true; firefox/firefox -headless -screenshot /tmp/x.png about:blank 2>&1 | tail -3 || true
python3 -m venv v && v/bin/pip -q install selenium cryptography
v/bin/python t.py
