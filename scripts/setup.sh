#!/usr/bin/env bash
# Rip Stream interactive installer.
#
#   sudo ./scripts/setup.sh              first run: step-by-step questions, then a
#                                        settings menu to review before installing.
#                                        Next runs: opens the settings menu with
#                                        your saved answers (change, re-apply).
#   sudo ./scripts/setup.sh --settings   go straight to the settings menu
#   sudo ./scripts/setup.sh --wizard     ask every question again
#   sudo ./scripts/setup.sh -y           no questions: saved settings or defaults
#   sudo ./scripts/setup.sh --accounts   log the server in to Deezer / Qobuz / Tidal /
#                                        Spotify (cookie or login link), shared by all users
#   sudo ./scripts/setup.sh --uninstall  remove service, command and program files
#                                        (keeps music, Navidrome and settings)
#
# Any setting can also be given on the command line (useful with -y):
#   --mode native|docker   --prefix DIR   --data-dir DIR   --host ADDR   --port N
#   --music-root DIR       --navidrome install|existing|none
#   --storage local|drive  --drive-remote REMOTE:FOLDER  --drive-cache DIR
#   --drive-cache-size 10G (music on Google Drive through rclone, docs/STORAGE.md)
#   --navidrome-port N     --navidrome-url URL   --navidrome-data DIR
#   --quality flac|mp3-320|mp3-128   (Deezer)   --match-score 0.55
#   --default-source deezer|qobuz|tidal|youtube|soundcloud
#   --tidal-quality hires|flac|aac   --qobuz-quality hires|hires-96|flac|mp3-320
#   --format flac|mp3|flac+mp3       --fallback yes|no   (users can change both)
#   --cli-name NAME (or "none")      --cli-dir DIR
#   --expose none|tailscale|cloudflare|nginx   --public-url URL   --domain NAME
#   --build-apk yes|no
#   --docker  (= --mode docker)      --no-navidrome (= --navidrome existing)
#   --no-cli  (= --cli-name none)    --no-service (files only, don't start)
#
# Settings are saved in /etc/ripstream/setup.conf (mode 600).
# Step-by-step guide: docs/SETUP.md
set -euo pipefail

REPO="$(cd "$(dirname "$0")/.." && pwd)"
ETC=/etc/ripstream
CONF="$ETC/setup.conf"

# ------------------------------------------------------------------ look & feel
if [ -t 1 ]; then
  B=$'\033[1m'; D=$'\033[2m'; G=$'\033[32m'; Y=$'\033[33m'; R=$'\033[31m'; C=$'\033[36m'; N=$'\033[0m'
else B=; D=; G=; Y=; R=; C=; N=; fi
step() { printf '\n%s==> %s%s\n' "$B" "$*" "$N"; }
ok()   { printf '%s  ✓%s %s\n' "$G" "$N" "$*"; }
warn() { printf '%s  !%s %s\n' "$Y" "$N" "$*"; }
die()  { printf '%serror:%s %s\n' "$R" "$N" "$*" >&2; exit 1; }
hint() { printf '%s    %s%s\n' "$D" "$*" "$N"; }
section() { printf '\n%s── %s %s%s\n' "$C$B" "$1" "$(printf '─%.0s' $(seq 1 $((50 - ${#1}))))" "$N"; }

INTERACTIVE=1
[ -t 0 ] || INTERACTIVE=0

# ------------------------------------------------------------------ settings
# Defaults. Saved values (setup.conf) and command-line flags override them.
S_MODE=native
S_PREFIX=/opt/ripstream
S_DATA_DIR=/var/lib/ripstream
S_HOST=127.0.0.1
S_PORT=5050
S_MUSIC_ROOT=/var/lib/navidrome/music
S_STORAGE=local
S_DRIVE_REMOTE=gdrive:music
S_DRIVE_CACHE=/var/cache/ripstream-drive
S_DRIVE_CACHE_SIZE=10G
S_ND_MODE=install
S_ND_PORT=4533
S_ND_URL=http://127.0.0.1:4533
S_ND_DATA=/var/lib/navidrome/data
S_QUALITY=flac
S_MATCH=0.55
S_DEFAULT_SOURCE=deezer
S_TIDAL_QUALITY=flac
S_QOBUZ_QUALITY=flac
S_FORMAT=flac+mp3
S_FALLBACK=yes
S_SPOTIFY_ID=
S_SPOTIFY_SECRET=
S_CLI_NAME=rip-stream
S_CLI_DIR=/usr/local/bin
S_EXPOSE=none
S_DOMAIN=
S_CF_TOKEN=
S_PUBLIC_URL=
S_BUILD_APK=no
SETTINGS=(MODE PREFIX DATA_DIR HOST PORT MUSIC_ROOT ND_MODE ND_PORT ND_URL ND_DATA QUALITY
          DEFAULT_SOURCE TIDAL_QUALITY QOBUZ_QUALITY FORMAT FALLBACK MATCH SPOTIFY_ID SPOTIFY_SECRET CLI_NAME CLI_DIR EXPOSE DOMAIN CF_TOKEN PUBLIC_URL BUILD_APK
          STORAGE DRIVE_REMOTE DRIVE_CACHE DRIVE_CACHE_SIZE)

