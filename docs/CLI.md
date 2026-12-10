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
```

It prints the job log live and exits with `0` when done, `1` if the job failed.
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

and put the ARL (just the 192 characters) in the `arl_file`:

```sh
install -m 600 /dev/null ~/.config/streamrip-cli.json   # then edit it
printf '%s' 'PASTE_ARL_HERE' > /root/.config/deezer-arl && chmod 600 /root/.config/deezer-arl
```

Optional key: `"navidrome_url"` (default: the server's `NAVIDROME_URL`).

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

With `--cli-name install`, `install <music link>` rips, and **anything else is
passed to the real coreutils `install`**, so `install -m 755 file /dest` and
package scripts keep working. In this mode only links are accepted, not plain
`Artist - Title` text. `/usr/local/bin` must come before `/usr/bin` in `PATH`
(the default on Debian, Ubuntu, Fedora and Arch).
