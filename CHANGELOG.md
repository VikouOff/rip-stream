# Changelog

APK downloads: [Releases](https://github.com/VikouOff/rip-stream/releases).
Install a new APK over the old one, settings are kept. If you run a server,
update it too: `git pull && sudo ./scripts/update.sh` ([SETUP.md](docs/SETUP.md#10-keep-it-up-to-date)).

## 1.5: music on this disk or on Google Drive

- **Choose where the music is kept**: on the server's disk, as before, or on
  **Google Drive**. The installer asks (*Where is the music kept?*, setting 26
  in `setup.sh --settings`, or `--storage drive`). On Drive, the folder is
  mounted with rclone and this disk only keeps a cache (10 GB by default) of
  the songs you play and the new downloads. Quality is unchanged: the FLAC
  files are stored as they are. Music already on the disk is uploaded first.
  Everything in [docs/STORAGE.md](docs/STORAGE.md).
- On Drive, Rip Stream asks Navidrome to scan right after each job (its file
  watcher can't see changes on a mount), and checks the room left on Drive
  and on the cache disk before starting.
- The app shows where the music is: *5.0 TB free on Google Drive*.
- New files: `deploy/systemd/ripstream-music.service` (the mount),
  `deploy/nixos/music-drive.nix`. Server settings `STORAGE` and
  `DRIVE_CACHE_DIR` ([SERVER.md](docs/SERVER.md)).
- Server update: `git pull && sudo ./scripts/update.sh`, then
  `sudo ./scripts/setup.sh --settings` to switch to Drive.

## 1.4.1: TikTok "original sound" that is really a song

- Many TikToks are labelled *original sound* (*son original*…) while playing a
  released song; TikTok then shows the song in a card under the video. Rip
  Stream now uses that card and downloads the song (e.g. a `vm.tiktok.com`
  share → *Josman - La Plaie*) instead of saying "no song". Title and artist
  come from Apple's public iTunes lookup, or Spotify's public embed page, for
  the ids TikTok gives. Server and Lidarr mode.
- Tests: the post in `tests/links-media.tsv` (31/31), trimmed page data in
  `tests/media-fixtures` (`tiktok-songcard.html`, `itunes-lookup.json`,
  `spotify-embed.html`) read by both test suites.
- Server update: copy `server/media_sources.py` (`scripts/update.sh` does it).

## 1.4: share a video, get its song

- **Share a TikTok, Instagram Reel, YouTube Short or Facebook Reel** to Rip
  Stream: the song the platform says the video uses is downloaded like any
  shared song (your source, format, fallback, queue). The log and the queue say
  where it came from: `Song from TikTok post: Sabrina Carpenter - Espresso`,
  *From TikTok*.
- Only what the platform shows next to the video is used: no audio recognition,
  no login, no cookies, and the video's own audio is never saved as the song.
- **Original sounds** ("original sound - …", *son original*, *Originalton*,
  *原聲*… in more than 25 languages) and sites that never name a song
  (Snapchat, X, Reddit, Twitch) end with a clear message instead of an error;
  the queue shows *No song*.
- Short and share links are followed: `vm.tiktok.com`, `vt.tiktok.com`,
  `tiktok.com/t/`, `instagram.com/share/`, `facebook.com/share/r/`, `fb.watch`,
  `t.co`, `redd.it`, `reddit.com/…/s/`, `snapchat.com/t/`.
- **Lidarr mode** reads the same data on the phone and adds the album with the
  song to Lidarr.
- CLI: video links work the same (`rip-stream https://www.tiktok.com/@…/video/…`).
- Tests: `tests/links-media.tsv` (a song, an original or no-data post and a short
  link per platform, 30/30), saved platform data in `tests/media-fixtures` read
  by both the server and the app tests. Platform table:
  [docs/LINKS.md](docs/LINKS.md#videos-share-a-video-get-its-song).
- **New layout** (same themes): the link box sits at the bottom of Home, within
  thumb reach, with the source chips and the clipboard suggestion above it;
  the running job shows big on Home; each job says what it is in a sentence
  (*Track from TikTok*, *Playlist from Spotify, 3 not found*); the Queue is
  grouped in *Up next* and *Done*; Settings starts with your sources and has
  clear sections. The tab bar hides while typing.
- **New app icon**: a dot-matrix level meter whose peak dot is red (the
  notification icon matches).
- A video site that hangs is given up after 40 s instead of 90.
- Benchmark: video shares added (`tiktok`, `instagram`, `youtube-short`,
  `facebook` in `tests/bench.py`): 6.4 to 7.1 s from share to FLAC
  ([docs/BENCHMARK.md](docs/BENCHMARK.md)).
- README rewritten for 1.4, new screenshots, share-a-video demo (GIF + MP4).
- Server update: copy the new `server/media_sources.py` too (`scripts/update.sh`
  and Docker do it). No new Python dependency.

## 1.3.1: fixes found by testing every case, speed benchmark

Server:
- **Expired Deezer ARL** is now said plainly at the start of the job ("Deezer
  login expired: get a new ARL"), Deezer is skipped and the other sources are
  used. Before, every song just failed, and *FLAC only* wrongly said "Deezer only
  gave MP3". A free Deezer account with *FLAC only* is skipped the same way.
- **Full disk**: a job doesn't start with less than 300 MB free (`MIN_FREE_MB`),
  and a file cut short by a full disk is deleted instead of being counted as
  downloaded.
- **YouTube's "confirm you're not a bot"** (servers in data centers): one clear
  message, YouTube is skipped for the rest of the job instead of failing song by
  song, and a `cookies.txt` can be given (`YTDLP_COOKIES`,
  [TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md#sources)).
- A stuck YouTube / SoundCloud download is stopped after 5 minutes
  (`YTDLP_TIMEOUT`) instead of blocking the job, and the queue behind it.
- The fallback no longer takes a remix / live / sped-up version nobody asked
  for from YouTube or SoundCloud.
- A shared YouTube or SoundCloud link is used as is when its turn comes, even
  when another source is tried first (it used to be searched by title, and
  titles like "Beat (FREE DOWNLOAD - …)" weren't found).
- *Format* now applies everywhere: whole-artist downloads, web search picks and
  Qobuz / Tidal links used to ignore *MP3 only*.
- Every download goes to `MUSIC_DIR`, whatever folder the streamrip config
  names.
- Two downloads of the same login at once no longer share a temporary config
  (the first one to finish could delete it under the other).
- Web terminal: `format`, `fallback`, `source` and `settings` commands
  ([SERVER.md](docs/SERVER.md#http-api)).

App:
- Queue says *Can't reach the server* when the phone is offline, instead of
  "Nothing ripping" (downloads keep going on the server).

Tests: [BENCHMARK.md](docs/BENCHMARK.md) (speed, `tests/bench.py`), playlists
of 300 songs on Navidrome and gonic, playlist retry timing, update from 1.2.

## 1.3: missing songs come from other sources, FLAC / MP3 format

- **Other sources for missing songs.** A song that isn't on your source, isn't
  available there or fails to download is looked for on your other services
  (Qobuz, Tidal, Deezer), then YouTube, then SoundCloud. Only the missing songs
  move on, and playlists keep their order. App: *Settings → Sources → Try other
  sources*. CLI: `--no-fallback`. Server: `FALLBACK`.
- **Format.** *FLAC + MP3* (default: FLAC when the source has it, otherwise
  MP3), *FLAC only* (lossy files are skipped and the next source is tried) or
  *MP3 only* (MP3 320 kbps). App: *Settings → Sources → Format*. CLI:
  `--format`. Server: `DEFAULT_FORMAT`. YouTube and SoundCloud audio is now
  saved as MP3.
- Installer: two new settings, *Format* and *Other sources* (the settings
  after them move down by two).
- Fix: most YouTube results were rejected because the uploader's name was used
  as the artist.
- Fix: songs in a Deezer playlist that aren't available on Deezer were dropped
  silently. They are now listed, and tried on the other sources.

Details: [SOURCES.md](docs/SOURCES.md#missing-songs-other-sources-fallback).

## 1.2: playlists in Lidarr mode

- Lidarr has no playlists. In *Settings → Playlists*, add the music server that
  plays Lidarr's folder (Navidrome, or any server with the Subsonic API). Shared
  playlists are then created there in order, and filled in as Lidarr brings the
  albums. [LIDARR.md](docs/LIDARR.md#5-playlists-optional)

## 1.1: Lidarr mode

- **Lidarr mode.** Use the app with your Lidarr and no Rip Stream server. Pick
  *Lidarr* on the first screen and enter the address and API key. Shared links
  are read on the phone and added to Lidarr, monitored and searched: an artist,
  an album, the album a song is on, or every album in a playlist.
  [LIDARR.md](docs/LIDARR.md)
- **Server accounts.** `sudo ./scripts/setup.sh --accounts` logs the server in
  once (Deezer ARL, Qobuz, Tidal, Spotify), so users only need their Navidrome
  login. [SOURCES.md](docs/SOURCES.md#server-accounts)
- **More links.** 53 more link forms tested and fixed: Tidal videos, Apple Music
  videos, Spotify embeds, MusicBrainz, Amazon ASINs, song.link… [LINKS.md](docs/LINKS.md)
- **CLI.** When the command is named `install`, it rips every app's share text
  and typed songs, not only bare links. [CLI.md](docs/CLI.md)
- First GitHub release. The APK has no server address built in: you type it at
  first start.

## 1.0

- Share any music link from your phone and get FLAC in Navidrome. Sources:
  Deezer, Qobuz, Tidal, YouTube and SoundCloud.
- Interactive installer with a settings menu, plus the `rip-stream` command line
  tool and themes in the app.
