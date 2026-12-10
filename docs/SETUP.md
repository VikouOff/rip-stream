# Setup, step by step

This guide goes from a blank Linux server to your first song downloaded from
your phone. Pick **one** install path in step 2: native (A), Docker (B) or
NixOS (C).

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

What it does, in order (you can read [`scripts/setup.sh`](../scripts/setup.sh)):

1. Installs `python3`, `python3-venv`, `ffmpeg`, `sqlite3`, `curl` with your
   package manager.
2. Copies the server to `/opt/ripstream/server`.
3. Creates a Python virtualenv in `/opt/ripstream/venv` and installs
   `server/requirements.txt` (streamrip, FastAPI, uvicorn, yt-dlp…).
4. Asks for your music folder (default `/var/lib/navidrome/music`) and
   Navidrome data folder (default `/var/lib/navidrome/data`).
5. Asks for Spotify keys (optional, step 4; press Enter to skip).
6. Writes `/etc/ripstream/ripstream.env` (settings, mode 600) and
   `/etc/ripstream/streamrip.toml` (streamrip config, no secrets).
7. If no Navidrome is running, installs Docker and starts Navidrome on
   `127.0.0.1:4533`.
8. Installs and starts the `ripstream` systemd service on `127.0.0.1:5050`.
9. Asks for the name of the terminal command (`rip-stream`, `rip`, `install`…)
   and installs it (see [CLI.md](CLI.md)).

Useful options:

| Option | Meaning |
|---|---|
| `-y` | No questions, take every default |
| `--no-navidrome` | You already run Navidrome: give its folders when asked |
| `--host 0.0.0.0` | Listen on every interface (e.g. to use the server's Tailscale IP directly). Firewall it! |
| `--port 5050` | Change the port |
| `--music-root DIR` | Navidrome music folder |
| `--navidrome-data DIR` | Folder containing `navidrome.db` |
| `--cli-name NAME` | Name of the terminal command: `rip-stream` (default), `rip`, `music`, `install`… |
| `--cli-dir DIR` / `--no-cli` | Where to put it (default `/usr/local/bin`) / don't install it |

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
sudo ./scripts/setup.sh --docker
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
it, so FLAC needs a **paid** Deezer plan.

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

Everything about building, signing and the app itself: **[ANDROID.md](ANDROID.md)**.

## 8. First rip

1. Open Rip Stream and fill in:
   - **Server**: the address from step 6
   - **Navidrome user / Password**: from step 3
   - **Deezer ARL**: from step 5

   Under **Advanced**, "Navidrome URL" is the address *the server* uses to check
   your password. Keep the default unless Navidrome isn't on the same machine.
2. Tap **Connect**.
3. Open Spotify (or YouTube, Apple Music…), pick a song → **Share** →
   **Rip Stream**. You'll see "Added to Rip Stream".
4. A notification shows the progress, then "*Song* is ready".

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

`update.sh` also upgrades **yt-dlp**, which needs frequent updates when
YouTube/SoundCloud change their sites.

Something wrong? See [TROUBLESHOOTING.md](TROUBLESHOOTING.md).
