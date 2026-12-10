#!/usr/bin/env bash
# Update Rip Stream after `git pull`: server code, Python deps, restart.
#   sudo ./scripts/update.sh            # native install
#   sudo ./scripts/update.sh --docker   # docker compose
set -euo pipefail
REPO="$(cd "$(dirname "$0")/.." && pwd)"
if [ "${1:-}" = "--docker" ]; then
  cd "$REPO" && docker compose up -d --build && exit 0
fi
[ "$(id -u)" = 0 ] || { echo "run as root" >&2; exit 1; }
P=/opt/ripstream
cp -r "$REPO/server/app.py" "$REPO/server/static" "$P/server/"
install -m 755 "$REPO/server/install" "$P/server/ripstream-cli"
sed -i "1s#.*#\#!$P/venv/bin/python#" "$P/server/ripstream-cli"
"$P/venv/bin/pip" install -q -r "$REPO/server/requirements.txt"
# yt-dlp breaks often when sites change: always take the newest one.
"$P/venv/bin/pip" install -q -U yt-dlp
systemctl restart ripstream 2>/dev/null || echo "restart your ripstream service (NixOS: systemctl restart ripstream)"
echo "updated."