load_settings() {
  [ -r "$CONF" ] || return 1
  local line k v
  while IFS= read -r line; do
    [[ "$line" =~ ^S_([A-Z_]+)=(.*)$ ]] || continue
    k=${BASH_REMATCH[1]}; v=${BASH_REMATCH[2]}
    v=${v#\'}; v=${v%\'}; v=${v//\'\\\'\'/\'}
    [[ " ${SETTINGS[*]} " == *" $k "* ]] && printf -v "S_$k" '%s' "$v"
  done < "$CONF"
  return 0
}
save_settings() {
  mkdir -p "$ETC"; local k v
  umask 077
  { echo "# Rip Stream settings, written by scripts/setup.sh. Edit with: sudo ./scripts/setup.sh --settings"
    for k in "${SETTINGS[@]}"; do v="S_$k"; v=${!v}; printf "S_%s='%s'\n" "$k" "${v//\'/\'\\\'\'}"; done
  } > "$CONF"
  umask 022
}

# ------------------------------------------------------------------ prompts
# ask VAR "Question" [validator]   (default = current value of VAR)
ask() {
  local __v=$1 q=$2 check=${3:-} cur a err
  cur=${!__v}
  while :; do
    read -r -p "  $q ${D}[${cur:-empty}]${N}: " a || a=""
    a=${a:-$cur}
    [ "$a" = "-" ] && a=""        # "-" clears a value
    if [ -n "$check" ] && ! err=$($check "$a"); then printf '%s    %s%s\n' "$R" "$err" "$N"; continue; fi
    printf -v "$__v" '%s' "$a"; return
  done
}
# ask_secret VAR "Question": hidden input, Enter keeps the current value
ask_secret() {
  local __v=$1 q=$2 a state="not set"
  [ -n "${!__v}" ] && state="set, Enter keeps it, - clears"
  read -r -s -p "  $q ${D}[$state]${N}: " a || a=""; echo
  [ "$a" = "-" ] && { printf -v "$__v" ''; return; }
  [ -n "$a" ] && printf -v "$__v" '%s' "$a"
  return 0
}
# choose VAR "Question" value1 "description1" value2 "description2" ...
choose() {
  local __v=$1 q=$2; shift 2
  local -a vals=() descs=(); local i=1 a cur=${!__v} def=1
  while [ $# -gt 0 ]; do vals+=("$1"); descs+=("$2"); shift 2; done
  echo "  $q"
  for i in "${!vals[@]}"; do
    local mark=" "; [ "${vals[$i]}" = "$cur" ] && { mark="•"; def=$((i+1)); }
    printf '   %s %s%d)%s %-10s %s%s%s\n' "$mark" "$B" $((i+1)) "$N" "${vals[$i]}" "$D" "${descs[$i]}" "$N"
  done
  while :; do
    read -r -p "  Choice ${D}[$def]${N}: " a || a=""
    a=${a:-$def}
    if [[ "$a" =~ ^[0-9]+$ ]] && [ "$a" -ge 1 ] && [ "$a" -le ${#vals[@]} ]; then
      printf -v "$__v" '%s' "${vals[$((a-1))]}"; return; fi
    for i in "${!vals[@]}"; do [ "$a" = "${vals[$i]}" ] && { printf -v "$__v" '%s' "$a"; return; }; done
    printf '%s    pick 1-%d%s\n' "$R" ${#vals[@]} "$N"
  done
}
yesno() { # yesno VAR "Question"  (VAR holds yes/no)
  choose "$1" "$2" yes "" no ""
}
choose_source() {
  choose "$1" "$2" \
    deezer     "FLAC, needs a Deezer Premium ARL cookie (server or each user)" \
    qobuz      "FLAC up to 24-bit, needs a Qobuz Studio/Sublime account" \
    tidal      "FLAC up to 24-bit, needs a Tidal HiFi login (link)" \
    youtube    "no account, lossy (Opus/AAC kept as is)" \
    soundcloud "no account, lossy, mixes and indie uploads"
}

# ------------------------------------------------------------------ validators
v_path()  { [[ "$1" = /* ]] || { echo "must be an absolute path (start with /)"; return 1; }; }
v_port()  { [[ "$1" =~ ^[0-9]+$ ]] && [ "$1" -ge 1 ] && [ "$1" -le 65535 ] || { echo "a number 1-65535"; return 1; }
            if port_busy "$1" && ! port_ours "$1"; then echo "port $1 is already used by another program"; return 1; fi; }
v_host()  { [[ "$1" =~ ^([0-9]{1,3}\.){3}[0-9]{1,3}$ || "$1" = "::" || "$1" = "::1" ]] || { echo "an IP address, e.g. 127.0.0.1 or 0.0.0.0"; return 1; }; }
v_url()   { [ -z "$1" ] || [[ "$1" =~ ^https?://[^[:space:]]+$ ]] || { echo "must start with http:// or https://"; return 1; }; }
v_score() { [[ "$1" =~ ^(0(\.[0-9]+)?|1(\.0+)?)$ ]] || { echo "a number between 0 and 1, e.g. 0.55"; return 1; }; }
v_cli()   { [ "$1" = none ] && return 0
            [[ "$1" =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || { echo "letters, digits, . _ - only"; return 1; }
            local e; e=$(command -v "$1" 2>/dev/null || true)
            if [ "$1" != install ] && [ -n "$e" ] && ! grep -qs RIPSTREAM_CLI_NAME "$e"; then
              echo "'$1' is already a command ($e): pick another name"; return 1; fi; }
v_remote(){ [[ "$1" =~ ^[A-Za-z0-9_.-]+:[^[:space:]]*$ ]] || { echo "an rclone remote and folder, e.g. gdrive:music"; return 1; }; }
v_size()  { [[ "$1" =~ ^[0-9]+[KMGT]$ ]] || { echo "a size like 10G or 500M"; return 1; }; }
v_domain(){ [ -z "$1" ] || [[ "$1" =~ ^[A-Za-z0-9.-]+\.[A-Za-z]{2,}$ ]] || { echo "a domain like rip.example.com"; return 1; }; }

port_busy() { command -v ss >/dev/null && ss -Hltn "sport = :$1" 2>/dev/null | grep -q .; }
port_ours() { # the port belongs to a previous Rip Stream / Navidrome install
  [ "$1" = "$(sed -n "s/^S_PORT='\(.*\)'/\1/p" "$CONF" 2>/dev/null)" ] || \
  [ "$1" = "$(sed -n "s/^S_ND_PORT='\(.*\)'/\1/p" "$CONF" 2>/dev/null)" ]; }

# ------------------------------------------------------------------ derived values
quality_num() { case "$S_QUALITY" in flac) echo 2 ;; mp3-320) echo 1 ;; *) echo 0 ;; esac; }
tidal_num()   { case "$S_TIDAL_QUALITY" in hires) echo 3 ;; flac) echo 2 ;; *) echo 1 ;; esac; }
qobuz_num()   { case "$S_QOBUZ_QUALITY" in hires) echo 4 ;; hires-96) echo 3 ;; flac) echo 2 ;; *) echo 1 ;; esac; }
default_public_url() {
  case "$S_EXPOSE" in
    tailscale) local ip; ip=$(tailscale ip -4 2>/dev/null | head -1)
               if [ "$S_HOST" = 127.0.0.1 ]; then echo "https://$(tailscale status --json 2>/dev/null | sed -n 's/.*"DNSName": *"\([^"]*\)\.".*/\1/p' | head -1)"
               else echo "http://${ip:-100.x.y.z}:$S_PORT"; fi ;;
    cloudflare|nginx) [ -n "$S_DOMAIN" ] && echo "https://$S_DOMAIN" ;;
    *) echo "http://$(hostname -I 2>/dev/null | awk '{print $1}'):$S_PORT" ;;
  esac
}

# ------------------------------------------------------------------ wizard
wizard() {
  printf '\n%sRip Stream setup%s\n' "$B" "$N"
  hint "Press Enter to keep the value in [brackets]. Type - to clear a value."
  hint "You'll see a summary of everything before anything is installed."

  section "1. Install type"
  choose S_MODE "How do you want to run it?" \
    native "systemd service + Python venv (recommended)" \
    docker "everything in Docker containers"

  section "2. Folders & network"
  if [ "$S_MODE" = native ]; then
    ask S_PREFIX "Install folder (program files)" v_path
    ask S_DATA_DIR "Data folder (job history, download database)" v_path
  else
    [ "$S_DATA_DIR" = /var/lib/ripstream ] && S_DATA_DIR="$REPO/data/ripstream"
    ask S_DATA_DIR "Data folder for the containers" v_path
  fi
  hint "127.0.0.1 = only this machine (safe; use a tunnel/proxy/Tailscale Serve in front)"
  hint "0.0.0.0   = every network interface (then firewall it)"
  ask S_HOST "Listen address" v_host
  ask S_PORT "Port" v_port

  section "3. Navidrome (music server)"
  choose S_ND_MODE "Navidrome:" \
    install  "install it for me (Docker)" \
    existing "I already run Navidrome" \
    none     "skip, I'll set it up later"
  ask S_MUSIC_ROOT "Music folder (Rip Stream writes into <folder>/FLAC)" v_path
  ask_storage
  if [ "$S_ND_MODE" = install ]; then
    ask S_ND_PORT "Navidrome port" v_port
    ask S_ND_DATA "Navidrome data folder" v_path
    if [ "$S_MODE" = docker ]; then S_ND_URL="http://navidrome:4533"; else S_ND_URL="http://127.0.0.1:$S_ND_PORT"; fi
  else
    [ "$S_MODE" = docker ] && [[ "$S_ND_URL" == *127.0.0.1* ]] && S_ND_URL=${S_ND_URL/127.0.0.1/host.docker.internal}
    ask S_ND_URL "Navidrome address (as seen from this server)" v_url
    ask S_ND_DATA "Navidrome data folder (contains navidrome.db, - if unknown)"
  fi

  section "4. Downloads"
  hint "Where songs come from (docs/SOURCES.md). Users can change it in the app or with"
  hint "the CLI's -s option; this is what they get by default."
  choose_source S_DEFAULT_SOURCE "Default source:"
  choose S_QUALITY "Deezer quality:" \
    flac    "lossless FLAC (needs Deezer Premium/HiFi)" \
    mp3-320 "MP3 320 kbps" \
    mp3-128 "MP3 128 kbps (free accounts)"
  choose S_TIDAL_QUALITY "Tidal quality:" \
    hires "FLAC up to 24-bit/192 kHz (HiFi Plus / current Tidal plans)" \
    flac  "FLAC 16-bit/44.1 kHz, CD quality" \
    aac   "AAC 320 kbps"
  choose S_QOBUZ_QUALITY "Qobuz quality:" \
    hires    "FLAC up to 24-bit/192 kHz" \
    hires-96 "FLAC up to 24-bit/96 kHz" \
    flac     "FLAC 16-bit/44.1 kHz, CD quality" \
    mp3-320  "MP3 320 kbps"
  choose S_FORMAT "Format (what ends up in the library):" \
    flac+mp3 "FLAC when the source has it, else MP3" \
    flac     "FLAC only: lossy songs are skipped" \
    mp3      "MP3 320 only: smaller files"
  yesno S_FALLBACK "Look for songs missing on the source on the other sources (then YouTube, SoundCloud)?"
  hint "Logins (Deezer cookie, Qobuz password, Tidal/Spotify link) come after the install:"
  hint "you'll be asked, or run  sudo ./scripts/setup.sh --accounts  any time."
  hint "How close a title must be to accept a match: higher = fewer wrong songs, more 'missing'"
  ask S_MATCH "Match strictness (0-1)" v_score

  section "5. Spotify API keys (optional)"
  hint "Free at https://developer.spotify.com/dashboard → Create app. Without them"
  hint "Spotify links still work, but big playlists and artists are slower."
  ask S_SPOTIFY_ID "Client ID"
  [ -n "$S_SPOTIFY_ID" ] && ask_secret S_SPOTIFY_SECRET "Client secret"

  section "6. Terminal command"
  hint "Rip from the terminal: <name> <link>. Examples: rip-stream, rip, music."
  hint "'install' works too (normal install usage still goes to coreutils). 'none' = skip."
  ask S_CLI_NAME "Command name" v_cli
  [ "$S_CLI_NAME" != none ] && ask S_CLI_DIR "Put it in" v_path

  section "7. Reaching it from your phone"
  choose S_EXPOSE "How will your phone connect?" \
    none       "same network / I'll do it myself (docs/EXPOSE.md)" \
    tailscale  "Tailscale (private, nothing on the internet)" \
    cloudflare "Cloudflare Tunnel (public HTTPS, no open port)" \
    nginx      "nginx + Let's Encrypt (public IP, ports 80/443)"
  case "$S_EXPOSE" in
    cloudflare)
      hint "Create the tunnel: Cloudflare → Zero Trust → Networks → Tunnels → Create → Cloudflared."
      hint "Copy the token from the install command (the long string after --token)."
      ask_secret S_CF_TOKEN "Tunnel token"
      ask S_DOMAIN "Public hostname you'll give it (e.g. rip.example.com)" v_domain ;;
    nginx)
      ask S_DOMAIN "Domain pointing to this server (e.g. rip.example.com)" v_domain ;;
  esac
  [ -z "$S_PUBLIC_URL" ] && S_PUBLIC_URL=$(default_public_url)
  ask S_PUBLIC_URL "Address the app will use" v_url

  section "8. Android app"
  hint "Builds the APK (downloads JDK/Android SDK parts if missing, ~1 GB) and serves it"
  hint "at <address>/download/rip-stream.apk. You can also do it later: scripts/build-apk.sh"
  yesno S_BUILD_APK "Build the Android app now?"
}

ask_storage() {
  choose S_STORAGE "Where is the music kept?" \
    local "on this server's disk" \
    drive "on Google Drive (mounted with rclone; this disk keeps only a cache)"
  [ "$S_STORAGE" = drive ] || return 0
  hint "Same quality: the FLAC files are stored on Drive as they are. Songs you play"
  hint "and new downloads stay in the cache on this disk; older ones are read from Drive."
  ask S_DRIVE_REMOTE "rclone remote and Drive folder (remote:folder)" v_remote
  ask S_DRIVE_CACHE "Cache folder on this disk" v_path
  ask S_DRIVE_CACHE_SIZE "Cache size" v_size
}

# ------------------------------------------------------------------ settings menu
show_settings() {
  local sec; sec() { [ -n "$1" ] && echo "set" || echo "${D}not set${N}"; }
  printf '\n%sSettings%s %s(saved in %s)%s\n' "$B" "$N" "$D" "$CONF" "$N"
  local i=0
  row() { i=$((i+1)); printf '  %s%2d%s  %-24s %s\n' "$B" "$i" "$N" "$1" "$2"; }
  row "Install type"        "$S_MODE"
  if [ "$S_MODE" = native ]; then row "Install folder" "$S_PREFIX"; else row "Install folder" "${D}(docker: $REPO)${N}"; fi
  row "Data folder"         "$S_DATA_DIR"
  row "Listen address"      "$S_HOST"
  row "Port"                "$S_PORT"
  row "Music folder"        "$S_MUSIC_ROOT  ${D}→ FLAC/${N}"
  row "Navidrome"           "$S_ND_MODE"
  row "Navidrome port"      "$([ "$S_ND_MODE" = install ] && echo "$S_ND_PORT" || echo "${D}–${N}")"
  row "Navidrome address"   "$S_ND_URL"
  row "Navidrome data"      "${S_ND_DATA:-${D}–${N}}"
  row "Default source"      "$S_DEFAULT_SOURCE"
  row "Deezer quality"      "$S_QUALITY"
  row "Tidal quality"       "$S_TIDAL_QUALITY"
  row "Qobuz quality"       "$S_QOBUZ_QUALITY"
  row "Format"              "$S_FORMAT"
  row "Other sources"       "$S_FALLBACK"
  row "Match strictness"    "$S_MATCH"
  row "Spotify client ID"   "${S_SPOTIFY_ID:-${D}not set${N}}"
  row "Spotify secret"      "$(sec "$S_SPOTIFY_SECRET")"
  row "Command name"        "$S_CLI_NAME"
  row "Command folder"      "$S_CLI_DIR"
  row "Phone access"        "$S_EXPOSE"
  row "Domain"              "${S_DOMAIN:-${D}–${N}}"
  row "Cloudflare token"    "$(sec "$S_CF_TOKEN")"
  row "App address"         "${S_PUBLIC_URL:-${D}–${N}}"
  row "Build Android app"   "$S_BUILD_APK"
  row "Music storage"       "$([ "$S_STORAGE" = drive ] && echo "Google Drive  ${D}$S_DRIVE_REMOTE, cache $S_DRIVE_CACHE ($S_DRIVE_CACHE_SIZE)${N}" || echo local)"
}
edit_setting() {
  local auto_url; auto_url=$(default_public_url)   # was the app address still automatic?
  case "$1" in
    1)  choose S_MODE "Install type:" native "systemd + venv" docker "Docker containers" ;;
    2)  [ "$S_MODE" = native ] && ask S_PREFIX "Install folder" v_path || warn "docker mode installs from the repo folder" ;;
    3)  ask S_DATA_DIR "Data folder" v_path ;;
    4)  ask S_HOST "Listen address (127.0.0.1 or 0.0.0.0)" v_host ;;
    5)  ask S_PORT "Port" v_port ;;
    6)  ask S_MUSIC_ROOT "Music folder" v_path ;;
    7)  choose S_ND_MODE "Navidrome:" install "install it (Docker)" existing "I already run one" none "skip" ;;
    8)  ask S_ND_PORT "Navidrome port" v_port
        [ "$S_ND_MODE" = install ] && [ "$S_MODE" = native ] && S_ND_URL="http://127.0.0.1:$S_ND_PORT" ;;
    9)  ask S_ND_URL "Navidrome address (from the server)" v_url ;;
    10) ask S_ND_DATA "Navidrome data folder" ;;
    11) choose_source S_DEFAULT_SOURCE "Default source:" ;;
    12) choose S_QUALITY "Deezer quality:" flac "FLAC" mp3-320 "MP3 320" mp3-128 "MP3 128" ;;
    13) choose S_TIDAL_QUALITY "Tidal quality:" hires "FLAC up to 24-bit" flac "FLAC 16/44.1" aac "AAC 320" ;;
    14) choose S_QOBUZ_QUALITY "Qobuz quality:" hires "FLAC 24/192" hires-96 "FLAC 24/96" flac "FLAC 16/44.1" mp3-320 "MP3 320" ;;
    15) choose S_FORMAT "Format:" flac+mp3 "FLAC, else MP3" flac "FLAC only" mp3 "MP3 320 only" ;;
    16) yesno S_FALLBACK "Look for missing songs on the other sources?" ;;
    17) ask S_MATCH "Match strictness (0-1)" v_score ;;
    18) ask S_SPOTIFY_ID "Spotify client ID" ;;
    19) ask_secret S_SPOTIFY_SECRET "Spotify client secret" ;;
    20) ask S_CLI_NAME "Command name (none = no command)" v_cli ;;
    21) ask S_CLI_DIR "Command folder" v_path ;;
    22) choose S_EXPOSE "Phone access:" none "do it myself" tailscale "Tailscale" cloudflare "Cloudflare Tunnel" nginx "nginx + Let's Encrypt" ;;
    23) ask S_DOMAIN "Domain" v_domain ;;
    24) ask_secret S_CF_TOKEN "Cloudflare tunnel token" ;;
    25) ask S_PUBLIC_URL "Address the app will use" v_url ;;
    26) yesno S_BUILD_APK "Build the Android app?" ;;
    26) ask_storage ;;
    *)  warn "no setting $1" ;;
  esac
  # keep an automatic app address in sync with port / access / domain changes
  if [ "$1" != 25 ] && [ "$S_PUBLIC_URL" = "$auto_url" ]; then S_PUBLIC_URL=$(default_public_url); fi
  return 0
}
menu() {
  local a
  while :; do
    show_settings
    printf '\n  %s[number]%s change   %s[Enter]%s install / apply   %sw%s wizard   %sa%s accounts   %ss%s save & quit   %sq%s quit\n' \
      "$B" "$N" "$B" "$N" "$B" "$N" "$B" "$N" "$B" "$N" "$B" "$N"
    read -r -p "  > " a || a=q
    case "$a" in
      "") return 0 ;;
      w)  wizard ;;
      a)  if installed; then accounts_menu; else warn "install first (Enter), the logins are offered right after"; fi ;;
      s)  save_settings; ok "saved to $CONF"; exit 0 ;;
      q)  echo "  nothing changed."; exit 0 ;;
      *[!0-9]*) warn "type a number, Enter, w, a, s or q" ;;
      *)  edit_setting "$a" ;;
    esac
  done
}

