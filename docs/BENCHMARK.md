# Speed benchmark

How long a share takes from **Rip it** to the file in your library, measured
with [`tests/bench.py`](../tests/bench.py) on a real Rip Stream server.

![Seconds per song for each kind of share](media/benchmark.svg)

## Results

Server: a small home server (Intel i5-4310U, 4 threads, 2014 laptop CPU), Deezer
Premium, Navidrome on the same machine. Each scenario starts from an empty
library and ran 3 times (median shown); the 100-song playlist ran once.

| Share | Songs | Read link | Match | Download | Total | Per song | Size | Files |
|---|---:|---:|---:|---:|---:|---:|---:|---|
| Typed `Daft Punk - One More Time` | 1/1 | 0.3 s | 0.5 s | 4.3 s | **5.1 s** | 5.1 s | 41 MB | flac |
| Spotify song link | 1/1 | 0.3 s | 0.8 s | 4.3 s | **5.5 s** | 5.5 s | 41 MB | flac |
| Deezer album (14 songs), FLAC only | 14/14 | 0.3 s | 3.3 s | 25.2 s | **28.6 s** | 2.0 s | 419 MB | flac |
| Same album, MP3 only | 14/14 | 0.3 s | 3.3 s | 12.4 s | **17.6 s** | 1.3 s | 147 MB | mp3 |
| Spotify album (14 songs, matched on Deezer) | 14/14 | 0.8 s | 3.2 s | 24.9 s | **29.1 s** | 2.1 s | 419 MB | flac |
| Deezer playlist, 100 songs | 100/100 | 0.5 s | – | 170.5 s | **2 min 51 s** | 1.7 s | 2.2 GB | flac, 1 mp3 |
| SoundCloud link (yt-dlp, saved as MP3) | 1/1 | 1.8 s | – | 7.1 s | **8.9 s** | 8.9 s | 3 MB | mp3 |
| TikTok video → its song (1.4) | 1/1 | 2.8 s | 0.3 s | 3.0 s | **6.4 s** | 6.4 s | 22 MB | flac |
| Instagram Reel → its song (1.4) | 1/1 | 3.3 s | 0.5 s | 3.0 s | **6.9 s** | 6.9 s | 22 MB | flac |
| YouTube Short → its song (1.4) | 1/1 | 3.0 s | 0.5 s | 3.3 s | **7.1 s** | 7.1 s | 28 MB | flac |
| Facebook Reel → its song (1.4) | 1/1 | 3.3 s | 0.6 s | 3.0 s | **7.1 s** | 7.1 s | 22 MB | flac |

In the 100-song playlist, one song failed on Deezer and came from YouTube
through the [fallback](SOURCES.md#missing-songs-other-sources-fallback): the
total includes it.

**Matching alone** (nothing downloaded), the step Spotify, Apple Music and typed
shares go through: 300 songs of a Deezer playlist looked up by artist and title,
**299 found in 124 s, 0.41 s per song**. Reading the whole 1,376-song playlist
took 5.3 s.

## What it shows

- **Albums and playlists are fast per song (1.3 to 2.1 s)**: they are matched
  first, then downloaded in one batch, several songs at a time. A single song
  costs about 5 s: the 41 MB file takes about 2.5 s, the rest is starting the
  downloader and logging in to Deezer.
- **Download is most of the time.** At about 17 MB/s here, the connection and
  Deezer set the pace, not the CPU. MP3 320 files are about a third the size of
  FLAC, so *MP3 only* is about 40 % faster.
- **A Spotify link costs about half a second** more than the same album shared
  from Deezer (reading Spotify), then it's the same download.
- **Big playlists don't hit Deezer's rate limit**: matching runs about 2.4
  songs per second, under Deezer's limit (no "quota" errors in 300 lookups).
- **A video share costs about 1.5 s more than a song link**: reading the
  post (TikTok, Instagram, YouTube, Facebook page) takes about 3 s instead of
  0.3 s, then the song is matched and downloaded like any other. The post's
  video is never downloaded. (Same server, 2026-12-11; in the same run a
  Spotify song link took 5.3 s.)
- **YouTube and SoundCloud are slower per song** (yt-dlp downloads one song at
  a time and converts it to MP3), and they are only used for songs your main
  source doesn't have.

## Run it yourself

Use a test server whose `MUSIC_DIR` is empty: a song already in the library is
skipped, which would make the numbers look better. The script refuses a
non-empty folder and deletes every file a scenario writes before the next run.

```bash
# end to end, through the server's HTTP API
python tests/bench.py --server http://127.0.0.1:5050 --user NAME --password PASS \
    --music-dir /path/to/MUSIC_DIR --repeat 3 --md results.md
# some scenarios only
python tests/bench.py ... --only deezer-album,deezer-album-mp3
# matching only, no server and nothing downloaded (run with the server's venv)
/opt/ripstream/venv/bin/python tests/bench.py --matching server/app.py --songs 300
```

Scenarios: `text-track`, `spotify-track`, `deezer-album`, `deezer-album-mp3`,
`spotify-album`, `deezer-playlist`, `soundcloud`, `tiktok`, `instagram`,
`youtube-short`, `facebook`. The script only needs Python's
standard library. Your numbers depend mostly on your connection and on how busy
Deezer is.

How the stages are timed: the job log has no timestamps, so the script reads it
every 0.25 s. *Read link* runs until `Matching N tracks…` appears, *Match* until
`Downloading N tracks…`, *Download* until `DONE`. For YouTube and SoundCloud,
which match and download song by song, all of it counts as *Download*.
