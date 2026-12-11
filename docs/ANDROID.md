# Android app

Kotlin + Jetpack Compose, Android 8.0+ (minSdk 26, target 35). No Google Play
services, no tracking, about 1.5 MB.

| Home | Queue | Sources | Dark |
|---|---|---|---|
| ![Home](media/screenshots/02-home.png) | ![Queue](media/screenshots/03-queue.png) | ![Sources](media/screenshots/05-sources.png) | ![Dark](media/screenshots/08-home-dark.png) |
| **Share sheet** | **Job details** | **Ocean theme, dark** | **Paper theme** |
| ![Share](media/screenshots/14-share.png) | ![Details](media/screenshots/06-detail.png) | ![Ocean](media/screenshots/13-ocean-home.png) | ![Paper](media/screenshots/12-paper-home.png) |

## Build

```sh
./scripts/build-apk.sh --server https://rip.example.com --navidrome https://music.example.com --publish
```

| Option | Effect |
|---|---|
| `--server URL` | Pre-fills the **Server** field (users can change it) |
| `--navidrome URL` | Public Navidrome address opened by the "Open Navidrome" notification button |
| `--publish [PATH]` | Copies the APK where the server serves it (`APK_PATH`, default `/opt/ripstream/dist/rip-stream.apk`) |

The script:

1. Checks for **JDK 17** (on NixOS it re-runs itself in `nix-shell -p jdk17`).
   Install it with `apt install openjdk-17-jdk-headless`,
   `dnf install java-17-openjdk-devel` or `pacman -S jdk17-openjdk`.
2. Finds the Android SDK (`$ANDROID_HOME`, `/opt/android-sdk`, `~/Android/Sdk`)
   or downloads the command-line tools to `~/android-sdk` and installs
   `platforms;android-35` and `build-tools;35.0.0` (accepts the licenses).
3. Creates a signing key on first run:
   `~/.config/rip-stream/release.jks` + `keystore.properties` in the repo
   (git-ignored, random password).
4. Runs `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`.
5. With `--publish`, copies it for the server.

> **Back up `release.jks` and `keystore.properties`.** Android only installs an
> update signed with the same key. Lose it and everyone has to uninstall and
> reinstall (losing their settings).

Instead of passing `--server` every time, put defaults in
`~/.gradle/gradle.properties`:

```properties
ripstream.server=https://rip.example.com
ripstream.navidromeWeb=https://music.example.com
```

Manual build (same thing): `./gradlew assembleRelease -Pripstream.server=...`.
Debug build for development: `./gradlew installDebug` with a phone connected
over `adb`.

## Install on the phone

