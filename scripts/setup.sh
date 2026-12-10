#!/usr/bin/env bash
# Rip Stream server installer.
#
#   sudo ./scripts/setup.sh              # native install (systemd), asks a few questions
#   sudo ./scripts/setup.sh --docker     # Navidrome + Rip Stream with docker compose
#   sudo ./scripts/setup.sh -y           # accept every default, no questions
#
# Options:
#   --docker            use docker compose instead of a native install
#   --no-navidrome      don't install Navidrome (you already run one)
#   --no-service        don't install/start the systemd unit (NixOS: use deploy/nixos)
#   --music-root DIR    Navidrome music folder        (default /var/lib/navidrome/music)
#   --navidrome-data D  Navidrome data folder (DB)     (default /var/lib/navidrome/data)
#   --host ADDR         address the server listens on  (default 127.0.0.1)
#   --port N            port                           (default 5050)
#   --cli-name NAME     name of the terminal command   (default rip-stream)
#                       e.g. rip, music, dl… or "install" (then normal
#                       `install` usage still goes to coreutils)
#   --cli-dir DIR       where to put it                (default /usr/local/bin)
#   --no-cli            don't install the terminal command
#   -y, --yes           non-interactive
#
# Everything is documented step by step in docs/SETUP.md.
set -euo pipefail

REPO="$(cd "$(dirname "$0")/.." && pwd)"
PREFIX=/opt/ripstream
ETC=/etc/ripstream
STATE=/var/lib/ripstream
MUSIC_ROOT=/var/lib/navidrome/music
ND_DATA=/var/lib/navidrome/data
HOST=127.0.0.1
PORT=5050
MODE=native
WITH_NAVIDROME=1
WITH_SERVICE=1
WITH_CLI=1
CLI_NAME=""
CLI_DIR=/usr/local/bin
YES=0

c_b=$'\033[1m'; c_g=$'\033[32m'; c_y=$'\033[33m'; c_r=$'\033[31m'; c_0=$'\033[0m'
step() { printf '\n%s==> %s%s\n' "$c_b" "$*" "$c_0"; }
ok()   { printf '%s  ok%s %s\n' "$c_g" "$c_0" "$*"; }
warn() { printf '%s  !%s  %s\n' "$c_y" "$c_0" "$*"; }
die()  { printf '%serror:%s %s\n' "$c_r" "$c_0" "$*" >&2; exit 1; }
ask()  { # ask VAR "question" default
  local __v=$1 q=$2 d=${3:-} a
  if [ "$YES" = 1 ] || [ ! -t 0 ]; then printf -v "$__v" '%s' "$d"; return; fi
  read -r -p "  $q${d:+ [$d]}: " a || true
  printf -v "$__v" '%s' "${a:-$d}"
}
ask_secret() {
  local __v=$1 q=$2 a
  if [ "$YES" = 1 ] || [ ! -t 0 ]; then printf -v "$__v" ''; return; fi
  read -r -s -p "  $q (empty = skip): " a || true; echo
  printf -v "$__v" '%s' "$a"
}

while [ $# -gt 0 ]; do
  case "$1" in
    --docker) MODE=docker ;;
    --no-navidrome) WITH_NAVIDROME=0 ;;
    --no-service) WITH_SERVICE=0 ;;
    --music-root) MUSIC_ROOT=$2; shift ;;
    --navidrome-data) ND_DATA=$2; shift ;;
    --host) HOST=$2; shift ;;
    --port) PORT=$2; shift ;;
    --cli-name) CLI_NAME=$2; shift ;;
    --cli-dir) CLI_DIR=$2; shift ;;
    --no-cli) WITH_CLI=0 ;;
    -y|--yes) YES=1 ;;
    -h|--help) sed -n '2,25p' "$0"; exit 0 ;;
    *) die "unknown option $1 (see --help)" ;;
  esac
  shift
done

[ "$(id -u)" = 0 ] || die "run as root (sudo $0)"

