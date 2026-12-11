# Troubleshooting

Start with the server log: `journalctl -u ripstream -e` (Docker:
`docker compose logs -f ripstream`). The app shows each job's log in **Queue**
→ tap the job.

## Connecting the app

| Message | Cause | Fix |
|---|---|---|
| `Can't reach <server>` | Wrong address, server down, or Tailscale off on the phone | Open `<server>/health` in the phone's browser: it must show `{"status":"ok"}`. With the `/rip` layout, open `<server>/api/storage` instead: `401` is good. |
| `HTTP 404` | The address points to something else (often Navidrome itself) | Use the Rip Stream address: `https://rip.example.com`, or `https://music.example.com/rip` **with** `/rip` |
| `HTTP 400` | A proxy sends duplicate `Host` headers | Don't set `proxy_set_header Host` twice (NixOS: not at all when `recommendedProxySettings` is on) |
| `HTTP 429` | Too many login attempts (10/min) | Wait a minute |
| `HTTP 502` | Proxy/tunnel is up but the server isn't | `systemctl status ripstream` |
| Navidrome error (wrong user/password) | Navidrome refused the login | Log in to Navidrome's web UI with the same user. If Navidrome isn't on `NAVIDROME_URL`, fix that variable |
| `ARL Deezer invalide ou expirée` | ARL wrong, truncated or expired | Copy it again ([SETUP.md](SETUP.md#5-get-your-deezer-arl)): 192 characters, no spaces |

## Jobs

| Symptom | Fix |
|---|---|
| Stays **queued** | Jobs run one at a time: another one is running (see Queue). If none is, restart the service |
| `no match` / tracks listed as **missing** | Not found on any source that was tried (the log says which: `not found on Deezer`, `not found on YouTube`…). Under a very different title? Try `Artist - Title` by hand. With **FLAC only**, YouTube/SoundCloud are skipped: switch to *FLAC + MP3*. With *Try other sources* off, only your source is used |
| `Deezer login expired (ARL no longer valid)` | The ARL cookie changed (logging out of deezer.com, or after a few months). Copy the new `arl` cookie (deezer.com → F12 → Application → Cookies) and log in again; server account: `sudo ./scripts/setup.sh --accounts`. Until then Deezer is skipped and the other sources are used |
| `FLAC only: this Deezer plan (…) has no FLAC` | Free Deezer accounts only stream MP3: with *FLAC only* Deezer is skipped. Use a Premium/HiFi ARL, connect Qobuz/Tidal, or pick *FLAC + MP3* |
| `Deezer only gave MP3 (FLAC only)` | The Deezer account isn't Premium/HiFi, so Deezer sends MP3 and FLAC only refuses it. Connect Qobuz/Tidal, use a HiFi account, or pick *FLAC + MP3* |
| Only MP3 / low quality | Format is *MP3 only* (Settings → Sources), the Deezer account isn't Premium/HiFi, or the song came from YouTube/SoundCloud (the log says `From YouTube: …`) |
| A song came from YouTube instead of Deezer | It wasn't found or available on your source, so another source was tried. Turn off *Try other sources* to only use your source |
| YouTube / SoundCloud / Bandcamp links fail | yt-dlp is out of date: `sudo ./scripts/update.sh` (or `/opt/ripstream/venv/bin/pip install -U yt-dlp`) |
| Spotify playlist incomplete or fails | Add Spotify API keys ([SETUP.md](SETUP.md#4-optional-spotify-api-keys)); private playlists can't be read, make it public |
| Qobuz playlist error | Not supported (Qobuz needs a login for playlists). Tracks, albums and artists work |
| Amazon Music link fails | Share from the Amazon app (the shared text contains title and artist), or paste `Artist - Title` |
| "already downloaded", nothing new | A file with the same `Artist - Title` is already in `MUSIC_DIR`: it's kept, never replaced. Delete it to download again (e.g. in another format) |
| Music doesn't appear in Navidrome | Wait for the scan (every 5 min) or Navidrome → Settings → **Scan library**. Check `MUSIC_DIR` is inside Navidrome's music folder |
| Playlist missing in Navidrome | Navidrome imports `.m3u8` files on scan; make sure **Auto-import playlists** isn't disabled (`ND_AUTOIMPORTPLAYLISTS`) |
| `Disk full: only N MB free` | A job doesn't start with less than `MIN_FREE_MB` (300 MB) free in the music folder. Free some space (`df -h` on the server; the app's Home shows free space) |
| `file cut short, deleted` + `Disk full` | The disk filled up during the download: the incomplete files are deleted (never left half-written in the library) and the job stops |

## Phone

| Symptom | Fix |
|---|---|
| Rip Stream not in the share menu | The app must be installed and opened once. Some apps put it under **More** |
| No notifications | Android settings → Apps → Rip Stream → Notifications → allow |
| Jobs wait forever | **Wi‑Fi only** is on and you're on mobile data, or battery saver blocks background work: Apps → Rip Stream → Battery → Unrestricted |
| "App not installed" when updating | The new APK is signed with another key (e.g. switching between the GitHub release and your own build). Use the same `release.jks` ([ANDROID.md](ANDROID.md#build)) or uninstall first |
| Lidarr mode problems | See [LIDARR.md](LIDARR.md) (API key, URL base, playlists on Navidrome) |

## Video links (TikTok, Instagram, Shorts…)

Rip Stream downloads the song **the platform names** for a video; it doesn't
listen to the video.

| Platform | Gives the song? |
|---|---|
| TikTok | ✓ (says when it's an *original sound*) |
| Instagram Reels / posts | ✓ library music; *Original audio* = no song |
| YouTube Shorts | ✓ when YouTube shows a *Music* section under the Short |
| Facebook Reels | ✓ library music; *Original audio* = no song |
| Snapchat, X / Twitter, Reddit, Twitch | ✗ they never name the song |

| Symptom | Fix |
|---|---|
| `This TikTok post uses an original sound, no song to download` | The creator used their own audio (or a sound they named themselves). There's no song to fetch: if you know it, type `Artist - Title` |
| `X doesn't say which song is in this video…` (Snapchat, Reddit, Twitch too) | Those sites don't attach a song to videos. Type `Artist - Title` |
| `This YouTube Short doesn't say which song it uses` | Only Shorts with a *Music* section under them name their song |
| `Couldn't read the song from this Instagram reel: it may be private or deleted…` | Private or deleted post, or the site refused the request for a while. Check the post opens in a private browser window; try again later |
| A TikTok gives a special version | TikTok names the exact sound the creator picked (e.g. *Espresso - Double Shot Version*), and that version is what's looked for |
| Lidarr mode: `Lidarr: Search for '…' failed. Invalid response received from LidarrAPI` | Lidarr's own metadata service failed for that album name; the song was read fine. Try again later |
| Rip Stream not in TikTok's / Instagram's share menu | Tap **More** (or *Share to…*) at the end of the row; or **Copy link** and paste it in the app |

## Sources

| Symptom | Fix |
|---|---|
| `Qobuz isn't connected` / `Tidal isn't connected` | Connect it in *Settings → Sources* (CLI: config keys or `--tidal-login`), or pick another source |
| `Qobuz: wrong email or password` | Check the login on play.qobuz.com. Accounts created with Google/Apple/Facebook need a Qobuz password set first |
| Qobuz refuses a free account | Downloads need **Studio or Sublime**; free/trial accounts only stream 30 s previews |
| Tidal login link expired | Tap **Connect Tidal** again (links last 5 minutes) |
| Many "no match" on YouTube | Raise the chance of a match by lowering `MIN_MATCH_SCORE` (e.g. `0.45`), or use another source |
| `YouTube is blocking this server ("confirm you're not a bot")` | YouTube asks servers in data centers to sign in. Export `cookies.txt` from a browser logged in to YouTube (an extension like *Get cookies.txt LOCALLY*, or `yt-dlp --cookies-from-browser firefox --cookies cookies.txt`) and save it as `/etc/ripstream/youtube-cookies.txt` (Docker: `data/ripstream/youtube-cookies.txt`), or set `YTDLP_COOKIES` to its path. Until then the job skips YouTube after the first refusal and tries SoundCloud. Use a throwaway Google account: the cookies are a login |
| SoundCloud track skipped | It's a DRM-protected label upload or a Go+ preview; try YouTube |
| YouTube/SoundCloud fail with an ffmpeg error in the log | Install `ffmpeg`: it converts their audio to MP3 (`setup.sh` does it; NixOS: add `pkgs.ffmpeg` to the service `path`) |
| *MP3 only* with Tidal fails | Tidal has no MP3: the FLAC is converted with `ffmpeg`, which must be installed |
| Spotify / Apple Music as a source? | Not possible (DRM): their links work as input, tracks are matched on your source. See [SOURCES.md](SOURCES.md) |

## Server install

| Symptom | Fix |
|---|---|
| `setup.sh`: python venv error on Debian/Ubuntu | `apt install python3-venv` |
| Service starts then stops | `journalctl -u ripstream -e`. Often a wrong path in `/etc/ripstream/ripstream.env` |
| `Permission denied` writing music | The service runs as root by default; if you changed `User=`, that user must own `MUSIC_DIR` |
| Port 5050 already in use | Change `RIPSTREAM_PORT` in the env file and restart |
| Docker: Navidrome can't read files | `PUID`/`PGID` in `.env` must own `./music` and `./data/navidrome` |

Still stuck? Run the job from the server with `rip-stream <link>` to see the full
log in your terminal.
