# Download sources

Two different things to keep apart:

- **Where the link comes from**: any app you can share from (Spotify, Apple
  Music, YouTube, Shazam…). Rip Stream reads the title and artist from it.
- **Where the audio is downloaded from**: the **source**. You choose it in the
  app (chips under the input on Home, default in *Settings → Sources*) or with
  `rip-stream -s <source>` in the terminal.

So a Spotify playlist can be downloaded from Deezer, Qobuz, Tidal, YouTube or
SoundCloud: each track is matched by title and artist on the chosen
source. Tracks that can't be found are listed as **missing** at the end.

**Videos are link sources too, never audio sources.** A shared TikTok,
Instagram Reel, YouTube Short or Facebook Reel only gives the *name* of the
song the platform attaches to it; that song is then downloaded from your
source like any other track (same format, same fallback). The video's own
audio is never saved as the song, and nothing is identified by listening: a
post with an *original sound*, or from a site that names no song (Snapchat, X,
Reddit, Twitch), ends with a message saying so. Details:
[LINKS.md](LINKS.md#videos-share-a-video-get-its-song).

## Sources you can download from

| Source | Quality | What you need | Cost |
|---|---|---|---|
| **Deezer** | FLAC 16-bit/44.1 kHz | Your account's `arl` cookie ([SETUP.md](SETUP.md#5-get-your-deezer-arl)) | **Deezer Premium** for FLAC. A free account only gives MP3 128 kbps |
| **Qobuz** | FLAC up to 24-bit/192 kHz | Qobuz email + password | **Qobuz Studio or Sublime** subscription. Free/trial accounts only get 30 s previews and are refused |
| **Tidal** | FLAC 16-bit/44.1 kHz (24-bit with HiFi Plus where available) | Log in once on tidal.com (device login: the app/CLI shows a link) | **Tidal HiFi / HiFi Plus** (now "Tidal Individual") subscription |
| **YouTube** / YouTube Music | About 128–160 kbps (**lossy**), saved as MP3 | Nothing | Free |
| **SoundCloud** | 128 kbps (**lossy**), saved as MP3 | Nothing | Free. Works well for independent uploads; tracks from labels are often DRM-protected or 30 s "Go+" previews, those are skipped |

Qobuz and Tidal give the best quality. YouTube and SoundCloud are for when you
have no subscription, or for things only they have (remixes, live sets, uploads
that aren't on streaming services): songs missing on your source are looked
for there automatically, see [below](#missing-songs-other-sources-fallback).

### Connecting a source

Two ways, and they combine:

- **Server accounts**: the admin logs the server in once with
  `sudo ./scripts/setup.sh --accounts` (see [Server accounts](#server-accounts)).
  Every user then has that source without doing anything.
- **Personal accounts**: each user connects their own in the app or the CLI.
  A personal account always wins over the server's for that user.

**App**: *Settings → Sources*. Sources the server provides show
"Server account (set up by the admin)".

- Deezer: enter the ARL on the sign-in screen (optional: without it, Deezer is
  simply unavailable).
- Qobuz: email + password → **Connect Qobuz**. The server checks the account and
  refuses free ones with a clear message.
- Tidal: **Connect Tidal** opens tidal.com in the browser; log in, come back.
  Tokens are refreshed automatically.

Credentials are encrypted on the phone (Android Keystore) and sent only to your
server, which keeps them in the per-session streamrip config (mode 600).

**CLI**: see [CLI.md](CLI.md#sources). `rip-stream --sources` shows what your
login can use, with `[server account]` and `[default]` tags.

### Server accounts

```sh
sudo ./scripts/setup.sh --accounts
```

```
Server accounts (used by every user who has not connected their own)
deezer      deezer1, FLAC
qobuz       -
tidal       -
spotify     -

  1 Deezer   paste the "arl" cookie from deezer.com (docs/SETUP.md, step 5)
  2 Qobuz    email + password (Studio/Sublime plan to download)
  3 Tidal    open a login link, approve, done
  4 Spotify  login link for private playlists (needs the Spotify API keys)
  r remove one   d default source (deezer)   [Enter] done
```

The installer also offers this menu right after installing. Only services
that need a login are here; YouTube and SoundCloud work without one.

| Service | How you log in | What it gives |
|---|---|---|
| **Deezer** | Paste the `arl` cookie ([how to get it](SETUP.md#5-get-your-deezer-arl)). It's checked and the plan shown (`FLAC` or `no FLAC (free plan?)`) | Deezer source for everyone; users no longer need to enter an ARL |
| **Qobuz** | Email + password (typed hidden, stored as an MD5 like the Qobuz apps do). Free accounts are refused | Qobuz source + **Qobuz playlists**, which need a logged-in account |
| **Tidal** | A `link.tidal.com/XXXXX` link is printed: open it on any device, log in, approve. Tokens are refreshed automatically | Tidal source (FLAC, hi-res with a current plan) |
| **Spotify** | A Spotify login link is printed; after approving, copy the address the browser lands on (`http://127.0.0.1:8888/callback?code=…`, the page itself won't load) and paste it back | **Private and collaborative playlists** and Spotify-made mixes the public API hides. Needs the API keys ([SETUP.md](SETUP.md#4-optional-spotify-api-keys)) **and** `http://127.0.0.1:8888/callback` added under *Redirect URIs* in your Spotify app's settings |

Stored in `/etc/ripstream/accounts.json` (Docker: `data/ripstream/accounts.json`),
mode 600. Without the installer: `python server/accounts.py status|deezer|qobuz|tidal|spotify|remove SERVICE`
with the server's environment.

> Everyone who can log in to your Navidrome downloads with these accounts.
> That's the point on a family server; on a shared one, prefer personal accounts.
> Streaming services' terms usually limit an account to one household.

Not possible: **Amazon Music** and **Apple Music** logins. Their playlists
(Amazon especially) need a browser login with captcha and device checks that
can't be automated; share single tracks/albums from them instead, they work
without a login.

### Default source and quality

Chosen in the installer (*4. Downloads*, or `--default-source`,
`--tidal-quality hires|flac|aac`, `--qobuz-quality hires|hires-96|flac|mp3-320`,
`--quality` for Deezer). The app and CLI use the server default until a user
picks their own (*Settings → Sources*, "Use the server default" goes back).

## Missing songs: other sources (fallback)

A song that isn't on the chosen source, isn't available there (region,
licence) or fails to download is looked for on the **next source**, and so on:

1. the chosen source,
2. your other connected services: **Qobuz**, **Tidal**, **Deezer**,
3. **YouTube**, then **SoundCloud** (not with *FLAC only*).

Only the missing songs move on; the rest stays from the chosen source. A
playlist keeps its order whatever source each song came from. The job log
says where each song was found:

```text
[3/5] Joji - Thom
    not found on Deezer
Trying YouTube for 2 song(s) missing on Deezer...
YouTube: Joji - Thom
    match: joji - thom (1.00)
From Deezer: 3 · YouTube: 2
DONE. 5 downloaded, 0 unavailable, 0 no match.
```

Turn it off in the app (*Settings → Sources → Try other sources*), per run with
`rip-stream --no-fallback`, or for everyone with `FALLBACK=0` (installer:
*Other sources*).

## Format: FLAC only, MP3 only, FLAC + MP3

What ends up in the library, whatever the source:

<p align="center"><img src="media/screenshots/09-format.png" width="420" alt="App settings: Format (FLAC only, FLAC + MP3, MP3 only) and Try other sources"></p>

| Format | Deezer | Qobuz | Tidal | YouTube / SoundCloud |
|---|---|---|---|---|
| **FLAC + MP3** (default) | FLAC (Premium), MP3 (free) | your quality setting | your quality setting | converted to **MP3** |
| **FLAC only** | FLAC | FLAC (at least 16/44.1) | FLAC (at least 16/44.1) | never used |
| **MP3 only** | MP3 320 | MP3 320 | FLAC converted to MP3 320 | converted to **MP3** |

- *FLAC only*: a song that only comes back as MP3 (a free Deezer account,
  for example) is thrown away and the next source is tried. Songs that only
  exist on YouTube are listed as missing, with a hint to switch to FLAC + MP3.
- Files already in the library are never deleted or replaced.
- Pick it in the app (*Settings → Sources → Format*), per run with
  `rip-stream --format flac|mp3|flac+mp3`, or for everyone with
  `DEFAULT_FORMAT` (installer: *Format*).

## Services you can't download from (DRM)

These apps work as **link sources** (share them, Rip Stream matches every track
on your chosen source), but their audio itself can't be downloaded:

| Service | Why |
|---|---|
| **Spotify** | Audio is encrypted with Widevine DRM; there is no lossless anyway. Share links work, tracks are fetched from your source. |
| **Apple Music** | FairPlay DRM. Share links work the same way. |
| **Amazon Music** | Widevine DRM. Share links work (the shared text is parsed). |
| **YouTube Music Premium 256 kbps** | The higher-bitrate stream is DRM-protected; the free stream (above) is used. |
| **Shazam, Last.fm** | Not streaming services: used only to identify the track. |
| **TikTok, Instagram, Facebook, Snapchat, X, Reddit, Twitch** | Video audio isn't the song (and often an original sound): only the song *name* the platform gives is used, matched on your source. |
| **Bandcamp** | Not a source. Buying gives you real FLAC downloads: drop them in the music folder. Bandcamp links are matched on your source. |

Breaking DRM is illegal in most countries and isn't something this project does.

## Picking a source

- You have Qobuz or Tidal → use it as the default: best quality, hi-res.
- You have Deezer Premium → keep Deezer, it has the biggest catalogue match rate.
- No subscription → YouTube (better catalogue) or SoundCloud. You get lossy
  files, saved as MP3 with tags.

## Server side

`GET /api/sources` lists each source with `available` for the current login,
`default` (the server's `DEFAULT_SOURCE`) and `shared` (provided by a server
account). A job without `"source"` uses the default.
`POST /api/jobs` takes `"source"`. Details in [SERVER.md](SERVER.md#http-api).
Qobuz and Tidal use streamrip; YouTube and SoundCloud use yt-dlp (needs
`ffmpeg`).
