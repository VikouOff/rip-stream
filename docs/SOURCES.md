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

## Sources you can download from

| Source | Quality | What you need | Cost |
|---|---|---|---|
| **Deezer** (default) | FLAC 16-bit/44.1 kHz | Your account's `arl` cookie ([SETUP.md](SETUP.md#5-get-your-deezer-arl)) | **Deezer Premium** for FLAC. A free account only gives MP3 128 kbps |
| **Qobuz** | FLAC up to 24-bit/192 kHz | Qobuz email + password | **Qobuz Studio or Sublime** subscription. Free/trial accounts only get 30 s previews and are refused |
| **Tidal** | FLAC 16-bit/44.1 kHz (24-bit with HiFi Plus where available) | Log in once on tidal.com (device login: the app/CLI shows a link) | **Tidal HiFi / HiFi Plus** (now "Tidal Individual") subscription |
| **YouTube** / YouTube Music | Opus or AAC, about 128–160 kbps (**lossy**) | Nothing | Free |
| **SoundCloud** | MP3/Opus 128 kbps (**lossy**) | Nothing | Free. Works well for independent uploads; tracks from labels are often DRM-protected or 30 s "Go+" previews, those are skipped |

Qobuz and Tidal give the best quality. YouTube and SoundCloud are a fallback
when you have no subscription, or for things only they have (remixes, live
sets, uploads that aren't on streaming services).

### Connecting a source

**App**: *Settings → Sources*.

- Deezer: enter the ARL on the sign-in screen (optional: without it, Deezer is
  simply unavailable).
- Qobuz: email + password → **Connect Qobuz**. The server checks the account and
  refuses free ones with a clear message.
- Tidal: **Connect Tidal** opens tidal.com in the browser; log in, come back.
  Tokens are refreshed automatically.

Credentials are encrypted on the phone (Android Keystore) and sent only to your
server, which keeps them in the per-session streamrip config (mode 600).

**CLI**: see [CLI.md](CLI.md#sources). `rip-stream --sources` shows what your
login can use.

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
| **Bandcamp** | Not a source. Buying gives you real FLAC downloads: drop them in the music folder. Bandcamp links are matched on your source. |

Breaking DRM is illegal in most countries and isn't something this project does.

## Picking a source

- You have Qobuz or Tidal → use it as the default: best quality, hi-res.
- You have Deezer Premium → keep Deezer, it has the biggest catalogue match rate.
- No subscription → YouTube (better catalogue) or SoundCloud. You get lossy files
  (`.opus`, `.m4a`, `.mp3`) with tags, they play fine in Navidrome.

## Server side

`GET /api/sources` lists each source with `available` for the current login.
`POST /api/jobs` takes `"source"`. Details in [SERVER.md](SERVER.md#http-api).
Qobuz and Tidal use streamrip; YouTube and SoundCloud use yt-dlp (needs
`ffmpeg`).