# ---------------------------------------------------------------- packages
detect_os() {
  if [ -e /etc/NIXOS ]; then echo nixos
  elif command -v apt-get >/dev/null; then echo apt
  elif command -v dnf >/dev/null; then echo dnf
  elif command -v pacman >/dev/null; then echo pacman
  else echo unknown; fi
}
OS=$(detect_os)

install_pkgs() {
  step "Installing system packages ($OS)"
  case "$OS" in
    apt)    export DEBIAN_FRONTEND=noninteractive
            apt-get update -qq
            apt-get install -y -qq python3 python3-venv python3-pip ffmpeg sqlite3 curl ca-certificates >/dev/null ;;
    dnf)    dnf install -y -q python3 python3-pip ffmpeg-free sqlite curl ;;
    pacman) pacman -Sy --noconfirm --needed python python-pip ffmpeg sqlite curl >/dev/null ;;
    nixos)  for b in python3 ffmpeg curl; do command -v $b >/dev/null || \
              warn "$b missing: add it to environment.systemPackages (see docs/SETUP.md#nixos)"; done ;;
    *)      warn "unknown distro: make sure python3 (with venv), ffmpeg and curl are installed" ;;
  esac
  command -v python3 >/dev/null || die "python3 is required"
  ok "python $(python3 -c 'import sys;print(sys.version.split()[0])')"
}

need_docker() {
  command -v docker >/dev/null && return
  [ "$OS" = nixos ] && die "enable docker: virtualisation.docker.enable = true; then nixos-rebuild switch"
  step "Installing Docker (get.docker.com)"
  curl -fsSL https://get.docker.com | sh
  systemctl enable --now docker
}

# ---------------------------------------------------------------- CLI
# install_cli <python> <music dir> <server url>
install_cli() {
  [ "$WITH_CLI" = 1 ] || return 0
  local py=$1 music=$2 url=$3 cur
  step "Terminal command"
  # Name chosen before? keep it as the default
  cur=$(cat "$ETC/cli-name" 2>/dev/null || true)
  [ -z "$CLI_NAME" ] && ask CLI_NAME "Name of the command (rip-stream, rip, music, install…)" "${cur:-rip-stream}"
  CLI_NAME=${CLI_NAME:-rip-stream}
  [[ "$CLI_NAME" =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || die "invalid command name: $CLI_NAME"

  local target="$CLI_DIR/$CLI_NAME" existing
  existing=$(command -v "$CLI_NAME" 2>/dev/null || true)
  if [ "$CLI_NAME" = install ]; then
    warn "'install <music link>' will rip; every other use goes to the real coreutils install"
  elif [ -n "$existing" ] && [ "$existing" != "$target" ] && ! grep -qs RIPSTREAM_CLI_NAME "$existing"; then
    die "'$CLI_NAME' is already a command ($existing). Pick another name with --cli-name."
  fi

  mkdir -p "$CLI_DIR" "$ETC"
  install -m 755 "$REPO/server/install" "$PREFIX/server/ripstream-cli"
  # Remove the wrapper of a previously chosen name
  if [ -n "$cur" ] && [ "$cur" != "$CLI_NAME" ] && grep -qs RIPSTREAM_CLI_NAME "$CLI_DIR/$cur"; then
    rm -f "$CLI_DIR/$cur"; ok "removed old command '$cur'"
  fi
  cat > "$target" <<WRAP
#!/bin/sh
# Rip Stream terminal command (generated by scripts/setup.sh, docs/CLI.md)
export RIPSTREAM_CLI_NAME="$CLI_NAME"
export MUSIC_DIR="\${MUSIC_DIR:-$music}"
export RIPSTREAM_URL="\${RIPSTREAM_URL:-$url}"
exec "$py" "$PREFIX/server/ripstream-cli" "\$@"
WRAP
  chmod 755 "$target"
  echo "$CLI_NAME" > "$ETC/cli-name"
  if [ "$CLI_NAME" = install ]; then ok "install <music link>   (config: ~/.config/streamrip-cli.json, docs/CLI.md)"
  else ok "$CLI_NAME <link or \"Artist - Title\">   (config: ~/.config/streamrip-cli.json, docs/CLI.md)"; fi
  case ":$PATH:" in *":$CLI_DIR:"*) ;; *) warn "$CLI_DIR is not in your PATH: add it, or use --cli-dir" ;; esac
}

