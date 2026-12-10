# Lidarr mode: just the app, no Rip Stream server

Already run [Lidarr](https://lidarr.audio)? Install the Rip Stream app, pick
**Lidarr** on the first screen, and every song, album, artist or playlist you
share from a music app is added to Lidarr, which downloads it with **your own
indexers and download client** into your library. No Rip Stream server, no
Navidrome login, no Deezer ARL.

<p align="center">
  <img src="media/lidarr/01-choose.png" width="230" alt="First start: Rip Stream server or Lidarr">
  <img src="media/lidarr/02-connect.png" width="230" alt="Lidarr address and API key">
  <img src="media/lidarr/04-queue.png" width="230" alt="Shared albums in the queue">
</p>

|  | Rip Stream server | Lidarr mode |
|---|---|---|
| What you run | `scripts/setup.sh` (server + Navidrome) | Only Lidarr (yours) |
| Where music comes from | Deezer, Qobuz, Tidal, YouTube, SoundCloud | Your Lidarr indexers (Usenet / torrents) + download client |
| A shared **song** | That song | **Its album** (Lidarr only manages albums) |
| A shared **album** | The album | The album |
| A shared **artist** | Whole discography | The artist, monitored as you choose (all albums, latest, new releases only, or just added) |
| A shared **playlist** | Every song + a Navidrome playlist | Every album the songs are on, and the playlist on your Navidrome if you [add it](#5-playlists-optional) |
| How fast | Minutes | When Lidarr finds a release: minutes to days |

## 1. What you need

- Lidarr 1.x, 2.x or 3.x, reachable from the phone (same Wi-Fi, Tailscale, or a
  reverse proxy: see [EXPOSE.md](EXPOSE.md), the same ways work for Lidarr).
- In Lidarr: a **root folder** (*Settings → Media Management → Root Folders*),
  at least one **indexer** and a **download client**. Without them Lidarr adds
  the album but never downloads it.

## 2. Get the API key

In Lidarr: **Settings → General → Security → API Key**. Copy it (the copy
button is next to the field).

<p align="center"><img src="media/lidarr/lidarr-apikey.png" width="640" alt="Lidarr settings, General, Security, API Key"></p>

## 3. Install the app and connect

1. Install the APK (`rip-stream.apk` from the [Releases page](https://github.com/VikouOff/rip-stream/releases/latest) or your build, see
   [ANDROID.md](ANDROID.md)).
2. On the first screen, tap **Lidarr** (top switch).
3. **Lidarr address**: what you open in the browser, with its URL base if you
   set one: `http://192.168.1.10:8686`, `https://lidarr.example.com`,
   `https://example.com/lidarr`.
4. **API key**: from step 2. Tap **Connect to Lidarr**.

The app checks the key, then picks your first root folder, a quality profile
named "Lossless" if there is one (else the first), and the "Standard" metadata
profile. Change them in **Settings → Adding to Lidarr**.

<p align="center">
  <img src="media/lidarr/01-choose.png" width="230" alt="Mode switch">
  <img src="media/lidarr/02-connect.png" width="230" alt="Connect form">
  <img src="media/lidarr/05-settings.png" width="230" alt="Lidarr settings in the app">
</p>

Messages you may see:

| Message | Fix |
|---|---|
| Wrong API key | Copy it again from *Settings → General → Security* |
| No Lidarr API at this address | Add the URL base (e.g. `/lidarr`) or fix the port |
| Lidarr has no root folder yet | Add one in Lidarr: *Settings → Media Management* |
| Can't reach … | Phone not on the same network / VPN, or Lidarr bound to `127.0.0.1` |

## 4. Share

In Spotify, YouTube, Apple Music, Deezer, Tidal, SoundCloud, Shazam… tap
**Share → Rip Stream**. You can also paste a link or type `Artist - Title` on
the Home screen and tap **Add to Lidarr**.

<p align="center">
  <img src="media/lidarr/03-home.png" width="230" alt="Home in Lidarr mode">
  <img src="media/lidarr/04-queue.png" width="230" alt="Queue">
  <img src="media/lidarr/06-lidarr-wanted.png" width="230" alt="The album, monitored in Lidarr">
</p>

What happens:

1. The link is read **on the phone** (same apps as the server, see
   [LINKS.md](LINKS.md)): title, artist, album.
2. A song becomes its album: the original album is looked up on Deezer's public
   catalogue (not a remix, live or karaoke album).
3. The album or artist is matched in Lidarr's catalogue (MusicBrainz): same
   artist, same title, studio albums first. If Lidarr's search doesn't find it,
   MusicBrainz is asked directly.
4. It's added **monitored**, the artist too, and a search starts right away.
5. The queue shows *Wanted in Lidarr*, then *Downloading 45%*, then the number
   of tracks in your library. A notification tells you when it's there (the app
   checks every 15 minutes in the background while something is waiting).

Already in Lidarr? It's just monitored and searched again, nothing is duplicated.

**When you share an artist** (*Settings*):

| Option | Lidarr setting | Result |
|---|---|---|
| All | Monitor all albums | Whole discography is searched |
| Latest | Monitor latest album | Latest album now, every new release later |
| New only | Monitor future albums | Nothing now, every new release later |
| Just add | None | Artist in Lidarr, nothing monitored |

## 5. Playlists (optional)

Lidarr has no playlists: it downloads the **albums** of a shared playlist. To
also get the **playlist itself**, give the app the music server that plays
Lidarr's folder: **Settings → Playlists**, then its address, username and
password, then **Connect**. Navidrome works, and so does any server with the
Subsonic API: Gonic, Airsonic, Ampache…

<p align="center">
  <img src="media/lidarr/07-playlists.png" width="230" alt="Settings, Playlists: Navidrome address, username, password">
  <img src="media/lidarr/08-playlist-job.png" width="230" alt="Queue: Playlist, 4 of 6 songs so far">
</p>

| Field | Value |
|---|---|
| **Navidrome address** | what you open in the browser, e.g. `http://192.168.1.10:4533` or `https://music.example.com` |
| **Username / Password** | your Navidrome login (encrypted on the phone, sent only to that server) |

Then, for each shared playlist:

1. Right away the playlist is created with the **same name**, holding the songs
   your library already has, **in the shared order**.
2. Each time Lidarr brings new tracks, the app finds the songs on the server
   and adds them, still in order. The queue shows *Playlist: 4 of 6 songs so
   far*.
3. The music server needs to scan new files first. The app asks it to scan
   (Navidrome: admin logins only), and checks again every 10 minutes for a
   day after the last new tracks.

Songs are matched on title and artist, without "feat." or "Remastered", and
on the same album when there's a choice. A song with the same title by
another artist is never used. The **Public playlists** switch
(*Settings → When a link is shared*) decides who can see them on Navidrome.

Playlists shared before you connected are filled in too.

## 6. Limits

- Lidarr manages **albums**: one song = its whole album. A song that only
  exists as a single is added as that single, if your metadata profile allows
  singles (*Settings → Profiles → Metadata*; "Standard" = albums only).
- Lidarr knows what **MusicBrainz** knows: brand-new releases or SoundCloud-only
  remixes may not be there yet. They're listed under *Not found in Lidarr*.
- **Playlists**: Spotify, Deezer, Apple Music and Tidal playlists work (each
  album is added; the playlist itself goes to your music server, see
  [Playlists](#5-playlists-optional)). YouTube playlists that aren't albums, Qobuz playlists and
  Amazon playlists can't be read without a login.
- Lidarr's metadata server (api.lidarr.audio) sometimes answers slowly or with
  errors; the app retries, and a failed share can be shared again.
- The job list lives on the phone: *Remove from list* only removes it from the
  app, never from Lidarr.

## Switch back to Rip Stream

**Settings → Disconnect**, then pick *Rip Stream server* on the first screen.
You can switch any time; the Lidarr list stays on the phone.

## Tested

With Lidarr 3.1, every link of [`tests/links.tsv`](../tests/links.tsv) and
[`tests/links-extra.tsv`](../tests/links-extra.tsv) was read on the phone and
matched in Lidarr: **100 of 109** found. The 9 others: podcasts (2), playlists that need a
login (Qobuz, Amazon, plain YouTube ×3), a bare Amazon artist link, and 2
releases MusicBrainz doesn't have (a SoundCloud-only remix, a YouTube Music
album). Run it yourself (adds nothing to Lidarr):

```sh
RIPSTREAM_NET_TESTS=1 LIDARR_URL=http://127.0.0.1:8686 LIDARR_KEY=... \
  ./gradlew :app:testReleaseUnitTest --tests '*LidarrLinkTest*'
# report: app/build/lidarr-links.tsv
```
