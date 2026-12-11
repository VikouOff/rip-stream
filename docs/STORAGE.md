# Where the music is kept: this server or Google Drive

Rip Stream and Navidrome use one music folder (`/var/lib/navidrome/music` by
default). That folder can be:

| | **Local** (default) | **Google Drive** |
|---|---|---|
| Where the files are | this server's disk | your Google Drive, mounted at the music folder with [rclone](https://rclone.org) |
| Disk you need | the whole library | a cache (10 GB by default) |
| Quality | FLAC / MP3 as downloaded | the same: each file is stored on Drive as it is and read back byte for byte |
| Playing a song | from disk | from the cache if you played it recently, else streamed from Drive (a second or two before the first play starts) |
| New songs in Navidrome | at once (file watcher) | at once: Rip Stream asks Navidrome to scan after each job |
| Needs | nothing | a Google account with room (15 GB free, more with Google One), rclone and FUSE (the installer adds them) |

Pick it in the installer (*Where is the music kept?*), or change it later:

```sh
sudo ./scripts/setup.sh --settings      # setting 26, "Music storage"
sudo ./scripts/setup.sh -y --storage drive --drive-remote gdrive:music
```

## What the installer does for Google Drive

1. Installs `rclone` and `fuse3` (apt, dnf, pacman).
2. If there's no rclone remote with that name yet, it opens `rclone config`:
   choose **n** (new remote), name it `gdrive`, storage **drive**, then log in.
   No browser on the server? Answer **n** to *Use web browser* and follow
   what rclone prints (you run one command on a computer with a browser and
   paste the result back).
3. Creates the Drive folder (`gdrive:music` by default).
4. **Music already in the folder** is uploaded first, checked, then the
   local folder is renamed to `music.local-<date>` (delete it once you're
   happy). Without that, the mount would hide those files.
5. Installs `ripstream-music.service`, which mounts the Drive folder at the
   music folder before Navidrome and Rip Stream start.
6. Sets `STORAGE=drive` and `DRIVE_CACHE_DIR` for the server, and Navidrome's
   scheduled scan to once an hour.

Switching back to **local** removes the mount. Your songs stay on Drive; copy
them back with `rclone copy gdrive:music /var/lib/navidrome/music -P`.

### "Rate limit exceeded" when logging in

rclone's built-in Google app is shared by every rclone user and Google
sometimes refuses new logins with it (`Erreur 403 : rate_limit_exceeded`).
Use your own (free, 5 minutes):
[rclone's guide](https://rclone.org/drive/#making-your-own-client-id). Paste
its client ID and secret when `rclone config` asks for `client_id` and
`client_secret`. It's also faster: the shared app is throttled.

## The cache

rclone keeps the songs you play and every new download in the cache folder
(`/var/cache/ripstream-drive`, 10 GB by default, `--drive-cache-size` to
change it). A new download is written there, shows up in Navidrome at once,
and is uploaded to Drive in the background. When the cache is full, the songs
not played for the longest time are removed from it (they stay on Drive).

Before a job starts, Rip Stream checks both the room left on Drive and on the
disk holding the cache (`MIN_FREE_MB`). The app shows the room left on Drive:
*5.0 TB free on Google Drive*.

## Docker

The mount is made on the host (the installer does it the same way), and the
containers use the mounted folder. Settings in `.env`: `STORAGE=drive`,
`DRIVE_CACHE=<cache folder>`, `ND_SCANSCHEDULE=@every 1h`. If the mount is
restarted, restart the containers too: `docker compose restart`.

## NixOS

Import [deploy/nixos/music-drive.nix](../deploy/nixos/music-drive.nix) (edit the
`let … in` block: remote, folder, cache), create the rclone remote once as
root (`nix-shell -p rclone --run "rclone config"`), upload what you already
have, then `nixos-rebuild switch`. Add to `/etc/ripstream/ripstream.env`:

```sh
STORAGE=drive
DRIVE_CACHE_DIR=/var/cache/ripstream-drive
```

## Server settings

| Variable | Default | |
|---|---|---|
| `STORAGE` | `local` | `drive` when `MUSIC_DIR` is on an rclone mount of Google Drive |
| `DRIVE_CACHE_DIR` | | rclone's cache folder, checked for free space before a job |

With `STORAGE=drive`, Rip Stream calls Navidrome's `startScan` after each job
with the login of the user who started it. Navidrome only allows that for
admin users; for the others, new songs appear at Navidrome's next scheduled
scan.

The same setup works with any storage rclone can mount (OneDrive, Dropbox,
S3…): the rclone remote is the only thing that changes.
