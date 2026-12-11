<p align="center"><img src="assets/icon.svg" width="88" height="88" alt=""></p>

<h1 align="center">Rip Stream</h1>

<p align="center">
Share a song, an album, a playlist, an artist, or a TikTok, from any app.<br>
Your server downloads it in FLAC into <b>Navidrome</b>, and your phone tells you when it's ready.
</p>

<p align="center">
<a href="https://github.com/VikouOff/rip-stream/releases/latest"><b>Download the APK</b></a> ·
<a href="docs/SETUP.md">Set up the server</a> ·
<a href="docs/LIDARR.md">Use it with Lidarr</a> ·
<a href="CHANGELOG.md">What's new in 1.4.1</a>
</p>

<p align="center"><img src="docs/media/showcase.png" alt="Rip Stream app: a Deezer album ripping on Home, the queue with live progress, sources in Settings, dark mode"></p>

## What it does

**Share music from any app.** Spotify, Apple Music, YouTube Music, Deezer,
Tidal, Qobuz, SoundCloud, Shazam, Bandcamp, Amazon Music… tap **Share →
Rip Stream**. Your server finds it on the source you pick (**Deezer, Qobuz,
Tidal, YouTube or SoundCloud**), downloads it (FLAC when the source has it),
builds the playlist in Navidrome, and sends a notification when it's done. A
song your source doesn't have is looked for on your other sources, then
YouTube. You choose **FLAC only**, **MP3 only** or **FLAC + MP3**.

