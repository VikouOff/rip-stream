# Changelog

APK downloads: [Releases](https://github.com/VikouOff/rip-stream/releases).
Install a new APK over the old one, settings are kept. If you run a server,
update it too: `git pull && sudo ./scripts/update.sh` ([SETUP.md](docs/SETUP.md#10-keep-it-up-to-date)).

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
