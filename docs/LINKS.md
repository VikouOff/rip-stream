# Links: what you can share, tested

Every app × link type below was run through the server's real link-resolution
code on 2026-12-10. The test tool, [`tests/linktest.py`](../tests/linktest.py),
does everything except the download itself: it records what would be
downloaded. Re-run it any time:

```sh
/opt/ripstream/venv/bin/python tests/linktest.py server/app.py deezer < tests/links.tsv
```

(the second argument is the source to test with: `deezer`, `qobuz`, `tidal`,
`youtube`, `soundcloud`). Results: **52 of 54 links work**; the 2 others are
limits of the service, and Rip Stream says what to do instead.

## Results (source: Deezer)

"What it found" is what the server read from the link; "Would download" is
what it then queued (`rip …` = downloaded directly by streamrip; `N track(s)` =
matched one by one; `artist discography` = every album).

| | Link | Example | What it found | Would download |
|---|---|---|---|---|
| ✓ | spotify track | `https://open.spotify.com/track/0DiWol3AO6WpXZgp0goxAV` | Track: One More Time by Daft Punk | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | spotify album | `https://open.spotify.com/album/2noRn2Aes5aoNVsU6iWThc` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | spotify playlist (user) | `https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M` | Playlist: Today’s Top Hits (50 tracks) | 50 track(s) → playlist 'Today’s Top Hits' e.g. Bad Bunny - DtMF |
| ✓ | spotify artist | `https://open.spotify.com/artist/4tZwfgrHOc3mvqYlEYSvVi` | Artist: Daft Punk on Deezer (39 albums, ~~12.8 GB) | artist discography: Daft Punk (39 albums) |
| ✓ | spotify uri | `spotify:album:2noRn2Aes5aoNVsU6iWThc` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | deezer track | `https://www.deezer.com/track/3135556` |  | 1 rip(s) e.g. https://www.deezer.com/track/3135556 |
| ✓ | deezer album | `https://www.deezer.com/album/302127` |  | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | deezer playlist | `https://www.deezer.com/playlist/1313621735` | Playlist: Top USA (100 tracks) | 100 rip(s) e.g. https://www.deezer.com/track/62710442 |
| ✓ | deezer artist | `https://www.deezer.com/artist/27` |  | 1 rip(s) e.g. https://www.deezer.com/artist/27 |
| ✓ | apple song | `https://music.apple.com/us/song/one-more-time/697195462` | Track: One More Time by Daft Punk (1 tracks) | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | apple album | `https://music.apple.com/us/album/discovery/697194953` | Album: Discovery by Daft Punk (14 tracks) | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | apple album track (?i=) | `https://music.apple.com/us/album/discovery/697194953?i=697195462` | Track: One More Time by Daft Punk (1 tracks) | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | apple playlist | `https://music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd4114…` | Playlist: Today’s Hits (50 tracks) | 50 track(s) → playlist 'Today’s Hits' e.g. KAROL G, Judeline & rusowsky - BbY WOW |
| ✓ | apple artist | `https://music.apple.com/us/artist/daft-punk/5468295` | Artist: Daft Punk | artist discography: Daft Punk (39 albums) |
| ✓ | lastfm track | `https://www.last.fm/music/Daft+Punk/_/One+More+Time` | Track: One More Time by Daft Punk | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | lastfm album | `https://www.last.fm/music/Daft+Punk/Discovery` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | lastfm artist | `https://www.last.fm/music/Daft+Punk` | Artist: Daft Punk | artist discography: Daft Punk (39 albums) |
| ✓ | shazam song | `https://www.shazam.com/song/697195462/one-more-time` | Track: One More Time by Daft Punk | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | shazam artist | `https://www.shazam.com/artist/daft-punk/5468295` | Artist: Daft Punk | artist discography: Daft Punk (39 albums) |
| ✓ | qobuz album | `https://www.qobuz.com/fr-fr/album/discovery-daft-punk/0724384960650` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | qobuz artist | `https://www.qobuz.com/fr-fr/interpreter/daft-punk/36819` | Artist: Daft Punk | artist discography: Daft Punk (39 albums) |
| ✓ | youtube video | `https://www.youtube.com/watch?v=FGBhQbmPwH8` | Track: Daft Punk - One More Time by ? | 1 track(s) e.g.  - Daft Punk - One More Time |
| ✓ | youtube channel | `https://www.youtube.com/@daftpunk` | Artist: Daft Punk | artist discography: Daft Punk (39 albums) |
| ✓ | soundcloud artist | `https://soundcloud.com/odesza` | Artist: ODESZA | artist discography: ODESZA (56 albums) |
| ✓ | amazon share text | `Check out Discovery by Daft Punk on Amazon Music https://music.amaz…` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | spotify playlist (editorial) | `https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M` | Playlist: Today’s Top Hits (50 tracks) | 50 track(s) → playlist 'Today’s Top Hits' e.g. Bad Bunny - DtMF |
| ✓ | spotify intl link | `https://open.spotify.com/intl-fr/track/0DiWol3AO6WpXZgp0goxAV?si=abc` | Track: One More Time by Daft Punk | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | shazam old track link | `https://www.shazam.com/track/5933917/one-more-time` | Track: Stairway to Heaven by Led Zeppelin | 1 track(s) e.g. Led Zeppelin - Stairway to Heaven |
| ✓ | shazam share text | `I used Shazam to discover One More Time by Daft Punk. https://www.s…` | Track: Stairway to Heaven by Led Zeppelin | 1 track(s) e.g. Led Zeppelin - Stairway to Heaven |
| ✓ | tidal track | `https://tidal.com/browse/track/77640618` | Track: Zoo Station by U2 | 1 track(s) e.g. U2 - Zoo Station |
| ✓ | tidal album | `https://tidal.com/browse/album/77640617` | Album: Achtung Baby by U2 | 1 rip(s) e.g. https://www.deezer.com/album/1316058 |
| ✓ | tidal artist | `https://tidal.com/browse/artist/8992` | Artist: Queen | artist discography: Queen (88 albums) |
| ✓ | tidal playlist | `https://tidal.com/browse/playlist/0063015f-0e62-420b-9f8e-c3c6b3619732` | Playlist: Absolute Christmas (36 tracks) | 36 track(s) → playlist 'Absolute Christmas' e.g. Queen - Thank God It's Christmas |
| ✓ | tidal mix | `https://tidal.com/browse/mix/00059aaff82c9865226ad3c8bb6755` | Playlist: TIDAL Mix (100 tracks) | 100 track(s) → playlist 'TIDAL Mix' e.g. Queen - Bohemian Rhapsody |
| ✓ | tidal listen link | `https://listen.tidal.com/album/77640617` | Album: Achtung Baby by U2 | 1 rip(s) e.g. https://www.deezer.com/album/1316058 |
| ✓ | qobuz open album | `https://open.qobuz.com/album/0724384960650` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✗ | qobuz playlist (no login) | `https://open.qobuz.com/playlist/1234567` |  | **Qobuz playlist 'UKW Smooth by ulfkaltwasser': Qobuz only shows playlist tracks to signed-in users. Connect Qob** |
| ✓ | youtube album (OLAK) | `https://www.youtube.com/playlist?list=OLAK5uy_nZZjkBu_E4olFSb5Ey-fQ…` | Album: Random Access Memories by  (13 tracks) | 1 rip(s) e.g. https://www.deezer.com/album/6575789 |
| ✓ | youtube playlist | `https://www.youtube.com/playlist?list=PLSdoVPM5Wnnff2xUcL_8wogQQeWx…` | Playlist: Daft Punk - Human After All (Remixes) (Official Audio) (15 tracks) | 15 track(s) → playlist 'Daft Punk - Human After All (Remixes) (Official Audio)' e.g.  - Daft Punk - Robot Rock (Soulwax Remix) |
| ✓ | youtube short link | `https://youtu.be/FGBhQbmPwH8` | Track: Daft Punk - One More Time by ? | 1 track(s) e.g.  - Daft Punk - One More Time |
| ✓ | ytmusic song | `https://music.youtube.com/watch?v=FGBhQbmPwH8` | Track: Daft Punk - One More Time by ? | 1 track(s) e.g.  - Daft Punk - One More Time |
| ✓ | ytmusic album | `https://music.youtube.com/playlist?list=OLAK5uy_kUDvDi-JgR__9d-UeVG…` | Album: Human After All by  (10 tracks) | 1 rip(s) e.g. https://www.deezer.com/album/303459 |
| ✓ | ytmusic artist | `https://music.youtube.com/channel/UC_kRDKYrUlrbtrSiyu5Tflg` | Artist: Daft Punk | artist discography: Daft Punk (39 albums) |
| ✓ | soundcloud track | `https://soundcloud.com/odesza/muzak-kier-hymn-odesza` | Track: Muzak Kier Hymn (ODESZA Severance Remix) by ODESZA (can't be downloaded from this p | 1 track(s) e.g. ODESZA - Muzak Kier Hymn (ODESZA Severance Remix) |
| ✓ | soundcloud set | `https://soundcloud.com/odesza/sets/selfish-soul-odesza-remix` | Track: Selfish Soul (ODESZA Remix) by ODESZA | 1 track(s) e.g. ODESZA - Selfish Soul (ODESZA Remix) |
| ✓ | bandcamp track | `https://c418.bandcamp.com/track/key` | Track: Key by C418 | 1 track(s) e.g. C418 - Key |
| ✓ | bandcamp album | `https://c418.bandcamp.com/album/minecraft-volume-alpha` | Album: Minecraft - Volume Alpha by C418 (24 tracks) | 1 rip(s) e.g. https://www.deezer.com/album/894481382 |
| ✓ | bandcamp artist | `https://c418.bandcamp.com/` | Artist: c418 | artist discography: C418 (9 albums) |
| ✓ | amazon track text | `Check out One More Time by Daft Punk on Amazon Music https://music.…` | Track: One More Time by Daft Punk | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | amazon artist text | `Check out Daft Punk on Amazon Music https://music.amazon.com/artist…` | Artist: Daft Punk | artist discography: Daft Punk (39 albums) |
| ✗ | amazon playlist text | `Check out All Hits on Amazon Music https://music.amazon.com/playlis…` |  | **Amazon Music playlists can't be read without an Amazon login. Share the songs or an album instead, or rebuild ** |
| ✓ | plain text | `Daft Punk - One More Time` | Track: Daft Punk - One More Time | 1 track(s) e.g.  - Daft Punk - One More Time |
| ✓ | plain text by | `One More Time by Daft Punk` | Track: One More Time by Daft Punk | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | soundcloud artist (2) | `https://soundcloud.com/odesza` | Artist: ODESZA | artist discography: ODESZA (56 albums) |

## Same links with another source

Links were also run with **YouTube** and **Qobuz** as the source (Spotify album,
playlist and artist; Deezer track, album, playlist and artist; Apple Music
album; Last.fm artist; Tidal album; Bandcamp album): 11/11 each. Every song is
matched on the chosen source the same way.

## Real downloads

On top of the dry run, real files were downloaded and checked (then deleted):

| Source | Link shared | Result |
|---|---|---|
| Deezer | Bandcamp track (C418 - Key) | FLAC, tagged |
| YouTube | Spotify track (Daft Punk - One More Time) | Opus, the original version (not a remix) |
| SoundCloud | independent SoundCloud upload | M4A, tagged |
| SoundCloud | ODESZA label remix | skipped: DRM-protected upload, reported as missing |

Qobuz and Tidal downloads need a paid account, see [SOURCES.md](SOURCES.md).

## Limits

| Link | Why | What to do |
|---|---|---|
| Qobuz playlist | Qobuz shows playlist contents only to signed-in users | Connect Qobuz (*Settings → Sources*), then it works |
| Amazon Music playlist | Amazon shows playlist contents only to signed-in Amazon users | Share the songs/albums, or the same playlist from Spotify/Deezer |
| SoundCloud label tracks | DRM-protected or 30 s "Go+" previews | They're matched by title on your source; pick Deezer/Qobuz/Tidal/YouTube |
| Bandcamp / Last.fm / Shazam playlists, Shazam albums | Those services have no such pages | – |

## How each link type is handled

- **Track** → one song, matched by ISRC when the service gives it, otherwise
  by title + artist (scored; a remix/live/sped-up version you didn't ask for
  scores lower).
- **Album** → by barcode (UPC) when available (Spotify, Tidal, Deezer), else
  title + artist; the whole album is downloaded.
- **Playlist** → every song, then a Navidrome playlist with the same name.
- **Artist** → the full discography of the artist whose name matches exactly.
- **Text** → `Artist - Title`, `Title by Artist`, or what apps add around a link
  ("Check out … on Amazon Music", "I used Shazam to discover …").