# ------------------------------------------------------------------ system helpers
detect_os() {
  if [ -e /etc/NIXOS ]; then echo nixos
  elif command -v apt-get >/dev/null; then echo apt
  elif command -v dnf >/dev/null; then echo dnf
  elif command -v pacman >/dev/null; then echo pacman
  else echo unknown; fi
}
OS=$(detect_os)

install_pkgs() {
  step "System packages ($OS)"
  case "$OS" in
    apt)    export DEBIAN_FRONTEND=noninteractive
            apt-get update -qq
            apt-get install -y -qq python3 python3-venv python3-pip ffmpeg sqlite3 curl ca-certificates iproute2 >/dev/null ;;
    dnf)    dnf install -y -q python3 python3-pip ffmpeg-free sqlite curl iproute ;;
    pacman) pacman -Sy --noconfirm --needed python python-pip ffmpeg sqlite curl iproute2 >/dev/null ;;
    nixos)  for b in python3 ffmpeg curl; do command -v $b >/dev/null || \
              warn "$b missing: run inside nix-shell -p python3 ffmpeg (docs/SETUP.md#nixos)"; done ;;
    *)      warn "unknown distro: make sure python3 (with venv), ffmpeg and curl are installed" ;;
  esac
  command -v python3 >/dev/null || die "python3 is required"
  ok "python $(python3 -c 'import sys;print(sys.version.split()[0])')"
}

