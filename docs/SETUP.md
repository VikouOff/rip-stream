# Setup, step by step

This guide goes from a blank Linux server to your first song downloaded from
your phone. Pick **one** install path in step 2: native (A), Docker (B) or
NixOS (C).

> **Only have Lidarr?** You don't need any of this: install the APK from the
> [Releases page](https://github.com/VikouOff/rip-stream/releases/latest) and
> follow [LIDARR.md](LIDARR.md).

- [1. Get the code](#1-get-the-code)
- [2. Install the server](#2-install-the-server)
- [3. Create your Navidrome account](#3-create-your-navidrome-account)
- [4. (Optional) Spotify API keys](#4-optional-spotify-api-keys)
- [5. Get your Deezer ARL](#5-get-your-deezer-arl)
- [6. Make the server reachable from your phone](#6-make-the-server-reachable-from-your-phone)
- [7. Install the Android app](#7-install-the-android-app)
- [8. First rip](#8-first-rip)
- [9. Listen](#9-listen)
- [10. Keep it up to date](#10-keep-it-up-to-date)

---

## 1. Get the code

```sh
sudo apt install git        # or dnf / pacman
git clone https://github.com/VikouOff/rip-stream.git
cd rip-stream
```

## 2. Install the server

### A) Native install (recommended)

```sh
sudo ./scripts/setup.sh
```

![installer demo](media/installer.gif)

The installer is **interactive**. It asks, section by section (press Enter to
keep the value in `[brackets]`, type `-` to clear one):

| # | Section | Questions |
|---|---|---|
| 1 | Install type | `native` (systemd + venv) or `docker` |
| 2 | Folders & network | install folder (prefix, default `/opt/ripstream`), data folder, listen address (`127.0.0.1` or `0.0.0.0`), port (`5050`; it refuses a port already in use) |
| 3 | Navidrome | install it for you (Docker, port, data folder), use an existing one (its address), or skip; the music folder, and where it's kept: this disk or Google Drive ([STORAGE.md](STORAGE.md)) |
| 4 | Downloads | default source (Deezer, Qobuz, Tidal, YouTube, SoundCloud), Deezer / Tidal / Qobuz quality, **format** (FLAC + MP3, FLAC only, MP3 only), whether songs missing on the source are looked for on the **other sources**, match strictness (0–1). Users can change source, format and fallback in the app/CLI, see [SOURCES.md](SOURCES.md) |
| 5 | Spotify API keys | optional, see step 4 below |
| 6 | Terminal command | its name (`rip-stream`, `rip`, `music`, `install`…, or `none`) and folder |
| 7 | Reaching it from your phone | none, Tailscale Serve, Cloudflare Tunnel (asks for the tunnel token + hostname) or nginx + Let's Encrypt (asks for the domain); then the address the app will use |
| 8 | Android app | build the APK now and serve it at `/download/rip-stream.apk` |

Then it shows a **numbered summary**. Type a number to change that setting,
**Enter** to install, `w` to redo the questions, `a` for the server's music
service logins (once installed), `s` to save without installing, `q` to quit without changing anything. Answers are saved
in `/etc/ripstream/setup.conf` (mode 600), so the next run starts from them.

After installing, it offers the **server accounts** menu: paste a Deezer ARL,
type a Qobuz login, open a Tidal or Spotify login link. Every user of the
server then gets those sources without entering anything
([SOURCES.md](SOURCES.md#server-accounts)). Run it again any time with
`sudo ./scripts/setup.sh --accounts`.

What the install does (read [`scripts/setup.sh`](../scripts/setup.sh)):

1. Installs `python3`, `python3-venv`, `ffmpeg`, `sqlite3`, `curl` with your
   package manager (apt, dnf or pacman; nothing on NixOS).
2. Copies the server to `<prefix>/server` and creates a virtualenv in
   `<prefix>/venv` with `server/requirements.txt` (streamrip, FastAPI, yt-dlp…).
3. Writes `/etc/ripstream/ripstream.env` (settings, mode 600) and
   `/etc/ripstream/streamrip.toml` (streamrip config, no secrets).
4. Starts Navidrome in Docker if you asked for it.
5. Installs and starts the `ripstream` systemd service.
6. Installs the terminal command (see [CLI.md](CLI.md)).
7. Sets up Tailscale / Cloudflare / nginx if chosen, builds the APK if chosen.

**Change settings later**: `sudo ./scripts/setup.sh --settings` opens the
menu directly; apply and it reinstalls with the new values (files and music are
kept). `sudo ./scripts/setup.sh --wizard` asks every question again.
**Remove**: `sudo ./scripts/setup.sh --uninstall` (asks before deleting data;
your music is never deleted).

No questions (scripts, CI): `-y` takes the saved/default values, and every
setting has a flag:

| Option | Meaning |
|---|---|
| `-y` | No questions |
| `--docker` / `--mode native` | Install type |
| `--prefix DIR` / `--data-dir DIR` | Program and data folders |
| `--host 0.0.0.0` / `--port 5050` | Listen address and port. With `0.0.0.0`, firewall it! |
| `--music-root DIR` | Navidrome music folder |
| `--storage local\|drive` | Keep the music on this disk or on Google Drive ([STORAGE.md](STORAGE.md)) |
| `--drive-remote REMOTE:FOLDER` | rclone remote and Drive folder (default `gdrive:music`) |
| `--drive-cache DIR`, `--drive-cache-size 10G` | Cache on this disk for songs played and new downloads |
| `--navidrome install\|existing\|none` | Navidrome handling (`--no-navidrome` = existing) |
| `--navidrome-port P` / `--navidrome-url URL` / `--navidrome-data DIR` | Navidrome details |
| `--default-source deezer\|qobuz\|tidal\|youtube\|soundcloud` | Source used when the user doesn't pick one |
| `--quality flac\|mp3-320\|mp3-128` | Deezer quality |
| `--tidal-quality hires\|flac\|aac` / `--qobuz-quality hires\|hires-96\|flac\|mp3-320` | Tidal / Qobuz quality |
| `--format flac+mp3\|flac\|mp3` | Default format ([SOURCES.md](SOURCES.md#format-flac-only-mp3-only-flac--mp3)) |
| `--fallback yes\|no` | Look for missing songs on the other sources, then YouTube / SoundCloud |
| `--accounts` | Only open the server accounts menu (Deezer / Qobuz / Tidal / Spotify logins) |
| `--match-score 0.55` | Match strictness |
| `--cli-name NAME` / `--cli-dir DIR` / `--no-cli` | Terminal command |
| `--expose none\|tailscale\|cloudflare\|nginx` / `--domain D` / `--public-url URL` | Exposure |
| `--build-apk yes\|no` | Build the Android app |
| `--no-service` | Don't install the systemd unit (NixOS) |

Check it works:

```sh
systemctl status ripstream
curl -s localhost:5050/health
```

Settings live in `/etc/ripstream/ripstream.env`. After editing it:
`sudo systemctl restart ripstream`. Every variable is described in
[SERVER.md](SERVER.md#configuration).

### B) Docker

```sh
sudo ./scripts/setup.sh --docker      # same questions, answers "docker" in section 1
```

Or by hand:

```sh
cp .env.example .env          # edit: Spotify keys, PUID/PGID, bind addresses
mkdir -p music/FLAC data/navidrome data/ripstream
docker compose up -d --build
```

| Folder | Content |
|---|---|
| `./music` | your music; Rip Stream writes into `./music/FLAC` |
| `./data/navidrome` | Navidrome DB and cache |
| `./data/ripstream` | job history, streamrip config + download DB, the APK |

Navidrome is on port **4533**, Rip Stream on **5050**. To keep them off the
network and only reach them through a tunnel or proxy, set
`NAVIDROME_BIND=127.0.0.1` and `RIPSTREAM_BIND=127.0.0.1` in `.env`.

### C) NixOS

1. Prepare the venv and config (no packages are installed on NixOS):

   ```sh
   nix-shell -p python3 ffmpeg --run "sudo ./scripts/setup.sh --no-service --no-navidrome"
   ```

2. Copy the modules and import them in `/etc/nixos/configuration.nix`:

   ```sh
   sudo cp deploy/nixos/ripstream.nix deploy/nixos/navidrome.nix /etc/nixos/
   ```

   ```nix
   imports = [ ./ripstream.nix ./navidrome.nix ];
   virtualisation.docker.enable = true;
   ```

   Edit the `let … in` block at the top of `navidrome.nix` (folders, domain).

3. Apply: `sudo nixos-rebuild switch`.

`navidrome.nix` runs Navidrome on `127.0.0.1:4535` and an nginx router on
`127.0.0.1:4534` that serves Navidrome at `/` and the Rip Stream API at
`/rip/api/`. Point your Cloudflare tunnel at `http://localhost:4534`
([EXPOSE.md](EXPOSE.md#cloudflare-tunnel)).

## 3. Create your Navidrome account

Open Navidrome in a browser (`http://<server>:4533`, or through an SSH tunnel:
`ssh -L 4533:127.0.0.1:4533 you@server` then `http://localhost:4533`).

The **first** visit asks you to create the admin user. This username and
password are what you type in the Rip Stream app.

Navidrome scans the music folder every 5 minutes and also right after each rip.

## 4. (Optional) Spotify API keys

Without keys, Spotify links still work (through Spotify's public embed pages),
but very long playlists and artist pages work better with them. They're free:

1. Go to <https://developer.spotify.com/dashboard> and log in.
2. **Create app**: any name, any description, redirect URI `http://localhost`,
   tick **Web API**.
3. Open the app → **Settings**: copy **Client ID** and **Client secret**.
4. Put them in `/etc/ripstream/ripstream.env` (or `.env` for Docker):

   ```
   SPOTIFY_CLIENT_ID=...
   SPOTIFY_CLIENT_SECRET=...
   ```

5. `sudo systemctl restart ripstream` (Docker: `docker compose up -d`).

## 5. Get your Deezer ARL

The ARL is the login cookie of your Deezer account. Rip Stream downloads with
it, so FLAC needs a **paid** Deezer plan. Give it **once to the server**
(`sudo ./scripts/setup.sh --accounts` → 1, offered right after the install) and
nobody has to type it in the app; or each user enters their own when signing in.
Qobuz, Tidal and Spotify logins are in the same menu ([SOURCES.md](SOURCES.md#server-accounts)). Skip this step if you use another
source (Qobuz, Tidal, YouTube, SoundCloud): see [SOURCES.md](SOURCES.md).

1. On a computer, log in to <https://www.deezer.com>.
2. Press **F12** to open the developer tools.
3. Chrome/Edge: **Application** tab → **Cookies** → `https://www.deezer.com`.
   Firefox: **Storage** tab → **Cookies** → `https://www.deezer.com`.
4. Find the cookie named **`arl`** and copy its value (192 characters).

Treat it like a password. The app keeps it encrypted on the phone and only
sends it to your server, which keeps it in memory and in a per-session config
file (mode 600) that's deleted when the session expires.

It stays valid for months. If logging out of Deezer or changing your password,
get a new one.

## 6. Make the server reachable from your phone

The server listens on `127.0.0.1:5050` by default. Choose one way in
**[EXPOSE.md](EXPOSE.md)**:

| Way | Address in the app | Good for |
|---|---|---|
| Tailscale | `http://100.x.y.z:5050` | private, nothing exposed to the internet |
| Cloudflare Tunnel | `https://rip.example.com` | works everywhere, no open port, free HTTPS |
| nginx + Let's Encrypt | `https://rip.example.com` | you already have a public server |
| Same domain as Navidrome | `https://music.example.com/rip` | one domain for both |

## 7. Install the Android app

```sh
./scripts/build-apk.sh --server https://rip.example.com --publish
```

This builds a signed APK and copies it where the server serves it. On your
phone, open `https://<your server address>/download/rip-stream.apk` and install
it (allow "install unknown apps" for your browser when asked).

No Android build tools? Take `rip-stream.apk` from the
[Releases page](https://github.com/VikouOff/rip-stream/releases/latest)
instead: it has no server address built in, you type it at first start.

Everything about building, signing and the app itself: **[ANDROID.md](ANDROID.md)**.

## 8. First rip

1. Open Rip Stream, keep **Rip Stream server** selected at the top (the other
   choice, **Lidarr**, is for [Lidarr mode](LIDARR.md)) and fill in:
   - **Server**: the address from step 6
   - **Navidrome user / Password**: from step 3
   - **Deezer ARL**: from step 5 (leave empty if the server has a Deezer account)

   Under **Advanced**, "Navidrome URL" is the address *the server* uses to check
   your password. Keep the default unless Navidrome isn't on the same machine.
2. Tap **Connect**.
3. Open Spotify (or YouTube, Apple Music…), pick a song → **Share** →
   **Rip Stream**. You'll see "Added to Rip Stream".
4. A notification shows the progress, then "*Song* is ready".
5. Optional, in **Settings → Sources**: the source to download from, the
   **format** (FLAC + MP3, FLAC only, MP3 only) and **Try other sources** (songs
   your source doesn't have come from your other services, then YouTube).

You can also paste a link or type `Artist - Title` on the app's home screen, or
use [`rip-stream`](CLI.md) on the server.

## 9. Listen

Everything lands in Navidrome: use its web player or any Subsonic app with
your Navidrome address, username and password.

- Android: Symfonium, Tempo, Substreamer, Ultrasonic
- iOS: Amperfy, play:Sub, Substreamer
- Desktop: Feishin, Sonixd

Playlists you rip are created in Navidrome too (public by default, see the
"Public playlists" setting).

## 10. Keep it up to date

```sh
cd rip-stream && git pull
sudo ./scripts/update.sh            # native
sudo ./scripts/update.sh --docker   # Docker
./scripts/build-apk.sh --publish    # if the app changed
```

Or install the new `rip-stream.apk` from the
[Releases page](https://github.com/VikouOff/rip-stream/releases/latest) over the
old one: settings are kept. What changed in each version: [CHANGELOG.md](../CHANGELOG.md).

`update.sh` also upgrades **yt-dlp**, which needs frequent updates when
YouTube/SoundCloud change their sites.

Something wrong? See [TROUBLESHOOTING.md](TROUBLESHOOTING.md).