# ---------------------------------------------------------------- docker mode
if [ "$MODE" = docker ]; then
  need_docker
  cd "$REPO"
  step "Configuring docker compose"
  if [ ! -f .env ]; then
    cp .env.example .env
    ask SID "Spotify client ID (optional, see docs/SETUP.md#spotify)" ""
    if [ -n "$SID" ]; then
      ask_secret SSEC "Spotify client secret"
      sed -i "s#^SPOTIFY_CLIENT_ID=.*#SPOTIFY_CLIENT_ID=$SID#; s#^SPOTIFY_CLIENT_SECRET=.*#SPOTIFY_CLIENT_SECRET=$SSEC#" .env
    fi
    chmod 600 .env
  fi
  mkdir -p music/FLAC data/navidrome data/ripstream
  chown -R "$(sed -n 's/^PUID=//p' .env):$(sed -n 's/^PGID=//p' .env)" music data/navidrome
  step "Starting containers"
  docker compose up -d --build
  ok "Navidrome  http://$(hostname -I 2>/dev/null | awk '{print $1}'):4533  (open it once to create the admin user)"
  ok "Rip Stream http://$(hostname -I 2>/dev/null | awk '{print $1}'):5050"
  mkdir -p "$PREFIX/server"
  install_cli "$(command -v python3 || echo /usr/bin/python3)" "$REPO/music/FLAC" "http://127.0.0.1:5050"
  echo; echo "Next: docs/SETUP.md step 5 (Deezer ARL) and docs/ANDROID.md."
  exit 0
fi

# ---------------------------------------------------------------- native mode
install_pkgs

step "Copying the server to $PREFIX"
mkdir -p "$PREFIX/server" "$PREFIX/dist" "$ETC" "$STATE"
cp -r "$REPO/server/app.py" "$REPO/server/static" "$PREFIX/server/"
ok "$PREFIX/server"

step "Python virtualenv ($PREFIX/venv)"
[ -x "$PREFIX/venv/bin/python" ] || python3 -m venv "$PREFIX/venv"
"$PREFIX/venv/bin/pip" install -q --upgrade pip
"$PREFIX/venv/bin/pip" install -q -r "$REPO/server/requirements.txt"
ok "streamrip $("$PREFIX/venv/bin/pip" show streamrip | sed -n 's/^Version: //p'), yt-dlp $("$PREFIX/venv/bin/yt-dlp" --version)"

step "Configuration ($ETC)"
ask MUSIC_ROOT "Navidrome music folder" "$MUSIC_ROOT"
ask ND_DATA "Navidrome data folder (contains navidrome.db)" "$ND_DATA"
mkdir -p "$MUSIC_ROOT/FLAC"
if [ ! -f "$ETC/ripstream.env" ]; then
  ask SID "Spotify client ID (optional, see docs/SETUP.md#spotify)" ""
  SSEC=""; [ -n "$SID" ] && ask_secret SSEC "Spotify client secret"
  sed -e "s#^SPOTIFY_CLIENT_ID=.*#SPOTIFY_CLIENT_ID=$SID#" \
      -e "s#^SPOTIFY_CLIENT_SECRET=.*#SPOTIFY_CLIENT_SECRET=$SSEC#" \
      -e "s#^MUSIC_DIR=.*#MUSIC_DIR=$MUSIC_ROOT/FLAC#" \
      -e "s#^NAVIDROME_DB=.*#NAVIDROME_DB=$ND_DATA/navidrome.db#" \
      -e "s#^STREAMRIP_CONFIG=.*#STREAMRIP_CONFIG=$ETC/streamrip.toml#" \
      -e "s#^RIPSTREAM_VENV_BIN=.*#RIPSTREAM_VENV_BIN=$PREFIX/venv/bin#" \
      -e "s#^JOBS_FILE=.*#JOBS_FILE=$STATE/jobs.json#" \
      -e "s#^APK_PATH=.*#APK_PATH=$PREFIX/dist/rip-stream.apk#" \
      -e "s#^RIPSTREAM_HOST=.*#RIPSTREAM_HOST=$HOST#" \
      -e "s#^RIPSTREAM_PORT=.*#RIPSTREAM_PORT=$PORT#" \
      "$REPO/server/.env.example" > "$ETC/ripstream.env"
  chmod 600 "$ETC/ripstream.env"
  ok "wrote $ETC/ripstream.env"