need_docker() {
  command -v docker >/dev/null && return
  [ "$OS" = nixos ] && die "enable Docker first: virtualisation.docker.enable = true; then nixos-rebuild switch"
  step "Installing Docker (get.docker.com)"
  curl -fsSL https://get.docker.com | sh
  systemctl enable --now docker
}

wait_http() { local _; for _ in $(seq 30); do curl -fsS -m 2 "$1" >/dev/null 2>&1 && return 0; sleep 1; done; return 1; }

# ------------------------------------------------------------------ music storage
# Navidrome rescans on its own every 5 min for a local folder. On Drive a full walk
# costs more and Rip Stream asks for a scan after each job, so once an hour is enough.
nd_scan_schedule() { [ "$S_STORAGE" = drive ] && echo "@every 1h" || echo "@every 5m"; }

MUSIC_UNIT=/etc/systemd/system/ripstream-music.service

install_rclone() {
  command -v rclone >/dev/null && command -v fusermount3 >/dev/null && return 0
  case "$OS" in
    apt)    apt-get install -y -qq rclone fuse3 >/dev/null ;;
    dnf)    dnf install -y -q rclone fuse3 ;;
    pacman) pacman -S --noconfirm --needed rclone fuse3 >/dev/null ;;
    *)      command -v rclone >/dev/null || die "install rclone and fuse3, then run this again" ;;
  esac
  command -v rclone >/dev/null || die "rclone didn't install"
}

