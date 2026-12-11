package online.vikou.ripstream.lidarr

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.Normalizer

data class Song(val title: String, val artist: String, val album: String = "")

/** What a shared link or text points to. Lidarr works with artists and albums. */
sealed class Music {
    abstract val label: String
    /** [from]: the video post the song was read from ("TikTok post"), for shared videos. */
    data class Track(val song: Song, val from: String = "") : Music() { override val label get() = if (song.artist.isBlank()) song.title else "${song.title} by ${song.artist}" }
    data class Album(val title: String, val artist: String, val mbid: String = "") : Music() { override val label get() = "$title by $artist" }
    data class Artist(val name: String, val mbid: String = "") : Music() { override val label get() = name }
    data class Playlist(val name: String, val songs: List<Song>) : Music() { override val label get() = name }
    val kind get() = when (this) { is Track -> "track"; is Album -> "album"; is Artist -> "artist"; is Playlist -> "playlist" }
}

class ResolveException(message: String) : Exception(message)

/**
 * Reads a shared link (or "Artist - Title" text) on the phone, without the Rip
 * Stream server. Same apps as the server: Spotify, Deezer, Apple Music, Tidal,
 * Qobuz, YouTube (Music), SoundCloud, Bandcamp, Shazam, Last.fm, Amazon Music
 * (share text), MusicBrainz, Genius, song.link, and video posts (TikTok, Instagram,
 * YouTube Shorts, Facebook... see [MediaSources]). Blocking: call from IO.
 */
object LinkResolver {
    private val URL_RE = Regex("""https?://[^\s<>"']+""")
    private const val TIDAL_TOKEN = "CzET4vdadNUFQ5JU"   // Tidal's public web token (catalogue only)
    private val SHORT = listOf("spotify.link", "deezer.page.link", "link.deezer.com", "dzr.page.link",
        "on.soundcloud.com", "tidal.link", "a.co", "amzn.to", "shz.am", "lnk.to", "spoti.fi", "apple.co")
    private val ODESLI = listOf("song.link", "album.link", "artist.link", "odesli.co", "playlist.link")
    private val PODCAST = Regex("""open\.spotify\.com/(episode|show)/|deezer\.com/(\w\w/)?(episode|show)/|podcasts\.apple\.com|/podcasts/|music\.youtube\.com/podcast""")

    fun resolve(input: String): Music {
        var text = input.trim()
        Regex("""spotify:(track|album|playlist|artist):(\w+)""").find(text)?.let {
            if (!text.contains("http")) text = "https://open.spotify.com/${it.groupValues[1]}/${it.groupValues[2]}"
        }
        var url = URL_RE.find(text)?.value?.trimEnd('.', ',', ';', ')')
            ?: return fromText(text)
        val around = URL_RE.replace(text, "").trim(' ', '\n', '-', '–', ':')
        if (SHORT.any { host(url).let { h -> h == it || h.endsWith(".$it") } }) url = Net.finalUrl(url)
        if (MediaSources.isShortLink(url)) url = MediaSources.expand(url)
        if (MediaSources.platformOf(url) != null) {
            // A video (TikTok, Reels, Shorts...): the song the platform says is in it.
            val r = MediaSources.findSong(url)
            if (!r.found) throw MediaSources.NoSong(r)
            return Music.Track(Song(r.title, r.artist, r.album), r.from)
        }
        url = url.replace(Regex("spotify\\.com/(intl-\\w+/|embed/)"), "spotify.com/")
        if (ODESLI.any { host(url).endsWith(it) }) url = odesli(url)
        if (PODCAST.containsMatchIn(url)) throw ResolveException("That's a podcast, not music.")
        val h = host(url)
        return when {
            "spotify.com" in h -> spotify(url)
            "deezer.com" in h -> deezer(url)
            "apple.com" in h -> apple(url)
            "tidal.com" in h -> tidal(url)
            "qobuz.com" in h -> qobuz(url)
            "youtube.com" in h || h == "youtu.be" -> youtube(url)
            "soundcloud.com" in h -> soundcloud(url)
            h.endsWith("bandcamp.com") -> bandcamp(url)
            "shazam.com" in h -> shazam(url, around)
            "last.fm" in h -> lastfm(url)
            "amazon." in h -> amazon(url, around)
            "musicbrainz.org" in h -> musicbrainz(url)
            else -> generic(url, around)
        }
    }

