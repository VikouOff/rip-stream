# Command line: `rip-stream`

Rip from a terminal on the server, same engine and queue as the app.

```sh
rip-stream https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M
rip-stream https://music.apple.com/fr/album/discovery/697194953
rip-stream https://www.youtube.com/watch?v=FGBhQbmPwH8
rip-stream "Daft Punk - One More Time"
```

It prints the job log live and exits with `0` when done, `1` if the job failed.
**Ctrl‑C** cancels the job on the server (tracks already downloaded stay).

## Setup

`scripts/setup.sh` links `/usr/local/bin/rip-stream` →
`/opt/ripstream/server/ripstream-cli` (a copy of [`server/install`](../server/install)).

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
| `RIPSTREAM_URL` | `http://127.0.0.1:5050` | server address (can be remote, e.g. `https://rip.example.com`) |
| `RIPSTREAM_CLI_CONFIG` | `~/.config/streamrip-cli.json` | config file |
| `RIPSTREAM_TOKEN_CACHE` | `~/.cache/streamrip-cli-token` | token cache |
| `MUSIC_DIR` | `/var/lib/navidrome/music/FLAC` | used to fix `.m3u8` playlist entries after a rip |

## Using it as `install`

If the file is installed under the name **`install`** (e.g.
`ln -s /opt/ripstream/server/ripstream-cli /usr/local/sbin/install`), then
`install <music link>` rips, and **anything else is passed to the real
coreutils `install`** (`install -m 755 file /dest` keeps working). Plain text is
not accepted in that mode, only links.