setup_storage() {
  if [ "$S_STORAGE" != drive ]; then
    if [ -f "$MUSIC_UNIT" ]; then
      step "Music storage: this disk"
      systemctl disable --now ripstream-music >/dev/null 2>&1 || true
      rm -f "$MUSIC_UNIT"; systemctl daemon-reload
      ok "Google Drive mount removed"
      hint "Your songs are still on Drive. Copy them here with: rclone copy $S_DRIVE_REMOTE $S_MUSIC_ROOT -P"
    fi
    return 0
  fi
  step "Music storage: Google Drive ($S_DRIVE_REMOTE)"
  if [ "$OS" = nixos ]; then
    warn "NixOS: import deploy/nixos/music-drive.nix (remote $S_DRIVE_REMOTE, folder $S_MUSIC_ROOT), then nixos-rebuild switch"
    return 0
  fi
  install_rclone
  local remote=${S_DRIVE_REMOTE%%:*}
  if ! rclone listremotes 2>/dev/null | grep -qx "$remote:"; then
    [ "$INTERACTIVE" = 1 ] && [ "$YES" = 0 ] || die "no rclone remote '$remote': run  rclone config  first (docs/STORAGE.md)"
    hint "Connect Google Drive: n (new remote), name: $remote, storage: drive."
    hint "Leave client_id empty, or use your own to avoid Google's 'rate limit exceeded' (docs/STORAGE.md)."
    hint "No browser on this server? Answer n to 'Use web browser' and follow what rclone prints."
    rclone config
    rclone listremotes | grep -qx "$remote:" || die "remote '$remote' wasn't created"
  fi
  rclone mkdir "$S_DRIVE_REMOTE" || die "can't reach $S_DRIVE_REMOTE (check: rclone lsd $remote:)"
  ok "Drive folder $S_DRIVE_REMOTE"

  # Songs already in the folder would be hidden under the mount: upload them first.
  if ! mountpoint -q "$S_MUSIC_ROOT" && [ -n "$(ls -A "$S_MUSIC_ROOT" 2>/dev/null)" ]; then
    local size up=yes; size=$(du -sh "$S_MUSIC_ROOT" | cut -f1)
    if [ "$INTERACTIVE" = 1 ] && [ "$YES" = 0 ]; then
      yesno up "Upload the $size already in $S_MUSIC_ROOT to Drive now (needed to keep it)?"
    fi
    [ "$up" = yes ] || die "$S_MUSIC_ROOT isn't empty: upload it first (rclone copy $S_MUSIC_ROOT $S_DRIVE_REMOTE -P) or move it away"
    step "Uploading $size to $S_DRIVE_REMOTE (hours for a big library; safe to re-run)"
    rclone copy "$S_MUSIC_ROOT" "$S_DRIVE_REMOTE" --transfers 4 --checkers 8 --drive-chunk-size 64M -P
    rclone check "$S_MUSIC_ROOT" "$S_DRIVE_REMOTE" --one-way --size-only || die "upload incomplete: run setup again to resume"
    local keep; keep="$S_MUSIC_ROOT.local-$(date +%Y%m%d)"
    mv "$S_MUSIC_ROOT" "$keep"; mkdir -p "$S_MUSIC_ROOT"
    ok "uploaded; the local copy is kept in $keep (delete it once you're happy)"
  fi

  mkdir -p "$S_DRIVE_CACHE"
  sed -e "s#@RCLONE@#$(command -v rclone)#" -e "s#@REMOTE@#$S_DRIVE_REMOTE#" \
      -e "s#@MUSIC_ROOT@#$S_MUSIC_ROOT#g" -e "s#@CACHE_DIR@#$S_DRIVE_CACHE#g" \
      -e "s#@CACHE_SIZE@#$S_DRIVE_CACHE_SIZE#g" \
      -e "s#@RCLONE_CONFIG@#$(rclone config file | tail -1)#" \
      "$REPO/deploy/systemd/ripstream-music.service" > "$MUSIC_UNIT"
  systemctl daemon-reload
  systemctl enable ripstream-music >/dev/null 2>&1
  systemctl restart ripstream-music
  local _; for _ in $(seq 20); do mountpoint -q "$S_MUSIC_ROOT" && break; sleep 1; done
  if mountpoint -q "$S_MUSIC_ROOT"; then ok "Drive mounted at $S_MUSIC_ROOT (cache $S_DRIVE_CACHE, $S_DRIVE_CACHE_SIZE)"
  else die "Drive mount didn't come up: journalctl -u ripstream-music -e"; fi
  mkdir -p "$S_MUSIC_ROOT/FLAC"
}

# ------------------------------------------------------------------ install steps
write_env() { # native: /etc/ripstream/ripstream.env from the settings
  umask 077
  cat > "$ETC/ripstream.env" <<EOF
# Generated by scripts/setup.sh from $CONF.
# Change settings with: sudo ./scripts/setup.sh --settings  (manual edits are overwritten)
SPOTIFY_CLIENT_ID=$S_SPOTIFY_ID
SPOTIFY_CLIENT_SECRET=$S_SPOTIFY_SECRET
NAVIDROME_URL=$S_ND_URL
MUSIC_DIR=$S_MUSIC_ROOT/FLAC
NAVIDROME_DB=${S_ND_DATA:+$S_ND_DATA/navidrome.db}
STREAMRIP_CONFIG=$ETC/streamrip.toml
RIPSTREAM_VENV_BIN=$S_PREFIX/venv/bin
JOBS_FILE=$S_DATA_DIR/jobs.json
SESSION_CONFIG_DIR=/run/ripstream/sessions
APK_PATH=$S_PREFIX/dist/rip-stream.apk
DEEZER_QUALITY=$(quality_num)
TIDAL_QUALITY=$(tidal_num)
QOBUZ_QUALITY=$(qobuz_num)
DEFAULT_SOURCE=$S_DEFAULT_SOURCE
DEFAULT_FORMAT=$S_FORMAT
FALLBACK=$([ "$S_FALLBACK" = yes ] && echo 1 || echo 0)
ACCOUNTS_FILE=$ETC/accounts.json
YTDLP_COOKIES=$ETC/youtube-cookies.txt
MIN_FREE_MB=300
MIN_MATCH_SCORE=$S_MATCH
RIPSTREAM_HOST=$S_HOST
RIPSTREAM_PORT=$S_PORT
STORAGE=$S_STORAGE
DRIVE_CACHE_DIR=$([ "$S_STORAGE" = drive ] && echo "$S_DRIVE_CACHE")
EOF
  umask 022
  ok "$ETC/ripstream.env"
}

write_streamrip_conf() {
  local f=$ETC/streamrip.toml
  [ -f "$f" ] || cp "$REPO/server/config/streamrip.example.toml" "$f"
  sed -i -e "s#^folder = .*#folder = \"$S_MUSIC_ROOT/FLAC\"#" \
         -e "s#^downloads_path = .*#downloads_path = \"$S_DATA_DIR/downloads.db\"#" \
         -e "s#^failed_downloads_path = .*#failed_downloads_path = \"$S_DATA_DIR/failed_downloads.db\"#" \
         -e "s#^video_downloads_folder = .*#video_downloads_folder = \"$S_DATA_DIR/videos\"#" "$f"
  ok "$f ${D}(no logins inside: server accounts live in $ETC/accounts.json)${N}"
}

install_navidrome_docker() { # native mode only
  if docker ps -a --format '{{.Names}}' | grep -qx navidrome; then
    local cur; cur=$(docker port navidrome 4533/tcp 2>/dev/null | head -1 | sed 's/.*://')
    if [ "$cur" = "$S_ND_PORT" ]; then ok "Navidrome container already running on $S_ND_PORT"; return; fi
    docker rm -f navidrome >/dev/null
  fi
  mkdir -p "$S_ND_DATA" "$S_MUSIC_ROOT/FLAC"
  chown -R 1000:1000 "$S_ND_DATA"
  chown 1000:1000 "$S_MUSIC_ROOT" "$S_MUSIC_ROOT/FLAC"
  docker run -d --name navidrome --restart unless-stopped --user 1000:1000 \
    -p "$S_HOST:$S_ND_PORT:4533" -e ND_SCANSCHEDULE="$(nd_scan_schedule)" \
    -v "$S_ND_DATA:/data" -v "$S_MUSIC_ROOT:/music:ro" deluan/navidrome:latest >/dev/null
  ok "Navidrome on http://$S_HOST:$S_ND_PORT"
}

