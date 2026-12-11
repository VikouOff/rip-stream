<img src="assets/icon.svg" width="64" height="64" alt="">

# Rip Stream

Share a song, album, playlist or artist from **any music app** to Rip Stream.
Your server finds it on the source you pick (**Deezer, Qobuz, Tidal, YouTube or
SoundCloud**), downloads it (FLAC when the source has it) into **Navidrome**,
builds the playlist, and your phone tells you when it's ready. A song your
source doesn't have is looked for on your other sources, then YouTube; you pick
**FLAC only**, **MP3 only** or **FLAC + MP3**.

**Share a video, get its song.** A TikTok, Instagram Reel, YouTube Short or
Facebook Reel names the song it uses: share the video to Rip Stream and that
song is downloaded like any other. No audio recognition: only what the platform
itself says, and an "original sound" is never downloaded as a song
([docs/LINKS.md](docs/LINKS.md#videos-share-a-video-get-its-song)).

<p align="center"><img src="docs/media/share-video.gif" width="300" alt="A TikTok, an Instagram Reel, a YouTube Short and a Facebook Reel shared to Rip Stream: each song lands in the queue; a TikTok original sound and an X post end with No song"><br>
<sub>TikTok, Instagram, YouTube Shorts, Facebook, then an original sound and an X post (4× speed). <a href="docs/media/share-video.mp4">MP4</a></sub></p>

**Already run Lidarr?** Install the APK, pick **Lidarr** on the first screen,
paste your Lidarr address and API key: no Rip Stream server needed. Shared
links are added to Lidarr, which downloads them, and shared playlists are rebuilt on
your Navidrome. Guide: [docs/LIDARR.md](docs/LIDARR.md).
APK: [Releases](https://github.com/VikouOff/rip-stream/releases/latest).

<p align="center"><img src="docs/media/showcase.png" alt="Rip Stream app: home, queue, sources, dark mode"><br><sub>Screens from 1.3; 1.4 has a new layout, see the video above.</sub></p>

## Showcase

**The app**: share from any music app, pick where to download from, follow the
job live; you get a notification when the playlist is in Navidrome.

<p align="center"><img src="docs/media/flow.png" alt="Share sheet, connect screen, job details with missing tracks, Qobuz and Tidal login"></p>

**Themes**: Mono, Signal, Paper, Ocean or your own colours, each in light and dark.

<p align="center"><img src="docs/media/themes.png" alt="Ocean, Paper, Signal dark and Mono dark themes"></p>

**The installer**: one command, asks a few questions, shows a settings menu
you can come back to (`setup.sh --settings`).

<p align="center"><img src="docs/media/installer.gif" width="720" alt="The interactive installer: questions, settings menu, install"></p>
<p align="center"><sub><a href="docs/media/installer.mp4">MP4 version</a> · more screenshots in <a href="docs/media/screenshots">docs/media/screenshots</a></sub></p>

## How it works

```
Spotify / YouTube / Apple Music / …  ──share──▶  Rip Stream app
                                                    │ POST /api/jobs
                                                    ▼
                                    Rip Stream server (this repo, Python)
                                      resolves the link → matches on your source
                                      (missing songs: your other sources, then YouTube)
                                                    │ streamrip / yt-dlp
                                                    ▼
                                    FLAC / MP3 files + playlist in Navidrome
                                                    │
                    any Subsonic app (Symfonium, Feishin, Amperfy…) plays it
```

The download runs **on the server**: the phone can sleep or lose signal. It
polls the job and posts a notification with the result.

## What you need

| | |
|---|---|
| A Linux server | Debian/Ubuntu, Fedora, Arch or NixOS. 1 GB RAM is enough. Disk for your music. *(Not needed in [Lidarr mode](docs/LIDARR.md): just the app and your Lidarr.)* |
| One download source | **Deezer Premium**, **Qobuz Studio/Sublime** or **Tidal** for FLAC; or nothing at all with YouTube / SoundCloud (lossy). See [docs/SOURCES.md](docs/SOURCES.md). |
| An Android phone | Android 8+. |
| Optional | A Spotify developer app (free, better Spotify support), a domain + Cloudflare, or Tailscale. |

## Quick start

```sh
git clone https://github.com/VikouOff/rip-stream.git && cd rip-stream

# Interactive installer: asks for folders, ports, command name, exposure…
sudo ./scripts/setup.sh

# Change any setting later (numbered menu), or remove everything
sudo ./scripts/setup.sh --settings
sudo ./scripts/setup.sh --uninstall

# No questions: defaults + flags (native or --docker)
sudo ./scripts/setup.sh -y --docker --cli-name rip --port 5050

# Build the Android app and let the server host it
./scripts/build-apk.sh --server https://rip.example.com --publish
```

Then follow **[docs/SETUP.md](docs/SETUP.md)**: it walks through every step,
from a blank server to the first download.

**Just the app?** Download `rip-stream.apk` from the
[Releases page](https://github.com/VikouOff/rip-stream/releases/latest): type
your server's address at first start, or pick **Lidarr** ([docs/LIDARR.md](docs/LIDARR.md)).
What changed in each version: [CHANGELOG.md](CHANGELOG.md).

## Speed

An album lands in your library in about **30 s in FLAC** (2 s per song) and
**18 s in MP3**; a 100-song playlist in under 3 minutes. Measured on a 2014
laptop CPU, details and how to run it on your server: [docs/BENCHMARK.md](docs/BENCHMARK.md).

![Seconds per song for each kind of share](docs/media/benchmark.svg)

## Documentation

| Doc | What's in it |
|---|---|
| [docs/SETUP.md](docs/SETUP.md) | Step-by-step install (native, Docker, NixOS), installer questions and settings menu, Deezer ARL, Spotify keys, first rip |
| [docs/LIDARR.md](docs/LIDARR.md) | Use the app with your Lidarr instead of a Rip Stream server: API key, connect, what each link adds, playlists on Navidrome, with screenshots |
| [docs/LINKS.md](docs/LINKS.md) | Every app × link type (track/album/playlist/artist) and the test results |
| [docs/SOURCES.md](docs/SOURCES.md) | Where music is downloaded from: Deezer, Qobuz, Tidal, YouTube, SoundCloud; fallback for missing songs; FLAC / MP3 format; what needs a subscription; what's impossible (DRM) |
| [docs/EXPOSE.md](docs/EXPOSE.md) | Reaching the server from your phone: Tailscale, Cloudflare Tunnel, nginx + HTTPS |
| [docs/ANDROID.md](docs/ANDROID.md) | Building, signing and installing the app; using it; settings and themes |
| [docs/CLI.md](docs/CLI.md) | `rip-stream <link>` from a terminal |
| [docs/SERVER.md](docs/SERVER.md) | Configuration variables, HTTP API, how link resolution works, every file explained |
| [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) | Common errors and fixes |
| [docs/BENCHMARK.md](docs/BENCHMARK.md) | Speed: seconds per song for each kind of share, and how to measure your own server |
| [CHANGELOG.md](CHANGELOG.md) | What changed in each version (APKs on the [Releases page](https://github.com/VikouOff/rip-stream/releases)) |

## Share anything: track, album, playlist, artist

Share a **song, an album, a playlist or an artist** from any of these apps (or
paste the link). Every cell below was tested with real links, see
[docs/LINKS.md](docs/LINKS.md).

| App you share from | Track | Album | Playlist | Artist |
|---|:-:|:-:|:-:|:-:|
| Spotify (`open.spotify.com`, `intl-xx` links, `spotify:` URIs) | ✓ | ✓ | ✓ incl. Spotify's own editorial playlists | ✓ |
| Deezer | ✓ | ✓ | ✓ | ✓ |
| Apple Music (incl. a song inside an album link) | ✓ | ✓ | ✓ | ✓ |
| Tidal (`tidal.com`, `listen.tidal.com`, videos) | ✓ | ✓ | ✓ + Tidal mixes | ✓ |
| Qobuz | ✓ | ✓ | ✓ needs Qobuz connected ¹ | ✓ |
| YouTube / YouTube Music (`youtu.be` too) | ✓ | ✓ | ✓ | ✓ (channel) |
| SoundCloud | ✓ ² | ✓ (sets) | ✓ (sets) | ✓ |
| Bandcamp | ✓ | ✓ | n/a ³ | ✓ |
| Last.fm | ✓ | ✓ | n/a ³ | ✓ |
| Shazam (song, old `/track/` links, share text) | ✓ | n/a ³ | n/a ³ | ✓ |
| Amazon Music (uses the shared text; bare album links via MusicBrainz) | ✓ | ✓ | ✗ ⁴ | ✓ |
| MusicBrainz, Genius, Audiomack | ✓ | ✓ | n/a ³ | ✓ |
| song.link / album.link (Odesli) | ✓ | ✓ | | ✓ |
| Music videos (Tidal, Apple Music, YouTube) | ✓ the song | | | |
| Typed text: `Artist - Title` or `Title by Artist` (any dash, quotes ok) | ✓ | | | |
| Videos: TikTok, Instagram, YouTube Shorts, Facebook Reels ⁵ | ✓ the song the post uses | | | |

What you get for each:

- **Track**: that song.
- **Album**: the whole album. When the album has a barcode (UPC), it's matched
  exactly; otherwise by title and artist.
- **Playlist**: every song, plus a **Navidrome playlist with the same name**.
  Songs that can't be found are listed at the end ("missing").
- **Artist**: the artist's **whole discography**. The name must match exactly,
  so a namesake is never downloaded by mistake.

¹ Qobuz only shows playlist contents to signed-in users: connect Qobuz in
*Settings → Sources*, the CLI config, or as a server account, and share it again.
² A SoundCloud track that's DRM-protected (label releases) is matched by its
title on your source instead.
³ That service has no such page.
⁴ Amazon only shows playlist contents to signed-in Amazon users, so they can't
be read. Share the songs or albums instead, or the same playlist from Spotify
or Deezer.
⁵ The song the platform attaches to the post (TikTok sound, Shorts "Music"
section, Reel audio). A post with an *original sound* has no song: the job ends
with "This TikTok post uses an original sound, no song to download". Snapchat,
X, Reddit and Twitch don't say which song is in a video, and Rip Stream tells
you so. Table: [docs/LINKS.md](docs/LINKS.md#videos-share-a-video-get-its-song).

Short links (`spotify.link`, `deezer.page.link`, `link.deezer.com`, `tidal.link`,
`on.soundcloud.com`, `shz.am`, `amzn.to`, `lnk.to`, `vm.tiktok.com`,
`instagram.com/share/…`, `facebook.com/share/r/…`, `t.co`, `redd.it`…) are followed
automatically, and the text apps add around a link ("Check out … on Amazon
Music") is fine.

These are the links you can **share**. The audio is downloaded from the
**source** you choose:

| Source | Quality | Needs |
|---|---|---|
| Deezer | FLAC 16/44.1 | Deezer **Premium** (free = MP3 128) + the ARL cookie |
| Qobuz | FLAC up to 24/192 | **Qobuz Studio/Sublime** subscription, email + password |
| Tidal | FLAC up to 24-bit | **Tidal** subscription, log in once with a link |
| YouTube | ~128–160 kbps, lossy, saved as MP3 | nothing |
| SoundCloud | 128 kbps, lossy, saved as MP3 | nothing (label tracks are often DRM/preview-only) |

**Log in once for everyone**: `sudo ./scripts/setup.sh --accounts` gives the
server a Deezer cookie, a Qobuz login, or a Tidal / Spotify login link (Spotify
adds private playlists). Users then rip without entering any account; anyone can
still connect their own in the app. The installer also sets the **default
source** and each service's quality. See [docs/SOURCES.md](docs/SOURCES.md#server-accounts).

**Not possible as a download source** (DRM): Spotify, Apple Music, Amazon
Music, YouTube Music Premium's 256 kbps stream. Their links still work: tracks
are matched on your source. Details in [docs/SOURCES.md](docs/SOURCES.md).
A song your source doesn't have is looked for on your **other sources**, then
YouTube and SoundCloud; only songs found nowhere are reported as "missing" (the
notification lists them). Pick **FLAC only**, **MP3 only** or **FLAC + MP3** in the
app. See [docs/SOURCES.md](docs/SOURCES.md#missing-songs-other-sources-fallback).

## Repository layout

```
app/                     Android app (Kotlin, Jetpack Compose)        → docs/ANDROID.md
  …/lidarr/              Lidarr mode: links read on the phone, Lidarr + Navidrome clients → docs/LIDARR.md
server/
  app.py                 the server (FastAPI): link resolution, sources + fallback, job queue, API
  accounts.py            server-wide logins (Deezer, Qobuz, Tidal, Spotify) → docs/SOURCES.md
  media_sources.py       video links: the song TikTok / Instagram / Shorts / Facebook attach to a post → docs/LINKS.md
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
  setup.sh               interactive installer + settings menu (--settings, --uninstall)
  build-apk.sh           builds and signs the APK
  update.sh              update after git pull
tests/
  links.tsv, links-extra.tsv      every app × link type used by the link tests → docs/LINKS.md
  links-media.tsv        video links (song / original sound / no data, short links per platform)
  media-fixtures/        saved platform data + expected results, read by both test suites below
  test_media_sources.py  offline test of the video readers (the app's MediaSourcesTest reads the same files)
  linktest.py            dry run of those links through the server (downloads nothing)
  bench.py               speed benchmark (end to end, or matching only) → docs/BENCHMARK.md
assets/icon.svg          app icon
docs/media/              showcase images, screenshots, installer demo (GIF + MP4)
```

## Legal

Rip Stream downloads with **your own** accounts. Only download music you have
the right to keep, and respect each service's terms in your country. It does
not break DRM. This
project is for personal, self-hosted use.
