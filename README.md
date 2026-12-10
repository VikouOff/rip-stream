<img src="assets/icon.svg" width="64" height="64" alt="">

# Rip Stream

Share a song, album, playlist or artist from **any music app** to Rip Stream.
Your server finds it on Deezer, downloads it in **FLAC** into **Navidrome**,
builds the playlist, and your phone tells you when it's ready.

```
Spotify / YouTube / Apple Music / …  ──share──▶  Rip Stream app
                                                    │ POST /api/jobs
                                                    ▼
                                    Rip Stream server (this repo, Python)
                                      resolves the link → matches on Deezer
                                                    │ streamrip
                                                    ▼
                                    FLAC files + playlist in Navidrome
                                                    │
                    any Subsonic app (Symfonium, Feishin, Amperfy…) plays it
```

The download runs **on the server**: the phone can sleep or lose signal. It
polls the job and posts a notification with the result.

## What you need

| | |
|---|---|
| A Linux server | Debian/Ubuntu, Fedora, Arch or NixOS. 1 GB RAM is enough. Disk for your music. |
| A Deezer account | **Paid** (Premium/HiFi) for FLAC. You give its `arl` cookie, see [docs/SETUP.md](docs/SETUP.md#5-get-your-deezer-arl). |
| An Android phone | Android 8+. |
| Optional | A Spotify developer app (free, better Spotify support), a domain + Cloudflare, or Tailscale. |

## Quick start

```sh
git clone https://github.com/VikouOff/rip-stream.git && cd rip-stream

# A) Native install (systemd + Navidrome in Docker)
sudo ./scripts/setup.sh                    # add --cli-name rip to choose the command name

# B) Or everything in Docker
sudo ./scripts/setup.sh --docker

# Build the Android app and let the server host it
./scripts/build-apk.sh --server https://rip.example.com --publish
```

Then follow **[docs/SETUP.md](docs/SETUP.md)**: it walks through every step,
from a blank server to the first download.

## Documentation

| Doc | What's in it |
|---|---|
| [docs/SETUP.md](docs/SETUP.md) | Step-by-step install (native, Docker, NixOS), Deezer ARL, Spotify keys, first rip |
| [docs/EXPOSE.md](docs/EXPOSE.md) | Reaching the server from your phone: Tailscale, Cloudflare Tunnel, nginx + HTTPS |
| [docs/ANDROID.md](docs/ANDROID.md) | Building, signing and installing the app; using it; settings and themes |
| [docs/CLI.md](docs/CLI.md) | `rip-stream <link>` from a terminal |
| [docs/SERVER.md](docs/SERVER.md) | Configuration variables, HTTP API, how link resolution works, every file explained |
| [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) | Common errors and fixes |

## Supported links

Tracks, albums, playlists and artists from:

| Service | Track | Album | Playlist | Artist |
|---|:-:|:-:|:-:|:-:|
| Spotify (links, `spotify:` URIs, `spotify.link`) | ✓ | ✓ | ✓ | ✓ |
| Deezer (incl. `deezer.page.link`) | ✓ | ✓ | ✓ | ✓ |
| Apple Music | ✓ | ✓ | ✓ | ✓ |
| Tidal (incl. mixes) | ✓ | ✓ | ✓ | ✓ |
| Qobuz | ✓ | ✓ | ✗ needs login | ✓ |
| YouTube / YouTube Music | ✓ | ✓ | ✓ | ✓ |
| SoundCloud | ✓ | ✓ (sets) | ✓ | ✓ |
| Bandcamp | ✓ | ✓ | – | ✓ (discography) |
| Last.fm | ✓ | ✓ | – | ✓ |
| Shazam | ✓ | – | – | – |
| Amazon Music | ✓ (from the shared text) | – | – | – |
| Plain text `Artist - Title` | ✓ | | | |

Everything is downloaded **from Deezer**: a song that isn't on Deezer is
reported as "missing" (the notification lists them).

## Repository layout

```
app/                     Android app (Kotlin, Jetpack Compose)        → docs/ANDROID.md
server/
  app.py                 the server (FastAPI): link resolution, job queue, API
  static/                small web UI served at /
  install                CLI; you pick its name at setup (rip-stream, rip, install…) → docs/CLI.md
  requirements.txt       Python dependencies (pinned)
  .env.example           server settings template                      → docs/SERVER.md
  config/streamrip.example.toml   streamrip base config (no secrets)
  Dockerfile, docker-entrypoint.sh
docker-compose.yml       Navidrome + server in Docker
.env.example             settings for docker compose
deploy/
  systemd/ripstream.service       unit installed by setup.sh
  nginx/ripstream.conf            reverse-proxy examples (own subdomain or /rip)
  nixos/ripstream.nix             NixOS service
  nixos/navidrome.nix             NixOS Navidrome + nginx router
scripts/
  setup.sh               installer
  build-apk.sh           builds and signs the APK
  update.sh              update after git pull
assets/icon.svg          app icon
```

## Legal

Rip Stream downloads from Deezer with **your own** account. Only download music
you have the right to keep, and respect Deezer's terms in your country. This
project is for personal, self-hosted use.