install_native() {
  install_pkgs

  step "Program files ($S_PREFIX)"
  mkdir -p "$S_PREFIX/server" "$S_PREFIX/dist" "$ETC" "$S_DATA_DIR" "$S_MUSIC_ROOT/FLAC"
  cp -r "$REPO/server/app.py" "$REPO/server/accounts.py" "$REPO/server/media_sources.py" "$REPO/server/static" "$S_PREFIX/server/"
  [ -x "$S_PREFIX/venv/bin/python" ] || python3 -m venv "$S_PREFIX/venv"
  "$S_PREFIX/venv/bin/pip" install -q --upgrade pip
  "$S_PREFIX/venv/bin/pip" install -q -r "$REPO/server/requirements.txt"
  ok "streamrip $("$S_PREFIX/venv/bin/pip" show streamrip | sed -n 's/^Version: //p'), yt-dlp $("$S_PREFIX/venv/bin/yt-dlp" --version)"

  step "Configuration ($ETC)"
  write_env
  write_streamrip_conf

  if [ "$S_ND_MODE" = install ]; then
    step "Navidrome"
    if [ "$OS" = nixos ]; then warn "NixOS: import deploy/nixos/navidrome.nix instead (docs/SETUP.md#nixos)"
    else need_docker; install_navidrome_docker; fi
  fi

  if [ "$WITH_SERVICE" = 1 ] && [ "$OS" != nixos ] && command -v systemctl >/dev/null; then
    step "Service"
    sed -e "s#/opt/ripstream#$S_PREFIX#g" -e "s#/etc/ripstream#$ETC#g" \
      "$REPO/deploy/systemd/ripstream.service" > /etc/systemd/system/ripstream.service
    systemctl daemon-reload
    systemctl enable ripstream >/dev/null 2>&1
    systemctl restart ripstream
    if wait_http "http://127.0.0.1:$S_PORT/health" || wait_http "http://$S_HOST:$S_PORT/health"; then
      ok "ripstream running on $S_HOST:$S_PORT"
    else warn "not answering yet: journalctl -u ripstream -e"; fi
  elif [ "$OS" = nixos ]; then
    warn "NixOS: import deploy/nixos/ripstream.nix (set the paths to $S_PREFIX), then nixos-rebuild switch"
  fi
}

install_docker() {
  need_docker
  step "Docker configuration ($REPO/.env)"
  local profiles=""; [ "$S_ND_MODE" = install ] && profiles=navidrome
  local nd_data=${S_ND_DATA:-$REPO/data/navidrome}
  umask 077
  cat > "$REPO/.env" <<EOF
# Generated by scripts/setup.sh. Change with: sudo ./scripts/setup.sh --settings
COMPOSE_PROFILES=$profiles
BIND=$S_HOST
RIPSTREAM_PORT=$S_PORT
NAVIDROME_PORT=$S_ND_PORT
NAVIDROME_URL=$S_ND_URL
MUSIC_ROOT=$S_MUSIC_ROOT
NAVIDROME_DATA=$nd_data
DATA_DIR=$S_DATA_DIR
PUID=1000
PGID=1000
DEEZER_QUALITY=$(quality_num)
TIDAL_QUALITY=$(tidal_num)
QOBUZ_QUALITY=$(qobuz_num)
DEFAULT_SOURCE=$S_DEFAULT_SOURCE
DEFAULT_FORMAT=$S_FORMAT
FALLBACK=$([ "$S_FALLBACK" = yes ] && echo 1 || echo 0)
MIN_FREE_MB=300
MIN_MATCH_SCORE=$S_MATCH
SPOTIFY_CLIENT_ID=$S_SPOTIFY_ID
SPOTIFY_CLIENT_SECRET=$S_SPOTIFY_SECRET
STORAGE=$S_STORAGE
DRIVE_CACHE=$([ "$S_STORAGE" = drive ] && echo "$S_DRIVE_CACHE" || echo "$S_DATA_DIR/drive-cache")
ND_SCANSCHEDULE=$(nd_scan_schedule)
EOF
  umask 022
  ok ".env"
  mkdir -p "$S_MUSIC_ROOT/FLAC" "$S_DATA_DIR" "$nd_data"
  [ "$S_ND_MODE" = install ] && chown -R 1000:1000 "$nd_data" && chown 1000:1000 "$S_MUSIC_ROOT" "$S_MUSIC_ROOT/FLAC"
  step "Starting containers"
  (cd "$REPO" && docker compose up -d --build --remove-orphans)
  wait_http "http://127.0.0.1:$S_PORT/health" && ok "ripstream running on $S_HOST:$S_PORT" \
    || warn "not answering yet: docker compose logs ripstream"
  S_PREFIX_DOCKER=/opt/ripstream   # where the terminal command lives
}

install_cli() {
  local old; old=$(cat "$ETC/cli-name" 2>/dev/null || true)
  if [ -n "$old" ] && [ "$old" != "$S_CLI_NAME" ]; then
    for d in "$S_CLI_DIR" /usr/local/bin; do
      grep -qs RIPSTREAM_CLI_NAME "$d/$old" && rm -f "$d/$old" && ok "removed old command '$old'"
    done
  fi
  if [ "$S_CLI_NAME" = none ]; then rm -f "$ETC/cli-name"; return; fi
  step "Terminal command"
  local prefix=$S_PREFIX py music="$S_MUSIC_ROOT/FLAC"
  if [ "$S_MODE" = docker ]; then prefix=${S_PREFIX_DOCKER:-/opt/ripstream}; py=$(command -v python3 || echo /usr/bin/python3)
  else py="$S_PREFIX/venv/bin/python"; fi
  mkdir -p "$prefix/server" "$S_CLI_DIR"
  install -m 755 "$REPO/server/install" "$prefix/server/ripstream-cli"
  cat > "$S_CLI_DIR/$S_CLI_NAME" <<WRAP
#!/bin/sh
# Rip Stream terminal command (generated by scripts/setup.sh, docs/CLI.md)
export RIPSTREAM_CLI_NAME="$S_CLI_NAME"
export MUSIC_DIR="\${MUSIC_DIR:-$music}"
export RIPSTREAM_URL="\${RIPSTREAM_URL:-http://127.0.0.1:$S_PORT}"
exec "$py" "$prefix/server/ripstream-cli" "\$@"
WRAP
  chmod 755 "$S_CLI_DIR/$S_CLI_NAME"
  echo "$S_CLI_NAME" > "$ETC/cli-name"
  if [ "$S_CLI_NAME" = install ]; then ok "install <music link>  ${D}(other install usage → coreutils)${N}"
  else ok "$S_CLI_NAME <link or \"Artist - Title\">"; fi
  case ":$PATH:" in *":$S_CLI_DIR:"*) ;; *) warn "$S_CLI_DIR is not in your PATH" ;; esac
  [ -f "$HOME/.config/streamrip-cli.json" ] || hint "first create ~/.config/streamrip-cli.json (docs/CLI.md)"
}

setup_expose() {
  case "$S_EXPOSE" in
    tailscale)
      step "Tailscale"
      if ! command -v tailscale >/dev/null; then
        warn "Tailscale isn't installed: curl -fsSL https://tailscale.com/install.sh | sh && tailscale up"
      elif [ "$S_HOST" = 127.0.0.1 ]; then
        tailscale serve --bg --https=443 "http://127.0.0.1:$S_PORT" >/dev/null 2>&1 \
          && ok "Tailscale Serve: https on your tailnet → 127.0.0.1:$S_PORT" \
          || warn "tailscale serve failed (enable HTTPS in the Tailscale admin → DNS)"
      else
        ok "reachable on http://$(tailscale ip -4 | head -1):$S_PORT"
        hint "allow port $S_PORT only on tailscale0 in your firewall (docs/EXPOSE.md)"
      fi ;;
    cloudflare)
      step "Cloudflare Tunnel"
      if [ -z "$S_CF_TOKEN" ]; then warn "no tunnel token set (setting 24)"; return; fi
      need_docker
      docker rm -f ripstream-cloudflared >/dev/null 2>&1 || true
      docker run -d --name ripstream-cloudflared --restart unless-stopped --network host \
        cloudflare/cloudflared:latest tunnel --no-autoupdate run --token "$S_CF_TOKEN" >/dev/null
      ok "cloudflared running (container ripstream-cloudflared)"
      hint "In the tunnel → Public Hostname → Add: ${S_DOMAIN:-rip.example.com} → HTTP → localhost:$S_PORT"
      [ "$S_ND_MODE" = install ] && hint "For other music apps add e.g. music.<domain> → HTTP → localhost:$S_ND_PORT" ;;
    nginx)
      step "nginx + Let's Encrypt"
      [ -n "$S_DOMAIN" ] || { warn "no domain set (setting 23)"; return; }
      case "$OS" in
        apt) apt-get install -y -qq nginx certbot python3-certbot-nginx >/dev/null ;;
        dnf) dnf install -y -q nginx certbot python3-certbot-nginx ;;
        pacman) pacman -S --noconfirm --needed nginx certbot certbot-nginx >/dev/null ;;
        *) warn "install nginx and certbot yourself"; return ;;
      esac
      mkdir -p /etc/nginx/conf.d
      cat > /etc/nginx/conf.d/ripstream.conf <<EOF
