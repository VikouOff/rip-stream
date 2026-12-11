# Links: what you can share, tested

Every app × link type below was run through the server's real link-resolution
code on 2026-12-10. The test tool, [`tests/linktest.py`](../tests/linktest.py),
does everything except the download itself: it records what would be
downloaded. Re-run it any time:

```sh
/opt/ripstream/venv/bin/python tests/linktest.py server/app.py deezer < tests/links.tsv
```

(the second argument is the source to test with: `deezer`, `qobuz`, `tidal`,
`youtube`, `soundcloud`). Results: **54 of 56 links work** (plus a second set of 53 other link forms below); the 2 others are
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

## More link forms (second pass)

Every other way an app writes the same link, plus more apps: Qobuz
`play.`/`open.` track links, Tidal videos and album/track links, Deezer locale
links, Spotify `embed` and `spotify:` URIs, old iTunes and `geo.` Apple links,
Apple music videos, YouTube Shorts/mobile/embed/timestamp links, SoundCloud tabs,
bare Amazon links, MusicBrainz, Genius, Audiomack, song.link / album.link,
and typed text with `–` dashes or quotes:

```sh
/opt/ripstream/venv/bin/python tests/linktest.py server/app.py deezer < tests/links-extra.tsv
```

**49 of 53 work.** The 4 ✗ are on purpose: podcasts aren't music, and a bare
Amazon artist link (no share text) says nothing without an Amazon login. A bare
Amazon **album** link is looked up on MusicBrainz by its Amazon ID; that works
for most albums. Links shared from the Amazon app always include the title, so
they work anyway. Both test files together: **104 of 109** (the 5 ✗ are the 4
above and the Qobuz playlist without a Qobuz login).

