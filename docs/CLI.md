# Command line: `rip-stream`

Rip from a terminal on the server, same engine and queue as the app.
The command's **name is yours to choose** at install (`rip-stream` by default):

```sh
sudo ./scripts/setup.sh --cli-name rip        # → rip <link>
sudo ./scripts/setup.sh --cli-name music      # → music <link>
sudo ./scripts/setup.sh --cli-name install    # → install <link>, see below
```

Without `--cli-name`, `setup.sh` asks (and remembers the last choice in
`/etc/ripstream/cli-name`). Re-running with another name renames it. It refuses
a name that's already a system command (`ls`, `cp`…), except `install`.
Other options: `--cli-dir DIR` (default `/usr/local/bin`), `--no-cli`.

```sh
rip-stream https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M
rip-stream https://music.apple.com/fr/album/discovery/697194953
rip-stream https://www.youtube.com/watch?v=FGBhQbmPwH8
rip-stream "Daft Punk - One More Time"
rip-stream https://vm.tiktok.com/…      # a video: the song it uses (TikTok, Reels, Shorts…)
rip-stream -s qobuz https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa
rip-stream --sources            # which sources your login can use
rip-stream --tidal-login        # link a Tidal account
```

It prints the job log live and exits with `0` when done, `1` if the job failed.
A video with no song (original sound, or a site that names none) prints why and
exits with `0`.
**Ctrl‑C** cancels the job on the server (tracks already downloaded stay).

## Setup

`scripts/setup.sh` writes a small wrapper `/usr/local/bin/<name>` that runs
`/opt/ripstream/server/ripstream-cli` (a copy of [`server/install`](../server/install))
with the right Python, music folder and server address. It only needs Python's
standard library, so it also works with the Docker install.

Create `~/.config/streamrip-cli.json` (mode 600) for the user that runs it:

```json
{
  "username": "your-navidrome-user",
  "password": "your-navidrome-password",
  "arl_file": "/root/.config/deezer-arl"
}
```

If the admin set up [server accounts](SOURCES.md#server-accounts), that's all:
leave out `arl_file`. Otherwise put your own ARL (just the 192 characters) in
the `arl_file`:

```sh
install -m 600 /dev/null ~/.config/streamrip-cli.json   # then edit it
printf '%s' 'PASTE_ARL_HERE' > /root/.config/deezer-arl && chmod 600 /root/.config/deezer-arl
```

Optional keys:

| Key | |
|---|---|
| `navidrome_url` | default: the server's `NAVIDROME_URL` |
| `arl_file` | can be left out if you don't use Deezer |
| `source` | default source: `deezer`, `qobuz`, `tidal`, `youtube`, `soundcloud` |
| `qobuz_email` + `qobuz_password_file` | Qobuz account (password in its own file, mode 600) |
| `tidal` | written by `--tidal-login`, don't edit |

## Sources

`-s` / `--source NAME` picks where the audio is downloaded from for this run;
`"source"` in the config sets your default (the server's `DEFAULT_SOURCE` otherwise). What each needs
(subscriptions, DRM limits) is in [SOURCES.md](SOURCES.md).

```sh
rip-stream --sources
✓ deezer      FLAC 16/44.1 (Premium) · MP3 128 (free) [default] [server account]
· qobuz       FLAC up to 24-bit/192 kHz  (Qobuz Studio/Sublime subscription …)
· tidal       FLAC 16/44.1, up to 24-bit (HiFi Plus)  (Tidal subscription …)
✓ youtube     lossy ~128-160 kbps, saved as MP3
✓ soundcloud  lossy 128 kbps, saved as MP3, Go+ tracks = 30 s preview
```

- **Qobuz**: add `"qobuz_email"` and `"qobuz_password_file"` to the config,
  then `rm ~/.cache/streamrip-cli-token` so the next run logs in with them.
- **Tidal**: `rip-stream --tidal-login` prints a tidal.com link; open it
  anywhere, log in, and the CLI saves the tokens in the config.
- **YouTube / SoundCloud**: nothing to set up.

Using a source that isn't connected fails with
`HTTP 400 Qobuz isn't connected`.

### Format and other sources

```sh
rip-stream --format flac "Daft Punk - Veridis Quo"     # FLAC only
rip-stream --format mp3 https://open.spotify.com/...  # MP3 320 only
rip-stream --no-fallback "Joji - Thom"                 # only the chosen source
```

`--format flac|mp3|flac+mp3` (default `flac+mp3`: FLAC when the source has it,
else MP3). Songs missing on the source are looked for on the other sources,
then YouTube and SoundCloud, unless `--no-fallback`. Defaults for every run:
`"format": "mp3"` and `"fallback": false` in the config. See
[SOURCES.md](SOURCES.md#missing-songs-other-sources-fallback).

The session token is cached in `~/.cache/streamrip-cli-token` so repeated calls
don't log in again.

## Environment variables

| Variable | Default | |
|---|---|---|
| `RIPSTREAM_CLI_NAME` | set by the wrapper | `install` turns on the coreutils pass-through |
| `RIPSTREAM_URL` | `http://127.0.0.1:5050` | server address (can be remote, e.g. `https://rip.example.com`) |
| `RIPSTREAM_CLI_CONFIG` | `~/.config/streamrip-cli.json` | config file |
| `RIPSTREAM_TOKEN_CACHE` | `~/.cache/streamrip-cli-token` | token cache |
| `MUSIC_DIR` | `/var/lib/navidrome/music/FLAC` | used to fix `.m3u8` playlist entries after a rip |

## Naming it `install`

With `--cli-name install`, everything a music app shares works, and **anything
else is passed to the real coreutils `install`**, so `install -m 755 file /dest`
and package scripts keep working.

| You type | Goes to |
|---|---|
| `install https://open.spotify.com/track/…` (any app's link, short links too) | Rip Stream |
| `install "Check out … on Amazon Music https://music.amazon.com/…"` (share text) | Rip Stream |
| `install "Daft Punk - One More Time"` or `install One More Time by Daft Punk` | Rip Stream |
| `install -m 755 a /usr/local/bin/a`, `install -d dir`, `install --help` | coreutils |
| `install a b` where `a` is an existing file | coreutils |

The rule: a music link anywhere in the arguments → rip. Otherwise, no options
and no argument that is an existing file → rip (coreutils would only fail on
that). Anything else → coreutils. `/usr/local/bin` must come before `/usr/bin` in `PATH`
(the default on Debian, Ubuntu, Fedora and Arch).