**Share a video, get its song.** A TikTok, an Instagram Reel, a YouTube Short or
a Facebook Reel names the song it uses: share the video and that song is
downloaded like any other. No audio recognition and no login: only what the
platform itself shows next to the video. A TikTok labelled *original sound* that
plays a released song works too: TikTok shows that song in a card under the
video, and Rip Stream uses it. A real original sound, or an X / Snapchat /
Reddit video that names no song, ends with a clear "no song" instead of an error ([docs/LINKS.md](docs/LINKS.md#videos-share-a-video-get-its-song)).

<p align="center"><img src="docs/media/share-video.gif" width="300" alt="A TikTok, an Instagram Reel, a YouTube Short and a Facebook Reel shared to Rip Stream: each song lands in the queue; a TikTok original sound and an X post end with No song"><br>
<sub>TikTok, Instagram, YouTube Shorts, Facebook, then an original sound and an X post (4× speed) · <a href="docs/media/share-video.mp4">MP4</a></sub></p>

**Already run Lidarr?** Install the APK, pick **Lidarr** on the first screen and
paste your Lidarr address and API key: no Rip Stream server needed. Shared
links (videos too) are added to Lidarr, and shared playlists are rebuilt on your
Navidrome ([docs/LIDARR.md](docs/LIDARR.md)).

**The downloads run on the server.** Close the app, lock the phone, lose
signal: the job keeps going, and the notification comes with **Open Navidrome**
and the list of songs that weren't found anywhere.

## The app

<p align="center"><img src="docs/media/flow.png" alt="Share sheet with Rip Stream, connect screen, a TikTok post with no song explained in the queue, format and share settings"></p>

- **Home**: the link box sits at the bottom, within thumb reach, with the source
  chips and a *Copied from…* suggestion above it. A running job shows big, with
  its progress in dots; below, your recent jobs, each described in a few words
  (*Track from TikTok*, *Playlist from Spotify, 3 not found*).
- **Queue**: the running job with **Pause** / **Cancel** and the live log, then
  *Up next* and *Done*. Tap a job to see what was missing, or why a video had
  no song.
- **Settings**: your sources first (connect Qobuz or Tidal from the phone),
  then what happens when a link is shared, the look, and your account.

**Themes**: Mono, Signal, Paper, Ocean or your own colours, each in light and dark.

<p align="center"><img src="docs/media/themes.png" alt="Ocean dark, Paper, Signal dark and Mono dark themes"></p>

More screenshots: [docs/media/screenshots](docs/media/screenshots) · how to
build, install and use it: [docs/ANDROID.md](docs/ANDROID.md).

## Speed

An album lands in your library in about **30 s in FLAC** (2 s per song), **18 s
in MP3**; a 100-song playlist in under 3 minutes; a single song in about 5 s. A
video share takes **6 to 7 s** from share to FLAC: reading the post costs about
3 s, then it's a normal song download (the video itself is never downloaded).

![Seconds per song for each kind of share](docs/media/benchmark.svg)

Measured with [`tests/bench.py`](tests/bench.py) on a small home server (2014
laptop CPU, Deezer Premium), median of 3 runs. Full table, what it shows, and
how to run it on your own server: [docs/BENCHMARK.md](docs/BENCHMARK.md).

## How it works

```
Spotify / YouTube / TikTok / Apple Music / …  ──share──▶  Rip Stream app
                                                    │ POST /api/jobs
                                                    ▼
                                    Rip Stream server (this repo, Python)
                                      reads the link (a video: the song the post names)
                                      → matches it on your source
                                      (missing songs: your other sources, then YouTube)
                                                    │ streamrip / yt-dlp
                                                    ▼
                                    FLAC / MP3 files + playlist in Navidrome
                                                    │
                    any Subsonic app (Symfonium, Feishin, Amperfy…) plays it
```

## What you need

| | |
|---|---|
| A Linux server | Debian/Ubuntu, Fedora, Arch or NixOS. 1 GB RAM is enough. Disk for your music, or keep it on [Google Drive](docs/STORAGE.md) with a small cache. *(Not needed in [Lidarr mode](docs/LIDARR.md): just the app and your Lidarr.)* |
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

# Update to a new version
git pull && sudo ./scripts/update.sh
```

Then follow **[docs/SETUP.md](docs/SETUP.md)**: it walks through every step,
from a blank server to the first download.

**Just the app?** Download `rip-stream.apk` from the
[Releases page](https://github.com/VikouOff/rip-stream/releases/latest): type
your server's address at first start, or pick **Lidarr** ([docs/LIDARR.md](docs/LIDARR.md)).
Install a new APK over the old one: settings are kept.

**The installer**: one command, asks a few questions, shows a settings menu
you can come back to (`setup.sh --settings`).

<p align="center"><img src="docs/media/installer.gif" width="720" alt="The interactive installer: questions, settings menu, install"><br>
<sub><a href="docs/media/installer.mp4">MP4 version</a></sub></p>

## Documentation

| Doc | What's in it |
|---|---|
| [docs/SETUP.md](docs/SETUP.md) | Step-by-step install (native, Docker, NixOS), installer questions and settings menu, Deezer ARL, Spotify keys, first rip |
| [docs/LIDARR.md](docs/LIDARR.md) | Use the app with your Lidarr instead of a Rip Stream server: API key, connect, what each link adds, playlists on Navidrome, with screenshots |
| [docs/LINKS.md](docs/LINKS.md) | Every app × link type (track/album/playlist/artist), video platforms, and the test results |
| [docs/SOURCES.md](docs/SOURCES.md) | Where music is downloaded from: Deezer, Qobuz, Tidal, YouTube, SoundCloud; fallback for missing songs; FLAC / MP3 format; what needs a subscription; what's impossible (DRM) |
| [docs/STORAGE.md](docs/STORAGE.md) | Keep the music on this server's disk or on Google Drive (rclone mount + cache, same quality) |
| [docs/EXPOSE.md](docs/EXPOSE.md) | Reaching the server from your phone: Tailscale, Cloudflare Tunnel, nginx + HTTPS |
| [docs/ANDROID.md](docs/ANDROID.md) | Building, signing and installing the app; using it; settings and themes |
| [docs/CLI.md](docs/CLI.md) | `rip-stream <link>` from a terminal |
| [docs/SERVER.md](docs/SERVER.md) | Configuration variables, HTTP API, how link resolution works, every file explained |
| [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) | Common errors and fixes |
| [docs/BENCHMARK.md](docs/BENCHMARK.md) | Speed: seconds per song for each kind of share (videos included), and how to measure your own server |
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
section, Reel audio). A TikTok *original sound* that TikTok itself matched to a
released song (the song card under the video) gives that song; a real original
sound has no song: the job ends with "This TikTok post uses an original sound,
no song to download". Snapchat,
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
  systemd/ripstream-music.service Google Drive mount, when the music is kept on Drive → docs/STORAGE.md
  nginx/ripstream.conf            reverse-proxy examples (own subdomain or /rip)
  nixos/ripstream.nix             NixOS service
  nixos/navidrome.nix             NixOS Navidrome + nginx router
  nixos/music-drive.nix           NixOS: music folder on Google Drive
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
assets/icon.svg          app icon (a dot-matrix level meter, red peak)
docs/media/              showcase images, screenshots, video-share and installer demos (GIF + MP4), benchmark chart
```

## Legal

Rip Stream downloads with **your own** accounts. Only download music you have
the right to keep, and respect each service's terms in your country. It does
not break DRM. This
project is for personal, self-hosted use.