1. Download `rip-stream.apk` from the
   [Releases page](https://github.com/VikouOff/rip-stream/releases/latest), or
   open `https://<server>/download/rip-stream.apk`
   (`https://music.example.com/rip/download/rip-stream.apk` with the `/rip`
   layout, `http://100.x.y.z:5050/download/rip-stream.apk` over Tailscale).
   Or copy the APK any way you like (`adb install app-release.apk`, Drive, USB…).
2. Open the downloaded file. Android asks to allow installing apps from your
   browser: allow it, go back, **Install**.
3. Open Rip Stream and allow **notifications** when asked.

Updating: install the new APK over the old one (from the
[Releases page](https://github.com/VikouOff/rip-stream/releases/latest), or build
again and publish). Settings and login are kept. What changed:
[CHANGELOG.md](../CHANGELOG.md).

## Connect

The first screen has a switch: **Rip Stream server** (below) or **Lidarr**.
Lidarr mode needs no Rip Stream server, only your Lidarr address and API key:
see [LIDARR.md](LIDARR.md). To switch later: Settings → Disconnect.

| Field | Value |
|---|---|
| **Server** | how the phone reaches the server ([EXPOSE.md](EXPOSE.md)), e.g. `https://rip.example.com`, `https://music.example.com/rip`, `http://100.x.y.z:5050` |
| **Navidrome user / Password** | your Navidrome login |
| **Deezer ARL** (optional) | the `arl` cookie ([SETUP.md](SETUP.md#5-get-your-deezer-arl)). Leave empty if you don't use Deezer |
| Advanced → **Navidrome address** | leave empty: the server uses its own `NAVIDROME_URL`. Only set it if you want the server to check your password against another Navidrome. |

The password and ARL are encrypted on the phone with an Android Keystore key
(AES-GCM) and only sent to your server. If the server restarts and forgets the
session, the app logs in again by itself.

## Use

- **Share from any app**: Spotify, YouTube, YouTube Music, Apple Music, Deezer,
  Tidal, SoundCloud, Bandcamp, Shazam, Qobuz, Amazon Music, a browser… →
  **Share** → **Rip Stream**.
- **Share a video**: in TikTok, Instagram, YouTube (Shorts), Facebook, X,
  Snapchat or Reddit tap **Share** → **Rip Stream** (in TikTok and Instagram it
  may be under *More* / *Share to…*; *Copy link* + paste works too). The song
  the post uses is downloaded; the queue shows it with *From TikTok* (or
  Instagram…). A post with an original sound, or from a site that names no
  song, shows *No song* and the reason when you tap it
  ([LINKS.md](LINKS.md#videos-share-a-video-get-its-song)). With *Rip automatically* on, it's queued at once
  ("Added to Rip Stream"); otherwise the app opens with the link filled in.
- **Home**: the box at the bottom, above the tabs: paste a link (or tap the
  clipboard suggestion above it) or type `Artist - Title`, pick the **source**
  chip (Deezer, Qobuz, Tidal, YouTube, SoundCloud), then **Rip**. Above: the
  running job's progress, recent jobs and free space on the server.
- **Queue**: the running job with progress, **Pause / Resume** and **Cancel**,
  live log; then *Up next* and *Done*. Tap a finished job to see details and the list of
  **missing tracks** (found on no source; with *Try other sources* on, the log
  says which source each song came from, e.g. `From Deezer: 3 · YouTube: 2`).
- **Notifications**: progress with Pause/Cancel buttons while it runs; then
  "*Name* is ready" with **Open Navidrome** and **See N missing**.

Jobs run on the server: you can close the app, lock the phone or lose signal.
The app's background worker (WorkManager) keeps polling and posts the result,
and resumes after a reboot.

## Settings

| Setting | Effect |
|---|---|
| Appearance | System / Light / Dark |
| Theme | Mono, Signal, Paper, Ocean (each has light and dark), or **Custom**: pick a background and an accent colour |
| Rip automatically | On: shares go straight to the queue. Off: the app opens to confirm |
| Notify when done | Final notification (progress notification is always shown while running) |
| Wi‑Fi only | Shares wait until the phone is on an unmetered network |
| Public playlists | Make ripped playlists visible to every Navidrome user |
| Sources → Download from | Default source for shares and Home |
| Sources → Qobuz | Email + password → **Connect Qobuz** (needs Studio/Sublime) |
| Sources → Tidal | **Connect Tidal** opens tidal.com to log in (needs a subscription) |
| Sources → YouTube / SoundCloud | Always available, lossy (saved as MP3) |
| Sources → Format | **FLAC only**, **FLAC + MP3** (default: FLAC when the source has it, else MP3) or **MP3 only** |
| Sources → Try other sources | On: songs missing on your source are looked for on your other sources, then YouTube and SoundCloud ([SOURCES.md](SOURCES.md#missing-songs-other-sources-fallback)) |
| Server | Shows who's connected; **Sign out** forgets password, ARL and source logins |

In **Lidarr mode** the Sources sections are replaced by Lidarr's own
([LIDARR.md](LIDARR.md)):

| Setting | Effect |
|---|---|
| Adding to Lidarr | Root folder, quality profile and metadata profile used for what you share |
| When you share an artist | **All** albums, **Latest**, **New only** or **Just add** (nothing monitored) |
| Playlists | Your Navidrome (or any Subsonic server): shared playlists are rebuilt there in order as Lidarr brings the albums |
| Lidarr | Version and address; **Disconnect** to switch to a Rip Stream server or another Lidarr |

## Code map

```
app/src/main/
  AndroidManifest.xml      activities, share target (text/plain), permissions
  java/online/vikou/ripstream/
    App.kt                 notification channels
    MainActivity.kt        hosts the Compose UI, handles opened-from-share
    ShareActivity.kt       invisible share target: extracts the link, queues it
    RipWorker.kt           background job: create on server, poll, notifications
    ActionReceiver.kt      Pause / Resume / Cancel notification buttons
    Api.kt                 HTTP client for the server API (auto re-login)
    Prefs.kt               settings + Keystore-encrypted secrets
    lidarr/Net.kt          small HTTP helper (redirects, page meta tags)
    lidarr/LinkResolver.kt reads a shared link on the phone: artist/album/song/playlist
    lidarr/MediaSources.kt video links: the song TikTok / Instagram / Shorts / Facebook attach to a post
    lidarr/Lidarr.kt       Lidarr API v1 client: find, add + monitor + search, progress
    lidarr/LidarrJobs.kt   Lidarr-mode job list and the 15-minute "it's done" check
    lidarr/Subsonic.kt     Navidrome/Subsonic client: rebuilds shared playlists in Lidarr mode
    ui/AppState.kt         UI state, refresh loop
    ui/Screens.kt          Connect, Home, Queue, Settings screens
    ui/Components.kt       buttons, fields, toggles, dot-grid, icons
    ui/Theme.kt            palettes, themes, fonts (Inter, Doto)
  res/                     icon, fonts, strings, themes, network security config
app/build.gradle.kts       versions, signing, build-time defaults
```

To change the package name, edit `namespace`/`applicationId` in
`app/build.gradle.kts` (and move the Kotlin package if you want it tidy).
