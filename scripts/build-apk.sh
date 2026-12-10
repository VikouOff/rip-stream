#!/usr/bin/env bash
# Build the signed Rip Stream APK.
#
#   ./scripts/build-apk.sh                                  # build only
#   ./scripts/build-apk.sh --server https://rip.example.com # default server shown in the app
#   ./scripts/build-apk.sh --publish                        # also copy it where the server serves it
#
# Options:
#   --server URL       default "Server" value in the app (users can still change it)
#   --navidrome URL    public Navidrome URL for the "Open Navidrome" button
#   --publish [PATH]   copy the APK to PATH (default: APK_PATH from
#                      /etc/ripstream/ripstream.env, or ./data/ripstream for docker)
#
# Needs JDK 17 and the Android SDK. Missing SDK parts are downloaded into
# ~/android-sdk. A signing key is created on first run (keep it! see docs/ANDROID.md).
set -euo pipefail
REPO="$(cd "$(dirname "$0")/.." && pwd)"
cd "$REPO"
ORIG_ARGS=("$@")

SERVER=""; NAVIDROME=""; PUBLISH=""; DO_PUBLISH=0
while [ $# -gt 0 ]; do
  case "$1" in
    --server) SERVER=$2; shift ;;
    --navidrome) NAVIDROME=$2; shift ;;
    --publish) DO_PUBLISH=1; if [ "${2:-}" ] && [ "${2#-}" = "$2" ]; then PUBLISH=$2; shift; fi ;;
    -h|--help) sed -n '2,17p' "$0"; exit 0 ;;
    *) echo "unknown option $1" >&2; exit 1 ;;
  esac
  shift
done

say() { printf '\033[1m==> %s\033[0m\n' "$*"; }

# ---- JDK 17 (on NixOS, re-run inside a nix-shell that provides it)
if ! command -v java >/dev/null || ! java -version 2>&1 | grep -q '"17'; then
  if command -v nix-shell >/dev/null && [ -z "${IN_NIX_SHELL:-}" ]; then
    exec nix-shell -p jdk17 --run "$(printf '%q ' "$0" ${ORIG_ARGS[@]+"${ORIG_ARGS[@]}"})"
  fi
  echo "JDK 17 is required: apt install openjdk-17-jdk-headless | dnf install java-17-openjdk-devel | pacman -S jdk17-openjdk" >&2
  exit 1
fi

# ---- Android SDK
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[ -z "$SDK" ] && [ -f local.properties ] && SDK=$(sed -n 's/^sdk.dir=//p' local.properties)
[ -z "$SDK" ] && for d in /opt/android-sdk "$HOME/Android/Sdk" "$HOME/android-sdk"; do [ -d "$d" ] && SDK=$d && break; done
SDK=${SDK:-$HOME/android-sdk}
if [ ! -d "$SDK/platforms/android-35" ] || [ ! -d "$SDK/build-tools/35.0.0" ]; then
  say "Installing Android SDK parts into $SDK"
  mkdir -p "$SDK/cmdline-tools"
  if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
    tmp=$(mktemp -d)
    curl -fsSL -o "$tmp/tools.zip" https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
    (cd "$tmp" && unzip -q tools.zip) && mv "$tmp/cmdline-tools" "$SDK/cmdline-tools/latest" && rm -rf "$tmp"
  fi
  yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$SDK" --licenses >/dev/null || true
  "$SDK/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$SDK" "platforms;android-35" "build-tools;35.0.0" "platform-tools" >/dev/null
fi
echo "sdk.dir=$SDK" > local.properties

# ---- Signing key (created once, reused for every update)
if [ ! -f keystore.properties ]; then
  say "Creating a release signing key"
  KS="$HOME/.config/rip-stream/release.jks"
  mkdir -p "$(dirname "$KS")"
  PASS=$(head -c 24 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 24)
  keytool -genkeypair -keystore "$KS" -alias ripstream -keyalg RSA -keysize 4096 -validity 10000 \
    -storepass "$PASS" -keypass "$PASS" -dname "CN=Rip Stream" >/dev/null 2>&1
  umask 077
  printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=ripstream\nkeyPassword=%s\n' "$KS" "$PASS" "$PASS" > keystore.properties
  echo "   key: $KS  (back it up together with keystore.properties: updates need the same key)"
fi

# ---- Build
say "Building release APK"
args=(assembleRelease -q)
[ -n "$SERVER" ] && args+=("-Pripstream.server=$SERVER")
[ -n "$NAVIDROME" ] && args+=("-Pripstream.navidromeWeb=$NAVIDROME")
./gradlew "${args[@]}" 2>&1 | grep -v '^w: ' || true
APK="$REPO/app/build/outputs/apk/release/app-release.apk"
[ -f "$APK" ] || { echo "build failed" >&2; exit 1; }
echo "   $APK ($(du -h "$APK" | cut -f1))"

# ---- Publish
if [ "$DO_PUBLISH" = 1 ]; then
  if [ -z "$PUBLISH" ]; then
    if [ -r /etc/ripstream/ripstream.env ]; then PUBLISH=$(sed -n 's/^APK_PATH=//p' /etc/ripstream/ripstream.env)
    elif [ -d "$REPO/data/ripstream" ]; then PUBLISH="$REPO/data/ripstream/rip-stream.apk"
    else PUBLISH=/opt/ripstream/dist/rip-stream.apk; fi
  fi
  mkdir -p "$(dirname "$PUBLISH")"
  cp "$APK" "$PUBLISH"
  say "Published to $PUBLISH -> download from <server>/download/rip-stream.apk"
fi