else
  ok "kept existing $ETC/ripstream.env"
fi
if [ ! -f "$ETC/streamrip.toml" ]; then
  sed -e "s#^folder = .*#folder = \"$MUSIC_ROOT/FLAC\"#" \
      -e "s#^downloads_path = .*#downloads_path = \"$STATE/downloads.db\"#" \
      -e "s#^failed_downloads_path = .*#failed_downloads_path = \"$STATE/failed_downloads.db\"#" \
      -e "s#^video_downloads_folder = .*#video_downloads_folder = \"$STATE/videos\"#" \
      "$REPO/server/config/streamrip.example.toml" > "$ETC/streamrip.toml"
  ok "wrote $ETC/streamrip.toml (no ARL inside: every user sends their own)"
else
  ok "kept existing $ETC/streamrip.toml"
fi

# ---------------------------------------------------------------- navidrome
if [ "$WITH_NAVIDROME" = 1 ]; then
  step "Navidrome"
  if curl -fsS -m 3 "http://127.0.0.1:4533/rest/ping.view" >/dev/null 2>&1 \
     || { command -v docker >/dev/null && docker ps --format '{{.Names}}' | grep -qx navidrome; }; then
    ok "already running"
  elif [ "$OS" = nixos ]; then
    warn "NixOS: import deploy/nixos/navidrome.nix instead (docs/SETUP.md#nixos)"
  else
    need_docker
    mkdir -p "$ND_DATA"
    chown -R 1000:1000 "$ND_DATA" "$MUSIC_ROOT"
    docker run -d --name navidrome --restart unless-stopped --user 1000:1000 \
      -p 127.0.0.1:4533:4533 -e ND_SCANSCHEDULE='@every 5m' \
      -v "$ND_DATA:/data" -v "$MUSIC_ROOT:/music:ro" deluan/navidrome:latest >/dev/null
    ok "started on http://127.0.0.1:4533 (open it once to create the admin user)"
  fi
fi

# ---------------------------------------------------------------- service
if [ "$WITH_SERVICE" = 1 ] && [ "$OS" != nixos ] && command -v systemctl >/dev/null; then
  step "systemd service"
  install -m 644 "$REPO/deploy/systemd/ripstream.service" /etc/systemd/system/ripstream.service
  systemctl daemon-reload
  systemctl enable --now ripstream >/dev/null 2>&1
  systemctl restart ripstream
  for _ in $(seq 20); do curl -fsS -m 2 "http://127.0.0.1:$PORT/" >/dev/null 2>&1 && break; sleep 1; done
  if curl -fsS -m 2 "http://127.0.0.1:$PORT/" >/dev/null 2>&1; then ok "ripstream is up on $HOST:$PORT"
  else warn "not answering yet: journalctl -u ripstream -e"; fi
elif [ "$OS" = nixos ]; then
  warn "NixOS: import deploy/nixos/ripstream.nix and run nixos-rebuild switch"
fi

install_cli "$PREFIX/venv/bin/python" "$MUSIC_ROOT/FLAC" "http://127.0.0.1:$PORT"

cat <<EOF

${c_b}Done.${c_0}
  1. Open Navidrome once and create your admin user.
  2. Get your Deezer ARL (docs/SETUP.md, step 5).
  3. Make the server reachable from your phone (docs/EXPOSE.md:
     Tailscale, Cloudflare Tunnel or nginx).
  4. Build or download the app and connect (docs/ANDROID.md).
EOF