    // ------------------------------------------------------------------ text
    fun fromText(raw: String): Music {
        var t = raw.replace(Regex("^I used Shazam to discover\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+[–—]\\s+"), " - ").trim(' ', '.')
        t = t.replace(Regex("\\s*[(\\[](?:feat\\.?|ft\\.?|featuring|with)\\s[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "")
        val q = { s: String -> s.trim(' ', '"', '\'', '“', '”', '«', '»', '‘', '’') }
        Regex("^(?:check out|listen to|now playing:?)\\s+", RegexOption.IGNORE_CASE).find(t)?.let { t = t.removeRange(it.range) }
        t = t.replace(Regex("\\s+on\\s+(Amazon Music|Apple Music|Spotify|Deezer|TIDAL|YouTube Music)[.!]*$", RegexOption.IGNORE_CASE), "")
        Regex("^(.+?)\\s+by\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)?.let {
            return Music.Track(Song(q(it.groupValues[1]), q(it.groupValues[2])))
        }
        if (" - " in t) { val (a, s) = t.split(" - ", limit = 2); return Music.Track(Song(q(s), q(a))) }
        if (t.isBlank()) throw ResolveException("Nothing to look for")
        // One name: an artist if Deezer knows it by exactly that name, else a song title.
        val hit = runCatching { Net.json("https://api.deezer.com/search?limit=5&q=${Net.enc(t)}").optJSONArray("data") }.getOrNull()
        val first = hit?.optJSONObject(0)
        if (first == null || norm(first.getJSONObject("artist").optString("name")) == norm(t)) return Music.Artist(q(t))
        return Music.Track(Song(first.optString("title"), first.getJSONObject("artist").optString("name"),
            first.optJSONObject("album")?.optString("title").orEmpty()))
    }

    // ------------------------------------------------------------------ services
    private fun spotify(url: String): Music {
        val m = Regex("open\\.spotify\\.com/(track|album|artist|playlist)/(\\w+)").find(url)
            ?: throw ResolveException("Unsupported Spotify link")
        val (type, id) = m.destructured
        val html = Net.get("https://open.spotify.com/embed/$type/$id")
        val data = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)
            ?.groupValues?.get(1) ?: throw ResolveException("Spotify didn't answer, try again")
        val e = JSONObject(data).getJSONObject("props").getJSONObject("pageProps").getJSONObject("state")
            .getJSONObject("data").getJSONObject("entity")
        val name = e.optString("name").ifBlank { e.optString("title") }
        fun artists(o: JSONObject): List<String> {
            o.optJSONArray("artists")?.let { a -> return (0 until a.length()).map { a.getJSONObject(it).optString("name") } }
            return o.optString("subtitle").replace(' ', ' ').split(Regex(",\\s*")).filter { it.isNotBlank() }
        }
        return when (type) {
            "track" -> Music.Track(Song(name, artists(e).firstOrNull().orEmpty()))
            "album" -> Music.Album(name, artists(e).firstOrNull().orEmpty())
            "artist" -> Music.Artist(name)
            else -> {
                val list = e.optJSONArray("trackList") ?: JSONArray()
                Music.Playlist(name, (0 until list.length()).map { list.getJSONObject(it) }
                    .map { Song(it.optString("title").ifBlank { it.optString("name") }, artists(it).firstOrNull().orEmpty()) }
                    .filter { it.title.isNotBlank() })
            }
        }
    }

    private fun deezer(url: String): Music {
        val m = Regex("deezer\\.com/(?:\\w\\w/)?(track|album|artist|playlist)/(\\d+)").find(url)
            ?: throw ResolveException("Unsupported Deezer link")
        val (type, id) = m.destructured
        val o = Net.json("https://api.deezer.com/$type/$id")
        o.optJSONObject("error")?.let { throw ResolveException("Deezer: ${it.optString("message")}") }
        return when (type) {
            "track" -> Music.Track(Song(o.optString("title"), o.getJSONObject("artist").optString("name"),
                o.optJSONObject("album")?.optString("title").orEmpty()))
            "album" -> Music.Album(o.optString("title"), o.getJSONObject("artist").optString("name"))
            "artist" -> Music.Artist(o.optString("name"))
            else -> {
                val d = o.getJSONObject("tracks").getJSONArray("data")
                Music.Playlist(o.optString("title"), (0 until d.length()).map { d.getJSONObject(it) }.map {
                    Song(it.optString("title"), it.getJSONObject("artist").optString("name"),
                        it.optJSONObject("album")?.optString("title").orEmpty())
                })
            }
        }
    }

    private fun itunes(id: String, entity: String? = null): List<JSONObject> {
        val r = Net.json("https://itunes.apple.com/lookup?country=US&id=$id" + (entity?.let { "&entity=$it" } ?: ""))
            .optJSONArray("results") ?: JSONArray()
        return (0 until r.length()).map { r.getJSONObject(it) }
    }

    private fun apple(url: String): Music {
        val u = url.replace(Regex("/id(\\d+)"), "/$1")
        val song = Regex("[?&]i=(\\d+)").find(u)?.groupValues?.get(1)
            ?: Regex("/(?:song|music-video)/(?:[^/]+/)?(\\d+)").find(u)?.groupValues?.get(1)
        if (song != null) {
            val t = itunes(song).firstOrNull { it.optString("wrapperType") == "track" }
                ?: throw ResolveException("Apple Music: song not found")
            return Music.Track(Song(t.optString("trackName"), t.optString("artistName"), t.optString("collectionName")))
        }
        Regex("/album/(?:[^/]+/)?(\\d+)").find(u)?.let {
            val a = itunes(it.groupValues[1]).firstOrNull() ?: throw ResolveException("Apple Music: album not found")
            return Music.Album(a.optString("collectionName").removeSuffix(" - Single").removeSuffix(" - EP"), a.optString("artistName"))
        }
        Regex("/artist/(?:[^/]+/)?(\\d+)").find(u)?.let {
            val a = itunes(it.groupValues[1]).firstOrNull() ?: throw ResolveException("Apple Music: artist not found")
            return Music.Artist(a.optString("artistName"))
        }
        if ("/playlist/" in u) {
            val html = Net.get(u)
            val songIds = Regex("music\\.apple\\.com/\\w+/song/[^/\"]+/(\\d+)").findAll(html).map { it.groupValues[1] }.distinct().take(200).toList()
            val name = Net.unescape(Regex("""<meta[^>]+property="og:title"[^>]+content="([^"]*)"""").find(html)?.groupValues?.get(1).orEmpty())
                .replace(Regex("\\s+(on|sur) Apple\\s*Music$"), "").ifBlank { "Apple Music playlist" }
            val songs = songIds.chunked(150).flatMap { itunes(it.joinToString(",")) }
                .filter { it.optString("wrapperType") == "track" }
                .map { Song(it.optString("trackName"), it.optString("artistName"), it.optString("collectionName")) }
            if (songs.isEmpty()) throw ResolveException("Couldn't read that Apple Music playlist")
            return Music.Playlist(name, songs)
        }
        return generic(url, "")
    }

    private fun tidalApi(path: String): JSONObject =
        Net.json("https://api.tidal.com/v1/$path${if ('?' in path) '&' else '?'}countryCode=US", mapOf("x-tidal-token" to TIDAL_TOKEN))

    private fun tidal(url: String): Music {
        val m = Regex("tidal\\.com/(?:browse/)?(?:album/\\d+/)?(track|video|album|artist|playlist|mix)/([\\w-]+)").find(url)
            ?: throw ResolveException("Unsupported Tidal link")
        val (type, id) = m.destructured
        fun songOf(t: JSONObject) = Song(t.optString("title"), t.optJSONObject("artist")?.optString("name").orEmpty(),
            t.optJSONObject("album")?.optString("title").orEmpty())
        fun items(path: String): List<Song> {
            val out = mutableListOf<Song>(); var offset = 0
            while (offset < 500) {
                val d = tidalApi("$path?limit=100&offset=$offset")
                val arr = d.optJSONArray("items") ?: break
                (0 until arr.length()).map { arr.getJSONObject(it).let { x -> x.optJSONObject("item") ?: x } }
                    .filter { it.optString("title").isNotBlank() }.forEach { out += songOf(it) }
                offset += 100
                if (offset >= d.optInt("totalNumberOfItems") || arr.length() == 0) break
            }
            return out
        }
        return when (type) {
            "track", "video" -> Music.Track(songOf(tidalApi("${type}s/$id")))
            "album" -> tidalApi("albums/$id").let { Music.Album(it.optString("title"), it.getJSONObject("artist").optString("name")) }
            "artist" -> Music.Artist(tidalApi("artists/$id").optString("name"))
            "playlist" -> Music.Playlist(tidalApi("playlists/$id").optString("title"), items("playlists/$id/items"))
            else -> Music.Playlist("TIDAL Mix", items("mixes/$id/items"))
        }
    }

    private fun qobuz(url: String): Music {
        val m = Regex("qobuz\\.com/(?:\\w\\w-\\w\\w/)?(album|track|artist|interpreter|playlists?)/(?:[^/]+/)*?(\\w+)/?(?:\\?|$)").find(url)
            ?: throw ResolveException("Unsupported Qobuz link")
        val kind = m.groupValues[1].let { if (it == "interpreter") "artist" else it.removeSuffix("s") }
        val title = Net.meta("https://open.qobuz.com/$kind/${m.groupValues[2]}")["og:title"].orEmpty()
            .removeSuffix(" is on Qobuz.com").trim()
        if (title.isBlank()) throw ResolveException("Qobuz didn't answer, try again")
        val by = Regex("^(.+?)\\s+by\\s+(.+)$").find(title)
        return when {
            kind == "artist" -> Music.Artist(title)
            kind == "playlist" -> throw ResolveException("Qobuz only shows playlist contents to signed-in users: share the albums instead.")
            by == null -> Music.Artist(title)
            kind == "album" -> Music.Album(by.groupValues[1], by.groupValues[2].split(",")[0])
            else -> Music.Track(Song(by.groupValues[1], by.groupValues[2].split(",")[0]))
        }
    }

    private fun youtube(url: String): Music {
        val u = URI(url); val parts = u.path.split('/').filter { it.isNotBlank() }
        val list = Regex("[?&]list=([\\w-]+)").find(url)?.groupValues?.get(1)
        if (parts.firstOrNull()?.let { it.startsWith("@") || it in listOf("channel", "c", "user") } == true) {
            val m = Net.meta(url, Net.BROWSER_UA)
            return Music.Artist((m["og:title"] ?: m["title"].orEmpty()).replace(Regex("\\s*-\\s*(Topic|YouTube)$"), "").trim())
        }
        if (parts.firstOrNull() == "browse" || (parts.firstOrNull() == "playlist" && list != null)) {
            // youtube.com album pages don't name the artist; YouTube Music's do ("Album • Artist").
            val page = if (list?.startsWith("OLAK") == true) "https://music.youtube.com/playlist?list=$list" else url
            val m = Net.meta(page, Net.BROWSER_UA)
            val t = (m["og:title"] ?: m["title"].orEmpty()).replace(Regex("\\s*-\\s*YouTube( Music)?$"), "").removePrefix("Album - ")
            val d = m["og:description"].orEmpty()
            Regex("^(?:Album|EP|Single)\\s*[·•]\\s*([^·•]+)").find(d)?.let { return Music.Album(t, it.groupValues[1].trim()) }
            if (list?.startsWith("OLAK") == true) return fromText(t).let { if (it is Music.Track) Music.Album(it.song.title, it.song.artist) else it }
            throw ResolveException("YouTube playlists can't be added to Lidarr: share the songs or the album instead.")
        }
        val id = when {
            u.host == "youtu.be" -> parts.firstOrNull()
            parts.firstOrNull() in listOf("shorts", "embed", "live") -> parts.getOrNull(1)
            else -> Regex("[?&]v=([\\w-]{11})").find(url)?.groupValues?.get(1)
        } ?: throw ResolveException("Unsupported YouTube link")
        val o = Net.json("https://www.youtube.com/oembed?format=json&url=${Net.enc("https://www.youtube.com/watch?v=$id")}")
        return videoTitle(o.optString("title"), o.optString("author_name"))
    }

    /** "Artist - Title (Official Video)" or a channel named after the artist. */
    private fun videoTitle(title: String, channel: String): Music.Track {
        val clean = title.replace(Regex("\\s*[(\\[](official|lyric|audio|video|visualizer|hd|4k|clip|mv)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+[–—]\\s+"), " - ").trim()
        if (" - " in clean) { val (a, t) = clean.split(" - ", limit = 2); return Music.Track(Song(t.trim(), a.trim())) }
        return Music.Track(Song(clean, channel.replace(Regex("\\s*-\\s*Topic$|VEVO$"), "").trim()))
    }

    private fun soundcloud(url: String): Music {
        val parts = URI(url).path.split('/').filter { it.isNotBlank() }
        val base = if (parts.size >= 2 && parts[1] in listOf("tracks", "albums", "popular-tracks", "sets", "reposts") && parts.size == 2)
            "https://soundcloud.com/${parts[0]}" else url.substringBefore('?')
        val o = Net.json("https://soundcloud.com/oembed?format=json&url=${Net.enc(base)}")
        val author = o.optString("author_name")
        if (parts.size <= 2 && base.count { it == '/' } == 3) return Music.Artist(author)
        val title = o.optString("title").removeSuffix(" by $author").trim()
        if (parts.getOrNull(1) == "sets") return Music.Album(title, author)
        return if (" - " in title) videoTitle(title, author) else Music.Track(Song(title, author))
    }

    private fun bandcamp(url: String): Music {
        val m = Net.meta(url)
        val t = m["og:title"].orEmpty()
        val path = URI(url).path
        val by = Regex("^(.+?),\\s+by\\s+(.+)$").find(t)
        return when {
            "/track/" in path && by != null -> Music.Track(Song(by.groupValues[1], by.groupValues[2]))
            "/album/" in path && by != null -> Music.Album(by.groupValues[1], by.groupValues[2])
            else -> Music.Artist(m["og:site_name"]?.ifBlank { null } ?: t)
        }
    }

    private fun shazam(url: String, around: String): Music {
        val t = Net.meta(url)["og:title"].orEmpty().replace(Regex(":\\s*Song Lyrics.*$|\\s*-\\s*Shazam$"), "").trim()
        if ("/artist/" in url && t.isNotBlank()) return Music.Artist(t)
        if (" - " in t) { val (s, a) = t.split(" - ", limit = 2); return Music.Track(Song(s, a)) }
        if (around.isNotBlank()) return fromText(around)
        throw ResolveException("Couldn't read that Shazam link")
    }

    private fun lastfm(url: String): Music {
        val p = java.net.URLDecoder.decode(URI(url).rawPath, "UTF-8").replace('+', ' ')
        val m = Regex("^/(?:\\w\\w/)?music/([^/]+)(?:/_/([^/]+)|/([^/+][^/]*))?/?$").find(p)
            ?: throw ResolveException("Unsupported Last.fm link")
        val (artist, track, album) = m.destructured
        return when {
            track.isNotBlank() -> Music.Track(Song(track, artist))
            album.isNotBlank() -> Music.Album(album, artist)
            else -> Music.Artist(artist)
        }
    }

    private fun amazon(url: String, around: String): Music {
        if ("/playlists/" in url) throw ResolveException("Amazon playlists need an Amazon login: share the songs or albums instead.")
        if (around.isNotBlank()) {
            val text = around.replace(Regex("^(check out|listen to)\\s+", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s+on Amazon Music[.!]*$", RegexOption.IGNORE_CASE), "")
            if ("/artists/" in url) return Music.Artist(text.trim(' ', '"'))
            val m = fromText(text)
            if ("/albums/" in url && "trackAsin" !in url && m is Music.Track) return Music.Album(m.song.title, m.song.artist)
            return m
        }
        Regex("/albums/([A-Z0-9]{10})").find(url)?.let {
            val r = mb("release?query=asin:${it.groupValues[1]}&limit=1").optJSONArray("releases")?.optJSONObject(0)
            if (r != null) return Music.Album(r.optString("title"), credit(r),
                r.optJSONObject("release-group")?.optString("id").orEmpty())
        }
        throw ResolveException("Amazon doesn't say what this link is without a login: share it from the Amazon Music app (it adds the title).")
    }

    private fun mb(path: String): JSONObject {
        repeat(4) { i ->
            try { return Net.json("https://musicbrainz.org/ws/2/$path${if ('?' in path) '&' else '?'}fmt=json",
                mapOf("User-Agent" to "RipStream/1.0 +https://github.com/VikouOff/rip-stream")) }
            catch (e: Net.HttpException) { if (e.code != 503 || i == 3) throw e; Thread.sleep(1500) }
        }
        error("unreachable")
    }

    private fun credit(o: JSONObject): String {
        val a = o.optJSONArray("artist-credit") ?: return ""
        return a.optJSONObject(0)?.optString("name").orEmpty()
    }

    private fun musicbrainz(url: String): Music {
        val m = Regex("musicbrainz\\.org/(recording|release|release-group|artist)/([0-9a-f-]{36})").find(url)
            ?: throw ResolveException("Unsupported MusicBrainz link")
        val (type, id) = m.destructured
        return when (type) {
            "artist" -> Music.Artist(mb("artist/$id").optString("name"), id)
            "release-group" -> mb("release-group/$id?inc=artist-credits").let { Music.Album(it.optString("title"), credit(it), id) }
            "release" -> mb("release/$id?inc=artist-credits+release-groups").let {
                Music.Album(it.optString("title"), credit(it), it.optJSONObject("release-group")?.optString("id").orEmpty())
            }
            else -> mb("recording/$id?inc=artist-credits+releases").let {
                Music.Track(Song(it.optString("title"), credit(it)))
            }
        }
    }

    private fun odesli(url: String): String {
        val html = Net.get(url)
        listOf("""https://www\.deezer\.com/(?:track|album|artist|playlist)/\d+""",
            """https://open\.spotify\.com/(?:track|album|artist|playlist)/\w+""",
            """https://tidal\.com/(?:browse/)?(?:track|album|artist)/\d+""").forEach { p ->
            Regex(p).find(html)?.let { return it.value }
        }
        throw ResolveException("Couldn't read that song.link page")
    }

    private fun generic(url: String, around: String): Music {
        val m = Net.meta(url)
        var t = (m["og:title"] ?: m["title"].orEmpty())
            .replace(Regex("\\s*(Lyrics\\s*)?\\|\\s*Genius Lyrics$|\\s+Lyrics$"), "")
            .replace(Regex("\\s*-\\s*Listen Free on Audiomack$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+(on|sur)\\s+(Apple\\s*Music|TIDAL|Amazon Music|Qobuz|Napster|YouTube Music)$", RegexOption.IGNORE_CASE), "")
            .trim()
        if (t.isBlank() && around.isNotBlank()) t = around
        if (t.isBlank()) throw ResolveException("No music found at this address. Try typing 'Artist - Title'.")
        val parts = URI(url).path.split('/').filter { it.isNotBlank() }
        if ("audiomack.com" in host(url) && parts.size == 1) return Music.Artist(t)
        return fromText(t)
    }

    // ------------------------------------------------------------------ helpers
    fun host(url: String) = runCatching { URI(url).host.lowercase().removePrefix("www.").removePrefix("m.") }.getOrDefault("")

    /** Lowercase, no accents, no "(Remastered)" etc., letters and digits only. */
    fun norm(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").lowercase()
        .replace(Regex("[(\\[][^)\\]]*(remaster|deluxe|edition|version|anniversary|expanded|bonus|mono|stereo|explicit)[^)\\]]*[)\\]]"), "")
        .replace("&", "and").replace(Regex("[^a-z0-9]"), "")

    private val VERSION = Regex("\\s*[(\\[][^)\\]]*(remaster|version|mono|stereo|edit|mix|live|feat|ft\\.)[^)\\]]*[)\\]]|\\s+-\\s+(\\d{4}\\s+)?remaster.*$", RegexOption.IGNORE_CASE)
    /** "Song (feat. X) - 2011 Remaster" → "Song" */
    fun cleanTitle(s: String): String = s.replace(VERSION, "")
        .replace(Regex("\\s*[(\\[]?\\b(feat\\.?|ft\\.|featuring)\\s[^)\\]]*[)\\]]?", RegexOption.IGNORE_CASE), "").trim()

    private val NOT_ORIGINAL =Regex("remix|live|karaoke|instrumental|acoustic|sped up|slowed|tribute|cover|made famous|in the style", RegexOption.IGNORE_CASE)

    /** The album a song is on, via Deezer's public search: the original album, not a remix/live/karaoke one. */
    fun albumOf(song: Song): Pair<String, String>? {
        if (song.album.isNotBlank()) return song.album to song.artist
        val title = song.title.replace(VERSION, "").trim().ifBlank { song.title }
        val queries = if (song.artist.isNotBlank()) listOf("artist:\"${song.artist}\" track:\"$title\"", "${song.artist} $title") else listOf(title)
        for (q in queries) {
            val d = runCatching { Net.json("https://api.deezer.com/search?limit=25&q=${Net.enc(q)}").optJSONArray("data") }.getOrNull() ?: continue
            val hits = (0 until d.length()).map { d.getJSONObject(it) }.filter {
                song.artist.isBlank() || norm(it.getJSONObject("artist").optString("name")).let { a -> a == norm(song.artist) || norm(song.artist).startsWith(a) || a.startsWith(norm(song.artist)) }
            }.filter { norm(it.optString("title").replace(VERSION, "")).let { t -> t == norm(title) || t.startsWith(norm(title)) } }
            if (hits.isEmpty()) continue
            fun score(h: JSONObject): Int {
                val album = h.getJSONObject("album").optString("title")
                var s = 0
                if (norm(album) != norm(h.optString("title"))) s += 2          // an album, not the song's own single
                if (NOT_ORIGINAL.containsMatchIn(album) && !NOT_ORIGINAL.containsMatchIn(song.title)) s -= 3
                return s
            }
            val pick = hits.maxByOrNull { score(it) }!!   // ties: Deezer's order (most popular first)
            return pick.getJSONObject("album").optString("title") to pick.getJSONObject("artist").optString("name")
        }
        return null
    }
}