# Generated by scripts/setup.sh
limit_req_zone \$binary_remote_addr zone=riplogin:1m rate=10r/m;
server {
    listen 80;
    server_name $S_DOMAIN;
    location / {
        proxy_pass http://127.0.0.1:$S_PORT;
        proxy_http_version 1.1;
        proxy_set_header Upgrade \$http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_set_header Host \$host;
        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto \$scheme;
        proxy_read_timeout 3600s;
        proxy_buffering off;
    }
    location = /api/login {
        limit_req zone=riplogin burst=5 nodelay;
        proxy_pass http://127.0.0.1:$S_PORT/api/login;
    }
}
EOF
      nginx -t >/dev/null 2>&1 && systemctl enable --now nginx >/dev/null 2>&1 && systemctl reload nginx \
        && ok "nginx: http://$S_DOMAIN → 127.0.0.1:$S_PORT" || { warn "nginx config test failed: nginx -t"; return; }
      certbot --nginx -d "$S_DOMAIN" --non-interactive --agree-tos --register-unsafely-without-email --redirect >/dev/null 2>&1 \
        && ok "HTTPS certificate for $S_DOMAIN" \
        || warn "certbot failed: check that $S_DOMAIN points to this server and port 80 is open, then: certbot --nginx -d $S_DOMAIN" ;;
  esac
}

build_apk() {
  [ "$S_BUILD_APK" = yes ] || return 0
  step "Android app"
  local dest
  if [ "$S_MODE" = docker ]; then dest="$S_DATA_DIR/rip-stream.apk"; else dest="$S_PREFIX/dist/rip-stream.apk"; fi
  local owner=${SUDO_USER:-root}
  # build as the normal user when run with sudo (Gradle caches, signing key in their home)
  if [ "$owner" != root ]; then
    sudo -u "$owner" "$REPO/scripts/build-apk.sh" --server "$S_PUBLIC_URL" --publish "/tmp/rip-stream-$$.apk" \
      && install -m 644 "/tmp/rip-stream-$$.apk" "$dest" && rm -f "/tmp/rip-stream-$$.apk"
  else
    "$REPO/scripts/build-apk.sh" --server "$S_PUBLIC_URL" --publish "$dest"
  fi && ok "download it on the phone: ${S_PUBLIC_URL%/}/download/rip-stream.apk" \
     || warn "APK build failed: run scripts/build-apk.sh by hand (docs/ANDROID.md)"
}

# ------------------------------------------------------------------ accounts
installed() { if [ "$S_MODE" = docker ]; then [ -f "$REPO/.env" ]; else [ -f "$S_PREFIX/server/accounts.py" ]; fi; }
run_accounts() { # server/accounts.py with the server's environment
  if [ "$S_MODE" = docker ]; then
    (cd "$REPO" && docker compose exec ripstream python /app/accounts.py "$@")
  else
    ( set -a; . "$ETC/ripstream.env"; set +a
      "$S_PREFIX/venv/bin/python" "$S_PREFIX/server/accounts.py" "$@" )
  fi
}
accounts_menu() {
  local a v
  while :; do
    printf '\n%sServer accounts%s %s(used by every user who has not connected their own)%s\n' "$B" "$N" "$D" "$N"
    run_accounts status || warn "could not read the accounts (is the server installed?)"
    printf '\n  %s1%s Deezer   paste the "arl" cookie from deezer.com (docs/SETUP.md, step 5)\n' "$B" "$N"
    printf '  %s2%s Qobuz    email + password (Studio/Sublime plan to download)\n' "$B" "$N"
    printf '  %s3%s Tidal    open a login link, approve, done\n' "$B" "$N"
    printf '  %s4%s Spotify  login link for private playlists (needs the Spotify API keys)\n' "$B" "$N"
    printf '  %sr%s remove one   %sd%s default source (%s)   %s[Enter]%s done\n' "$B" "$N" "$B" "$N" "$S_DEFAULT_SOURCE" "$B" "$N"
    read -r -p "  > " a || a=""
    case "$a" in
      "") return 0 ;;
      1) run_accounts deezer || true ;;
      2) run_accounts qobuz || true ;;
      3) run_accounts tidal || true ;;
      4) if [ -z "$S_SPOTIFY_ID" ]; then warn "set the Spotify client ID/secret first (settings 18-19)"
         else run_accounts spotify || true; fi ;;
      r) v=; choose v "Remove which login?" deezer "" qobuz "" tidal "" spotify ""
         run_accounts remove "$v" || true ;;
      d) choose_source S_DEFAULT_SOURCE "Default source:"; save_settings
         if [ "$S_MODE" = docker ]; then sed -i "s/^DEFAULT_SOURCE=.*/DEFAULT_SOURCE=$S_DEFAULT_SOURCE/" "$REPO/.env"
           (cd "$REPO" && docker compose up -d ripstream >/dev/null 2>&1)
         else sed -i "s/^DEFAULT_SOURCE=.*/DEFAULT_SOURCE=$S_DEFAULT_SOURCE/" "$ETC/ripstream.env"
           systemctl restart ripstream 2>/dev/null || true; fi
         ok "default source: $S_DEFAULT_SOURCE" ;;
      *) warn "type 1-4, r, d or Enter" ;;
    esac
  done
}

uninstall() {
  load_settings || true
  step "Uninstalling Rip Stream"
  systemctl disable --now ripstream >/dev/null 2>&1 && ok "service stopped" || true
  rm -f /etc/systemd/system/ripstream.service; systemctl daemon-reload 2>/dev/null || true
  [ -f "$MUSIC_UNIT" ] && hint "Kept: the Google Drive mount (ripstream-music). Remove: systemctl disable --now ripstream-music; rm $MUSIC_UNIT"
  [ -f "$REPO/.env" ] && (cd "$REPO" && docker compose down >/dev/null 2>&1) && ok "containers removed" || true
  docker rm -f ripstream-cloudflared >/dev/null 2>&1 && ok "cloudflared removed" || true
  local n; n=$(cat "$ETC/cli-name" 2>/dev/null || true)
  [ -n "$n" ] && grep -qs RIPSTREAM_CLI_NAME "$S_CLI_DIR/$n" && rm -f "$S_CLI_DIR/$n" && ok "command '$n' removed"
  rm -f "$ETC/cli-name" /etc/nginx/conf.d/ripstream.conf
  rm -rf "$S_PREFIX" && ok "removed $S_PREFIX"
  echo
  hint "Kept: your music ($S_MUSIC_ROOT), settings ($ETC) and job history ($S_DATA_DIR)."
  [ "$S_ND_MODE" = install ] && hint "Kept: Navidrome (container 'navidrome', data in $S_ND_DATA). Remove: docker rm -f navidrome"
  hint "Delete them by hand if you don't need them any more."
  exit 0
}

# ------------------------------------------------------------------ main
ACTION=auto; YES=0; WITH_SERVICE=1
load_settings && HAVE_SAVED=1 || HAVE_SAVED=0