| | Link | Example | What it found | Would download |
|---|---|---|---|---|
| ✓ | qobuz track (open) | `https://open.qobuz.com/track/19512574` | Track: Dreams (2001 Remaster) by Fleetwood Mac | 1 track(s) e.g. Fleetwood Mac - Dreams (2001 Remaster) |
| ✓ | qobuz track (play) | `https://play.qobuz.com/track/19512574` | Track: Dreams (2001 Remaster) by Fleetwood Mac | 1 track(s) e.g. Fleetwood Mac - Dreams (2001 Remaster) |
| ✓ | qobuz album (play) | `https://play.qobuz.com/album/0724384960650` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | qobuz artist (open) | `https://open.qobuz.com/artist/36819` | Artist: Daft Punk | artist discography: Daft Punk (39 albums) |
| ✓ | tidal track no browse | `https://tidal.com/track/77640618` | Track: Zoo Station by U2 | 1 track(s) e.g. U2 - Zoo Station |
| ✓ | tidal album/track | `https://tidal.com/browse/album/77640617/track/77640618` | Track: Zoo Station by U2 | 1 track(s) e.g. U2 - Zoo Station |
| ✓ | tidal listen track | `https://listen.tidal.com/track/77640618` | Track: Zoo Station by U2 | 1 track(s) e.g. U2 - Zoo Station |
| ✓ | tidal listen artist | `https://listen.tidal.com/artist/8992` | Artist: Queen | artist discography: Queen (88 albums) |
| ✓ | tidal video | `https://tidal.com/browse/video/562574923` | Track: We Will Rock You by Queen (from the music video) | 1 track(s) e.g. Queen - We Will Rock You |
| ✓ | tidal ?u share | `https://tidal.com/browse/track/77640618?u` | Track: Zoo Station by U2 | 1 track(s) e.g. U2 - Zoo Station |
| ✓ | deezer locale track | `https://www.deezer.com/fr/track/3135556` |  | 1 rip(s) e.g. https://www.deezer.com/track/3135556 |
| ✓ | deezer locale album | `https://www.deezer.com/en/album/302127` |  | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | deezer artist top | `https://www.deezer.com/en/artist/27/top_track` |  | 1 rip(s) e.g. https://www.deezer.com/artist/27/top_track |
| ✗ | deezer podcast episode | `https://www.deezer.com/episode/976052902` |  | **That's a podcast, not music: Rip Stream only downloads songs.** |
| ✓ | spotify embed | `https://open.spotify.com/embed/track/0DiWol3AO6WpXZgp0goxAV` | Track: One More Time by Daft Punk | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | spotify uri artist | `spotify:artist:4tZwfgrHOc3mvqYlEYSvVi` | Artist: Daft Punk on Deezer (39 albums, ~12.8 GB) | artist discography: Daft Punk (39 albums) |
| ✓ | spotify uri playlist | `spotify:playlist:37i9dQZF1DXcBWIGoYBM5M` | Playlist: Today’s Top Hits (50 tracks) | 50 track(s) → playlist 'Today’s Top Hits' e.g. Bad Bunny - DtMF |
| ✓ | spotify uri track | `spotify:track:0DiWol3AO6WpXZgp0goxAV` | Track: One More Time by Daft Punk | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | spotify album ?si | `https://open.spotify.com/album/2noRn2Aes5aoNVsU6iWThc?si=x1y2z3` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✗ | spotify podcast episode | `https://open.spotify.com/episode/4rOoJ6Egrf8K2IrywzwOMk` |  | **That's a podcast, not music: Rip Stream only downloads songs.** |
| ✓ | apple album no locale | `https://music.apple.com/album/discovery/697194953` | Album: Discovery by Daft Punk (14 tracks) | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | apple geo link | `https://geo.music.apple.com/us/album/discovery/697194953?i=697195462` | Track: One More Time by Daft Punk (1 tracks) | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | apple itunes old | `https://itunes.apple.com/us/album/discovery/id697194953` | Album: Discovery by Daft Punk (14 tracks) | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | apple fr locale | `https://music.apple.com/fr/album/discovery/697194953` | Album: Discovery by Daft Punk (14 tracks) | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | apple music video | `https://music.apple.com/us/music-video/one-more-time/981695406` | Track: One More Time by Daft Punk (1 tracks) | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | youtube shorts | `https://www.youtube.com/shorts/FGBhQbmPwH8` | Track: Daft Punk - One More Time by ? | 1 track(s) e.g.  - Daft Punk - One More Time |
| ✓ | youtube mobile | `https://m.youtube.com/watch?v=FGBhQbmPwH8` | Track: Daft Punk - One More Time by ? | 1 track(s) e.g.  - Daft Punk - One More Time |
| ✓ | youtube embed | `https://www.youtube.com/embed/FGBhQbmPwH8` | Track: Daft Punk - One More Time by ? | 1 track(s) e.g.  - Daft Punk - One More Time |
| ✓ | youtube video in playlist | `https://www.youtube.com/watch?v=FGBhQbmPwH8&list=PLSdoVPM5Wnnff2xUcL_…` | Playlist: Daft Punk - Human After All (Remixes) (Official Audio) (15 … | 15 track(s) → playlist 'Daft Punk - Human After All (Remixes) (Official Audio)' e.g.  - Daft Punk - Robot Roc… |
| ✓ | youtube with time | `https://youtu.be/FGBhQbmPwH8?t=42` | Track: Daft Punk - One More Time by ? | 1 track(s) e.g.  - Daft Punk - One More Time |
| ✓ | ytmusic playlist | `https://music.youtube.com/playlist?list=PLSdoVPM5Wnnff2xUcL_8wogQQeWx…` | Playlist: Daft Punk - Human After All (Remixes) (Official Audio) (15 … | 15 track(s) → playlist 'Daft Punk - Human After All (Remixes) (Official Audio)' e.g.  - Daft Punk - Robot Roc… |
| ✓ | ytmusic browse album | `https://music.youtube.com/browse/MPREb_bqWA6mAZFWS` | Playlist: Pedha Rasi Peddamma Katha (4 tracks) | 4 track(s) → playlist 'Pedha Rasi Peddamma Katha' e.g. Dr. M. Balamuralikrishna - Siva Manoranjani |
| ✓ | soundcloud mobile | `https://m.soundcloud.com/odesza/muzak-kier-hymn-odesza` | Track: Muzak Kier Hymn (ODESZA Severance Remix) by ODESZA (can't be d… | 1 track(s) e.g. ODESZA - Muzak Kier Hymn (ODESZA Severance Remix) |
| ✓ | soundcloud tracks tab | `https://soundcloud.com/odesza/tracks` | Artist: ODESZA | artist discography: ODESZA (56 albums) |
| ✓ | soundcloud popular | `https://soundcloud.com/odesza/popular-tracks` | Artist: ODESZA | artist discography: ODESZA (56 albums) |
| ✓ | soundcloud albums tab | `https://soundcloud.com/odesza/albums` | Artist: ODESZA | artist discography: ODESZA (56 albums) |
| ✓ | soundcloud ?si share | `https://soundcloud.com/odesza/muzak-kier-hymn-odesza?si=abc&utm_sourc…` | Track: Muzak Kier Hymn (ODESZA Severance Remix) by ODESZA (can't be d… | 1 track(s) e.g. ODESZA - Muzak Kier Hymn (ODESZA Severance Remix) |
| ✓ | amazon album bare | `https://music.amazon.com/albums/B09CKCQ149` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | amazon album trackAsin | `https://music.amazon.com/albums/B09CKCQ149?trackAsin=B09CKBW8G5` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | amazon uk album | `https://music.amazon.co.uk/albums/B09CKCQ149` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✗ | amazon artist bare | `https://music.amazon.com/artists/B000QJPRJM/daft-punk` |  | **Amazon doesn't show what this link is without an Amazon login. Share it from the Amazon Music app (it adds … |
| ✓ | lastfm locale track | `https://www.last.fm/fr/music/Daft+Punk/_/One+More+Time` | Track: One More Time by Daft Punk | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | lastfm album | `https://www.last.fm/music/Daft+Punk/Discovery` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | musicbrainz recording | `https://musicbrainz.org/recording/a78f0f7f-46fc-49c0-919c-a89f4ff9ecdb` | Track: One More Time by Daft Punk | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | musicbrainz release-group | `https://musicbrainz.org/release-group/48117b90-a16e-34ca-a514-19c702d…` | Album: Discovery by Daft Punk | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | musicbrainz artist | `https://musicbrainz.org/artist/056e4f3e-d505-4dad-8ec1-d04f521cbb56` | Artist: Daft Punk | artist discography: Daft Punk (39 albums) |
| ✓ | genius song | `https://genius.com/Daft-punk-one-more-time-lyrics` | Track: One More Time by Daft Punk (1 tracks) | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | audiomack artist | `https://audiomack.com/daft-punk` | Artist: daft punk | artist discography: Daft Punk (39 albums) |
| ✓ | odesli song.link | `https://song.link/s/0DiWol3AO6WpXZgp0goxAV` |  | 1 rip(s) e.g. https://www.deezer.com/track/3135553 |
| ✓ | odesli album.link | `https://album.link/s/2noRn2Aes5aoNVsU6iWThc` |  | 1 rip(s) e.g. https://www.deezer.com/album/302127 |
| ✓ | text dash unicode | `Daft Punk – One More Time` | Track: Daft Punk - One More Time | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | text with quotes | `"One More Time" by Daft Punk` | Track: "One More Time" by Daft Punk | 1 track(s) e.g. Daft Punk - One More Time |
| ✓ | text artist only | `Daft Punk` | Track: Daft Punk | 1 track(s) e.g.  - Daft Punk |

Music videos (Tidal, Apple, YouTube) download the **song**, matched on your source.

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
| YouTube | Spotify track (Daft Punk - One More Time) | the original version (not a remix); since 1.3 saved as MP3 |
| SoundCloud | independent SoundCloud upload | tagged; since 1.3 saved as MP3 |
| SoundCloud | ODESZA label remix | skipped: DRM-protected upload, reported as missing |

Qobuz and Tidal downloads need a paid account, see [SOURCES.md](SOURCES.md).

## Videos: share a video, get its song

Share a TikTok, an Instagram Reel or post, a YouTube Short, a Facebook Reel (or
a Snapchat Spotlight, an X / Reddit post, a Twitch clip) and Rip Stream
downloads **the song the platform says is in it**, with your usual source,
format and fallback. Nothing is listened to (no audio recognition, no
fingerprinting, no paid API) and no login or cookie is used: only the public
data the platform shows next to the video ("♫ Espresso · Sabrina Carpenter").
The video's own audio is never downloaded as if it were the song.

| Platform | Gives the song? | Read from | Short links |
|---|---|---|---|
| **TikTok** | ✓ title, artist, album; an *original sound* that TikTok recognised as a released song (the song card under the video) gives that song; otherwise says it's an original sound | the post page's data (+ yt-dlp) | `vm.tiktok.com`, `vt.tiktok.com`, `tiktok.com/t/…` |
| **Instagram** Reels / posts | ✓ when the music comes from Instagram's library; *Original audio* = no song | Instagram's public post query | `instagram.com/share/…` |
| **YouTube Shorts** | ✓ when YouTube shows a *Music* section under the Short | the watch page | `youtube.com/shorts/…?si=`, `m.youtube.com` |
| **Facebook** Reels | ✓ for library music; *Original audio* = no song | the reel page | `facebook.com/share/r/…`, `/share/v/…`, `fb.watch` |
| **Snapchat** Spotlight | ✗ the page doesn't name the sound | – | `snapchat.com/t/…` |
| **X / Twitter** | ✗ no song attached to posts | – | `t.co` |
| **Reddit** | ✗ no song attached to posts | – | `redd.it`, `reddit.com/r/…/s/…`, `v.redd.it` |
| **Twitch** clips | ✗ no song attached to clips | – | – |

What you see:

- Song found: `Song from TikTok post: Sabrina Carpenter - Espresso`, then the
  usual matching and download. The queue shows the song with *From TikTok*.
- Original sound: `This TikTok post uses an original sound, no song to download
  (original sound - …)`. The job ends normally (no error); the queue shows
  *No song*. "Original sound" is recognised in more than 25 languages (*son original*,
  *sonido original*, *Originalton*, *原聲*, *オリジナル楽曲*…).
- Original sound that is really a song: many TikToks are labelled *son original*
  (the creator's upload) while playing a released song, and TikTok shows that
  song in a card under the video (with Spotify / Apple Music buttons). Since
  1.4.1 that card is used: `Song from TikTok post: Josman - La Plaie`. The song's
  title and artist come from Apple's public iTunes lookup, or Spotify's public
  embed page, for the ids TikTok gives; no login.
- No data: `X doesn't say which song is in this video, so there's no song to
  download`.
- Private, deleted or blocked: `Couldn't read the song from this Instagram
  reel: it may be private or deleted, or Instagram didn't answer. Try again
  later`.

**Lidarr mode** reads the same data on the phone
([`MediaSources.kt`](../app/src/main/java/online/vikou/ripstream/lidarr/MediaSources.kt))
and adds the album with that song to Lidarr, like any shared song.

### Results (2026-12-11)

[`tests/links-media.tsv`](../tests/links-media.tsv): for each platform a post
with a song, an original-sound or no-data post, and a short link. Each line
says what must happen (`song:<artist - title>`, `original`, `nosong`):

```sh
/opt/ripstream/venv/bin/python tests/linktest.py server/app.py deezer < tests/links-media.tsv
```

**31 of 31** pass on the server: TikTok 8 (2 songs, 3 originals in Spanish,
Chinese and English, an original sound with a song card, a `vt.tiktok.com` link, share text around the link),
YouTube Shorts 4, Instagram 5 (2 songs, an original, a `/share/` link with a
song and one with original audio), Facebook 5 (song, original audio, a reel
with no music at all, `/share/r/` links with a song and with original audio),
Snapchat 3, X 2, Reddit 3, Twitch 1. Real downloads, on a test library: TikTok →
*Sabrina Carpenter - Espresso* (FLAC), YouTube Short → *Rema - Calm Down* (MP3,
*MP3 only*), Facebook Reel → *Sabrina Carpenter - Espresso*, from the app and
the CLI.

The app (Lidarr mode, Android emulator): TikTok, YouTube Short, Instagram and
Facebook songs added to Lidarr; TikTok / Instagram originals and a Twitch clip
end with *No song*. The offline readers are tested on saved platform data on
both sides ([`tests/media-fixtures`](../tests/media-fixtures),
`tests/test_media_sources.py`, `MediaSourcesTest.kt`).

## Limits

| Link | Why | What to do |
|---|---|---|
| Qobuz playlist | Qobuz shows playlist contents only to signed-in users | Connect Qobuz (*Settings → Sources*), then it works |
| Podcasts (Spotify, Deezer, Apple…) | Not music | Rip Stream says so and stops |
| Bare Amazon artist link (no share text) | Amazon's page is empty without a login | Share it from the Amazon app (adds the name), or type the artist |
| Amazon Music playlist | Amazon shows playlist contents only to signed-in Amazon users | Share the songs/albums, or the same playlist from Spotify/Deezer |
| SoundCloud label tracks | DRM-protected or 30 s "Go+" previews | They're matched by title on your source; pick Deezer/Qobuz/Tidal/YouTube |
| Bandcamp / Last.fm / Shazam playlists, Shazam albums | Those services have no such pages | – |
| Video with an *original sound*, or from Snapchat / X / Reddit / Twitch | The platform names no song (originals are the creator's own audio) | Find the song name and type `Artist - Title` |
| Instagram / Facebook video says "Couldn't read the song" | Private post, deleted post, or the site refused the request | Try again later; open the post and type the song shown under the video |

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
