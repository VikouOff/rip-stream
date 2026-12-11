# Server reference

The server is one Python file, [`server/app.py`](../server/app.py) (FastAPI +
uvicorn). It resolves links, matches them on Deezer, runs
[streamrip](https://github.com/nathom/streamrip) (`rip`) to download FLAC into
Navidrome's music folder, and keeps a job queue for the app and the CLI.

## Configuration

Set in `/etc/ripstream/ripstream.env` (native), `.env` (Docker compose: only
the Spotify keys; paths are fixed inside the container) or the unit's
environment. Restart after changes.

| Variable | Default | Meaning |
|---|---|---|
| `SPOTIFY_CLIENT_ID` / `SPOTIFY_CLIENT_SECRET` | empty | Spotify Web API keys ([SETUP.md](SETUP.md#4-optional-spotify-api-keys)). Optional. |
| `NAVIDROME_URL` | `http://localhost:4533` | How the server reaches Navidrome to check logins |
| `MUSIC_DIR` | `/var/lib/navidrome/music/FLAC` | Where FLAC files go (inside Navidrome's music folder) |
| `NAVIDROME_DB` | `/var/lib/navidrome/data/navidrome.db` | Used only to mark new playlists public. Missing file = skipped |
| `STREAMRIP_CONFIG` | `/root/.config/streamrip/config.toml` | streamrip base config, see below |
| `RIPSTREAM_VENV_BIN` | `/opt/streamrip-venv/bin` | Folder with the `rip` and `yt-dlp` executables |
| `RIP_BIN` / `YTDLP_BIN` | `$RIPSTREAM_VENV_BIN/rip`, `…/yt-dlp` | Override each executable |
| `JOBS_FILE` | `/var/lib/streamrip-web/jobs.json` | Job history (survives restarts) |
| `SESSION_CONFIG_DIR` | `/tmp/streamrip-sessions` | Per-login streamrip configs (contain the ARL, mode 600, deleted on expiry/restart) |
| `STATIC_DIR` | `server/static` next to `app.py` | Web UI files |
| `APK_PATH` | `/opt/streamrip-web/dist/rip-stream.apk` | APK served at `/download/rip-stream.apk` |
| `DEEZER_QUALITY` | `2` | Deezer quality: 0 = MP3 128, 1 = MP3 320, 2 = FLAC |
| `TIDAL_QUALITY` | from the streamrip config | Tidal: 1 = AAC 320, 2 = FLAC 16/44.1, 3 = FLAC up to 24-bit |
| `QOBUZ_QUALITY` | from the streamrip config | Qobuz: 1 = MP3 320, 2 = FLAC 16/44.1, 3 = 24/96, 4 = 24/192 |
| `DEFAULT_FORMAT` | `flac+mp3` | Format for jobs that don't name one: `flac` (FLAC only), `mp3` (MP3 320 only), `flac+mp3` (FLAC, else MP3). [SOURCES.md](SOURCES.md#format-flac-only-mp3-only-flac--mp3) |
| `FALLBACK` | `1` | `1`: songs missing on the job's source are looked for on the user's other sources, then YouTube, SoundCloud. `0`: never |
| `MIN_FREE_MB` | `300` | A job doesn't start with less free space (MB) in `MUSIC_DIR` (and, on Google Drive, on the cache disk). Files cut short by a full disk are deleted either way |
| `STORAGE` | `local` | `drive` when `MUSIC_DIR` is an rclone mount of Google Drive: free space is checked on Drive and the cache disk, and Navidrome is asked to scan after each job ([STORAGE.md](STORAGE.md)) |
| `DRIVE_CACHE_DIR` | | With `STORAGE=drive`: rclone's cache folder |
| `YTDLP_COOKIES` | empty | `cookies.txt` from a browser logged in to YouTube, used by yt-dlp when the file exists (gets past YouTube's "confirm you're not a bot" on servers). [TROUBLESHOOTING.md](TROUBLESHOOTING.md#sources) |
| `YTDLP_TIMEOUT` | `300` | Seconds one YouTube / SoundCloud song may take before it's given up (a stuck download no longer blocks the job) |
| `DEFAULT_SOURCE` | `deezer` | Source for jobs that don't name one (`deezer`, `qobuz`, `tidal`, `youtube`, `soundcloud`). If it isn't available for a user, their first available source is used |
| `ACCOUNTS_FILE` | `/etc/ripstream/accounts.json` | Server-wide logins written by `setup.sh --accounts` / `accounts.py` ([SOURCES.md](SOURCES.md#server-accounts)) |
| `MIN_MATCH_SCORE` | `0.55` | How close a search result must be (0–1) to be accepted when matching a track on the source |
| `RIPSTREAM_HOST` / `RIPSTREAM_PORT` | `127.0.0.1` / `5050` | Used by the systemd unit's `ExecStart` |

`setup.sh` writes all of them with the `/opt/ripstream`, `/etc/ripstream` and
`/var/lib/ripstream` layout; the defaults in the code are only fallbacks.

### streamrip config

[`server/config/streamrip.example.toml`](../server/config/streamrip.example.toml)
is copied to `STREAMRIP_CONFIG` with the folders filled in. It has **no ARL**:
at login, the server copies it to `SESSION_CONFIG_DIR/<token>.toml` and inserts
that user's ARL. Settings worth knowing:

| Key | Default | |
|---|---|---|
| `[deezer] quality` | `2` | 0 = MP3 128, 1 = MP3 320, 2 = FLAC |
| `[downloads] folder` | `MUSIC_DIR` | where files are written |
| `[filepaths] folder_format` | `"."` | all tracks flat in `MUSIC_DIR`; Navidrome groups them by tags |
| `[database] downloads_path` | `…/downloads.db` | streamrip skips anything already downloaded |

## How a link becomes FLAC

1. **Clean up**: extract the URL from shared text ("Listen to X on Spotify:
   https://…"), expand short links (`spotify.link`, `deezer.page.link`,
   `youtu.be`, `on.soundcloud.com`, `tidal.link`, `amzn.to`, `shz.am`, `lnk.to`,
   `vm.tiktok.com`, `instagram.com/share/`, `facebook.com/share/`, `t.co`, `redd.it`…), drop Spotify's
   `intl-xx/` prefix, turn `spotify:track:…` URIs into links.
2. **Read the source**:

   | Source | Method |
   |---|---|
   | Deezer | public API: the track list with Deezer ids (an artist: the whole discography straight to streamrip) |
   | Spotify | Web API (with keys) or the public embed pages; albums matched by **UPC** on Deezer |
   | Apple Music | iTunes lookup API |
   | Tidal | Tidal's public web API (tracks carry the ISRC) |
   | Qobuz | OpenGraph tags of `open.qobuz.com` (playlists need a login: not supported) |
   | YouTube, YouTube Music, SoundCloud, Bandcamp | `yt-dlp --flat-playlist` (metadata only, nothing downloaded from them) |
   | Last.fm | URL structure (`/music/Artist/Album/Track`) |
   | Shazam, Amazon Music, plain text | "Title by Artist" / "Artist - Title" from the page or shared text |
   | Videos: TikTok, Instagram, YouTube Shorts, Facebook, Snapchat, X, Reddit, Twitch | `media_sources.py`: yt-dlp's `track`/`artist` fields, then the platform's own post data (below) |
   | Anything else | schema.org `ld+json`, then `og:` tags of the page |

   **Videos** (`media_sources.py`): only the song the platform attaches to the
   post is used, never the video title or its audio, and there's no audio
   recognition. TikTok: the post page's `__UNIVERSAL_DATA_FOR_REHYDRATION__`
   (`music`: title, author, album, `original`); YouTube Shorts: the watch
   page's "Music" section (`videoAttributeViewModel`); Instagram: the public
   GraphQL post query (`music_asset_info` or `original_sound_info`); Facebook:
   the reel page's `soundtrack_info` / `track_title`. "Original sound" and its
   translations mean no song: the job ends with that message instead of an
   error. The song then goes through steps 3–7 like a shared track. The
   Android app's Lidarr mode does the same in `lidarr/MediaSources.kt`.

3. **Match on the job's source** (Deezer, Qobuz, Tidal, YouTube or
   SoundCloud): by ISRC/UPC when known, otherwise a fuzzy search on
   title + artist (score ≥ 0.55, accents and punctuation ignored). Albums are
   matched as albums, artists by exact name (then the whole discography).
4. **Download**: `rip` with a copy of the session config (files into
   `MUSIC_DIR`, quality set by the job's format), then the new files are
   checked one by one: a song with no file, or with a lossy file under
   *FLAC only*, counts as missing.
5. **Other sources**: the missing songs go through steps 3–4 again on the
   user's other sources, then YouTube and SoundCloud through `yt-dlp`
   (converted to MP3), unless the job has `fallback: false`
   ([SOURCES.md](SOURCES.md#missing-songs-other-sources-fallback)).
6. The `.m3u8` playlist is written in the original order for playlists and
   Navidrome picks everything up on its next scan. Playlists are made public
   in Navidrome's DB unless the job says otherwise.
7. Songs found nowhere are listed in the log under `No match tracks:`; the
   app shows them as "missing".

## HTTP API

All `/api/*` routes except `login`/`verify` need `Authorization: Bearer <token>`.
Sessions expire after 24 h without use and are lost on restart (the app logs in
again automatically).

| Method & path | Body | Returns |
|---|---|---|
| `POST /api/login` | `{"username","password","arl"?,"navidrome_url"?,"qobuz_email"?,"qobuz_password"?,"tidal"?}` | `{"token","user","sources","warnings"}`. 401 if Navidrome or the ARL is rejected; a bad Qobuz/Tidal login only adds a warning. Missing ARL/Qobuz/Tidal = the server accounts, if set |
| `POST /api/verify` | `{"token"}` | `{"user"}` or 401 |
| `POST /api/jobs` | `{"input": "<link or text>", "public": true, "source": "deezer", "format": "flac+mp3", "fallback": true}` | the job (queued). `source`, `format`, `fallback` optional (server defaults). 400 if the source isn't connected or the format is unknown |
| `GET /api/sources` | | `[{"id","name","quality","needs","available","default","shared"}]` for this login (`shared` = from a server account) |
| `POST /api/sources/qobuz` | `{"email","password"}` | `{"sources"}`; 400 with the reason if refused. Empty email disconnects |
| `POST /api/sources/tidal/start` | `{}` | `{"device_code","url","interval"}`: open `url` to log in |
| `POST /api/sources/tidal/poll` | `{"device_code"}` | `{"status":"pending"}`, `{"status":"ok","tokens"}` or `{"status":"error"}` |
| `POST /api/sources/tidal/disconnect` | `{}` | `{"sources"}` |
| `GET /api/jobs?limit=50` | | your jobs, newest first, last 3 log lines each |
| `GET /api/jobs/{id}` | | one job with its full log (last 150 lines) |
| `POST /api/jobs/{id}/pause` · `/resume` · `/cancel` | `{}` | the job |
| `GET /api/storage` | | `{"free","total"}` bytes of `MUSIC_DIR`'s disk |
| `GET /download/rip-stream.apk` | | the APK (no auth) |
| `GET /health` | | `{"status":"ok"}` (no auth) |
| `GET /` and `WS /ws?token=` | | the interactive web terminal UI (commands below) |

In the web terminal, besides links and searches:

| Command | Does |
|---|---|
| `format flac` · `format mp3` · `format flac+mp3` | which files to keep, for this login |
| `fallback on` · `fallback off` | look for missing songs on the other sources |
| `source deezer` (`qobuz`, `tidal`, `youtube`, `soundcloud`) | where to download from |
| `settings` | show the current choice |

They last until you log out; the defaults are `DEFAULT_FORMAT`, `FALLBACK` and
`DEFAULT_SOURCE`. Search picks (a song, an album, a whole artist) follow them too.

A job:

```json
{
  "id": "3f9a1c2b7d10", "input": "https://open.spotify.com/album/…",
  "status": "running",            // queued | running | done | failed | cancelled
  "paused": false,
  "kind": "Album", "title": "Discovery by Daft Punk",
  "total": 14, "done": 6, "current": "Digital Love",
  "errors": 0, "summary": "", "playlist": "", "error": "",
  "log": [{"t": "info", "m": "[6/14] Daft Punk - Digital Love"}],
  "created": 1765360000.1, "started": 1765360001.0, "finished": null,
  "public": true, "user": "alice"
}
```

Jobs run **one at a time** in order. Pause sends `SIGSTOP` to the running
`rip` process, resume `SIGCONT`, cancel `SIGTERM`.

Example with curl:

```sh
TOKEN=$(curl -s localhost:5050/api/login -H 'content-type: application/json' \
  -d '{"username":"alice","password":"…","arl":"…"}' | jq -r .token)
curl -s localhost:5050/api/jobs -H "authorization: Bearer $TOKEN" \
  -H 'content-type: application/json' -d '{"input":"Daft Punk - One More Time"}'
```

## Files

| File | Role |
|---|---|
| `server/app.py` | Everything: config, link resolvers, Deezer matching, `rip` runner, job queue, HTTP/WebSocket API |
| `server/media_sources.py` | Video links: reads the song TikTok, Instagram, YouTube Shorts and Facebook attach to a post (Snapchat, X, Reddit, Twitch: "no song data") |
| `server/accounts.py` | Server-wide logins ([SOURCES.md](SOURCES.md#server-accounts)) |
| `server/static/index.html`, `app.js`, `style.css` | Web terminal UI at `/` (interactive search, pick results) |
| `server/install` | CLI ([CLI.md](CLI.md)) |
| `server/requirements.txt` | Pinned Python dependencies |
| `server/.env.example` | Template for `/etc/ripstream/ripstream.env` |
| `server/config/streamrip.example.toml` | streamrip base config (no secrets) |
| `server/Dockerfile`, `server/docker-entrypoint.sh` | Container image; the entrypoint writes the streamrip config on first start |
| `docker-compose.yml`, `.env.example` | Navidrome + server stack |
| `deploy/systemd/ripstream.service` | Native service, reads `/etc/ripstream/ripstream.env` |
| `deploy/nginx/ripstream.conf` | Reverse proxy: own subdomain (A) or `/rip` under Navidrome (B), login rate limit |
| `deploy/nixos/ripstream.nix` | NixOS service |
| `deploy/nixos/navidrome.nix` | NixOS: Navidrome container + nginx router on `127.0.0.1:4534` |
| `scripts/setup.sh` | Installer ([SETUP.md](SETUP.md)) |
| `scripts/build-apk.sh` | APK build/sign/publish ([ANDROID.md](ANDROID.md)) |
| `scripts/update.sh` | Redeploy after `git pull`, upgrades yt-dlp |

### On the server after a native install

| Path | |
|---|---|
| `/opt/ripstream/server/` | `app.py`, `accounts.py`, `media_sources.py`, `static/`, `ripstream-cli` |
| `/opt/ripstream/venv/` | Python virtualenv (`rip`, `yt-dlp`, `uvicorn`) |
| `/opt/ripstream/dist/rip-stream.apk` | APK served to phones |
| `/etc/ripstream/ripstream.env` | settings and Spotify keys (600) |
| `/etc/ripstream/streamrip.toml` | streamrip base config |
| `/var/lib/ripstream/` | `jobs.json`, streamrip's `downloads.db` |
| `/run/ripstream/sessions/` | per-login configs with ARLs (tmpfs, wiped on reboot) |
| `/var/lib/navidrome/music/FLAC/` | your music |
| `/etc/systemd/system/ripstream.service` | the service |
| `/usr/local/bin/rip-stream` | CLI |

Logs: `journalctl -u ripstream -f`.