while [ $# -gt 0 ]; do
  case "$1" in
    --settings) ACTION=menu ;;
    --wizard) ACTION=wizard ;;
    --uninstall) ACTION=uninstall ;;
    --accounts) ACTION=accounts ;;
    -y|--yes) YES=1 ;;
    --no-service) WITH_SERVICE=0 ;;
    --docker) S_MODE=docker ;;
    --no-navidrome) S_ND_MODE=existing ;;
    --no-cli) S_CLI_NAME=none ;;
    --mode) S_MODE=$2; shift ;;
    --prefix) S_PREFIX=$2; shift ;;
    --data-dir) S_DATA_DIR=$2; shift ;;
    --host) S_HOST=$2; shift ;;
    --port) S_PORT=$2; shift ;;
    --music-root) S_MUSIC_ROOT=$2; shift ;;
    --navidrome) S_ND_MODE=$2; shift ;;
    --navidrome-port) S_ND_PORT=$2; S_ND_URL="http://127.0.0.1:$2"; shift ;;
    --navidrome-url) S_ND_URL=$2; shift ;;
    --navidrome-data) S_ND_DATA=$2; shift ;;
    --quality) S_QUALITY=$2; shift ;;
    --match-score) S_MATCH=$2; shift ;;
    --default-source) S_DEFAULT_SOURCE=$2; shift ;;
    --tidal-quality) S_TIDAL_QUALITY=$2; shift ;;
    --qobuz-quality) S_QOBUZ_QUALITY=$2; shift ;;
    --format) S_FORMAT=$2; shift ;;
    --fallback) S_FALLBACK=$2; shift ;;
    --cli-name) S_CLI_NAME=$2; shift ;;
    --cli-dir) S_CLI_DIR=$2; shift ;;
    --expose) S_EXPOSE=$2; shift ;;
    --domain) S_DOMAIN=$2; shift ;;
    --public-url) S_PUBLIC_URL=$2; shift ;;
    --build-apk) S_BUILD_APK=$2; shift ;;
    --storage) S_STORAGE=$2; shift ;;
    --drive-remote) S_DRIVE_REMOTE=$2; shift ;;
    --drive-cache) S_DRIVE_CACHE=$2; shift ;;
    --drive-cache-size) S_DRIVE_CACHE_SIZE=$2; shift ;;
    -h|--help) sed -n '2,31p' "$0"; exit 0 ;;
    *) die "unknown option $1 (see --help)" ;;
  esac
  shift
done

[ "$(id -u)" = 0 ] || die "run as root: sudo $0"
[ "$ACTION" = uninstall ] && uninstall
if [ "$ACTION" = accounts ]; then
  installed || die "install Rip Stream first: sudo $0"
  accounts_menu; exit 0
fi

# validate values that may come from flags / saved file
case "$S_MODE" in native|docker) ;; *) die "--mode must be native or docker" ;; esac
case "$S_ND_MODE" in install|existing|none) ;; *) die "--navidrome must be install, existing or none" ;; esac
case "$S_QUALITY" in flac|mp3-320|mp3-128) ;; *) die "--quality must be flac, mp3-320 or mp3-128" ;; esac
case "$S_DEFAULT_SOURCE" in deezer|qobuz|tidal|youtube|soundcloud) ;; *) die "--default-source must be deezer, qobuz, tidal, youtube or soundcloud" ;; esac
case "$S_TIDAL_QUALITY" in hires|flac|aac) ;; *) die "--tidal-quality must be hires, flac or aac" ;; esac
case "$S_QOBUZ_QUALITY" in hires|hires-96|flac|mp3-320) ;; *) die "--qobuz-quality must be hires, hires-96, flac or mp3-320" ;; esac
case "$S_FORMAT" in flac|mp3|flac+mp3) ;; *) die "--format must be flac, mp3 or flac+mp3" ;; esac
case "$S_FALLBACK" in yes|no) ;; *) die "--fallback must be yes or no" ;; esac
case "$S_EXPOSE" in none|tailscale|cloudflare|nginx) ;; *) die "--expose must be none, tailscale, cloudflare or nginx" ;; esac
case "$S_STORAGE" in local|drive) ;; *) die "--storage must be local or drive" ;; esac
if [ "$S_STORAGE" = drive ]; then
  for f in v_remote:S_DRIVE_REMOTE v_path:S_DRIVE_CACHE v_size:S_DRIVE_CACHE_SIZE; do
    var=${f#*:}; msg=$(${f%%:*} "${!var}" 2>&1) || die "${var#S_}: $msg"
  done
fi

if [ "$YES" = 1 ] || [ "$INTERACTIVE" = 0 ]; then
  [ "$S_MODE" = docker ] && [ "$S_DATA_DIR" = /var/lib/ripstream ] && S_DATA_DIR="$REPO/data/ripstream"
  [ "$S_MODE" = docker ] && [ "$S_ND_MODE" = install ] && S_ND_URL="http://navidrome:4533"
  [ -z "$S_PUBLIC_URL" ] && S_PUBLIC_URL=$(default_public_url)
  for f in v_path:S_PREFIX v_path:S_DATA_DIR v_host:S_HOST v_url:S_ND_URL v_score:S_MATCH v_cli:S_CLI_NAME; do
    var=${f#*:}
    msg=$(${f%%:*} "${!var}" 2>&1) || die "${var#S_}: $msg"
  done
else
  case "$ACTION" in
    wizard) wizard; menu ;;
    menu)   menu ;;
    auto)   if [ "$HAVE_SAVED" = 1 ]; then
              printf '\n%sRip Stream setup%s: settings from your last install.\n' "$B" "$N"; menu
            else wizard; menu; fi ;;
  esac
fi

save_settings
setup_storage
if [ "$S_MODE" = docker ]; then install_docker; else install_native; fi
install_cli
setup_expose
build_apk

if [ "$YES" = 0 ] && [ "$INTERACTIVE" = 1 ]; then
  step "Music service logins"
  hint "Log the server in once and every user can rip without their own account."
  hint "YouTube and SoundCloud need nothing. Skip with Enter; later: sudo $0 --accounts"
  accounts_menu
fi

LAN=$(hostname -I 2>/dev/null | awk '{print $1}')
printf '\n%s✓ Done.%s Settings saved in %s — change them any time: %ssudo %s --settings%s\n' "$G$B" "$N" "$CONF" "$B" "$0" "$N"
cat <<EOF

  Next steps:
EOF
n=1
[ "$S_ND_MODE" = install ] && { echo "  $n. Open Navidrome and create your admin user: http://${LAN:-<server>}:$S_ND_PORT"
  [ "$S_HOST" = 127.0.0.1 ] && echo "     (bound to 127.0.0.1: use  ssh -L $S_ND_PORT:127.0.0.1:$S_ND_PORT <server>  then http://localhost:$S_ND_PORT)"; n=$((n+1)); }
case "$S_DEFAULT_SOURCE" in youtube|soundcloud) ;; *)
  if ! run_accounts status-json 2>/dev/null | grep -q "\"$S_DEFAULT_SOURCE\""; then
    echo "  $n. Log the server in to ${S_DEFAULT_SOURCE^}: sudo $0 --accounts  (or each user in the app)"; n=$((n+1)); fi ;;
esac
[ "$S_EXPOSE" = none ] && { echo "  $n. Make the server reachable from your phone (docs/EXPOSE.md)."; n=$((n+1)); }
[ "$S_BUILD_APK" = yes ] || { echo "  $n. Build the app: ./scripts/build-apk.sh --server ${S_PUBLIC_URL:-<address>} --publish"; n=$((n+1)); }
echo "  $n. In the app: Server = ${S_PUBLIC_URL:-<address>}, your Navidrome login (ARL optional with a server account)."
echo
