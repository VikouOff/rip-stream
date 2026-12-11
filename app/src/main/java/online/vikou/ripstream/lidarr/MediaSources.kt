package online.vikou.ripstream.lidarr

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Base64

/**
 * "Share any video, get the song": reads the song a video platform itself
 * attaches to a post (TikTok sound, YouTube Shorts "Music" section, Instagram /
 * Facebook reel audio). Same rules as the server's media_sources.py: no audio
 * recognition, no logins, never the video's own audio. Blocking: call from IO.
 */
object MediaSources {
    data class Result(
        val platform: String, val site: String, val kind: String,
        val found: Boolean = false, val artist: String = "", val title: String = "", val album: String = "",
        val isOriginal: Boolean = false, val via: String = "", val reason: String = "",
        /** TikTok's song card on an "original sound" post: the song's ids ("apple", "spotify"). */
        val card: Map<String, String> = emptyMap(),
    ) {
        /** "TikTok post" */
        val from get() = "$site $kind"
    }

    /** No song: finishes the share with [message], not as an error. */
    class NoSong(val result: Result) : Exception(result.reason)

    const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    /** What a desktop browser sends when it opens a page. Facebook and Instagram answer
     *  a bare User-Agent with an error page, but serve these normally. */
    private val NAV = mapOf(
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9", "Upgrade-Insecure-Requests" to "1",
        "Sec-Fetch-Mode" to "navigate", "Sec-Fetch-Site" to "none", "Sec-Fetch-Dest" to "document", "Sec-Fetch-User" to "?1",
    )
    private fun page(url: String, extra: Map<String, String> = emptyMap()) = Net.request(url, headers = NAV + extra, ua = DESKTOP_UA)

    private val HOSTS = listOf(
        "tiktok.com" to "tiktok", "instagram.com" to "instagram", "instagr.am" to "instagram",
        "facebook.com" to "facebook", "fb.watch" to "facebook", "fb.com" to "facebook",
        "snapchat.com" to "snapchat", "x.com" to "x", "twitter.com" to "x", "t.co" to "x",
        "fxtwitter.com" to "x", "vxtwitter.com" to "x", "reddit.com" to "reddit", "redd.it" to "reddit",
        "twitch.tv" to "twitch",
    )
    val SITES = mapOf(
        "tiktok" to ("TikTok" to "post"), "instagram" to ("Instagram" to "post"),
        "youtube" to ("YouTube" to "Short"), "facebook" to ("Facebook" to "reel"),
        "snapchat" to ("Snapchat" to "Spotlight"), "x" to ("X" to "post"),
        "reddit" to ("Reddit" to "post"), "twitch" to ("Twitch" to "clip"),
    )
    /** Platforms that never attach a song to a video in their public data. */
    val NO_SONG_DATA = setOf("snapchat", "x", "reddit", "twitch")

    private val SHORT_HOSTS = listOf("vm.tiktok.com", "vt.tiktok.com", "t.co", "redd.it", "fb.watch", "t.snapchat.com", "instagr.am")
    private val SHORT_PATHS = listOf("tiktok.com" to "/t/", "instagram.com" to "/share/", "facebook.com" to "/share/",
        "reddit.com" to "/s/", "snapchat.com" to "/t/")

    /** "original sound - user" and its translations: the post uses its own audio. */
    private val ORIGINAL = Regex(
        "^\\s*(?:" +
            "original\\s+(?:sound|audio)|son\\s+original|sonido\\s+original|audio\\s+original|" +
            "som\\s+original|[aá]udio\\s+original|suono\\s+originale|audio\\s+originale|" +
            "originalton|originalsound|original-?ton|оригинальный\\s+звук|оригінальний\\s+звук|" +
            "原聲|原声|オリジナル楽曲|オリジナル音源|오리지널\\s*사운드|orijinal\\s+ses|" +
            "d[źz]wi[ęe]k\\s+oryginalny|origineel\\s+geluid|suara\\s+asli|bunyi\\s+asal|" +
            "âm\\s+thanh\\s+gốc|الصوت\\s+الأصلي|เสียงต้นฉบับ|πρωτότυπος\\s+ήχος|" +
            "originální\\s+zvuk|eredeti\\s+hang|sunet\\s+original|alkuperäinen\\s+ääni|" +
            "originalljud|original\\s+lyd|originalni\\s+zvuk|मूल\\s+ध्वनि|" +
            "son\\s+d['’]origine|son\\s+originel)(?![\\p{L}\\p{N}])",
        RegexOption.IGNORE_CASE)
    private val ORIGINAL_END = Regex("[·•\\-–]\\s*original\\s+(?:audio|sound)\\s*$", RegexOption.IGNORE_CASE)

    fun isOriginal(title: String): Boolean = title.isNotBlank() && (ORIGINAL.containsMatchIn(title) || ORIGINAL_END.containsMatchIn(title))

    /** Platform key of a video link, or null if it isn't one we read. */
    fun platformOf(url: String): String? {
        val u = runCatching { URI(url) }.getOrNull() ?: return null
        val host = (u.host ?: return null).lowercase()
        val path = u.rawPath.orEmpty().ifBlank { "/" }
        val query = u.rawQuery.orEmpty()
        if (host.endsWith("youtube.com") && path.startsWith("/shorts/")) return "youtube"
        val key = HOSTS.firstOrNull { (h, _) -> host == h || host.endsWith(".$h") }?.second ?: return null
        val ok = when (key) {
            "facebook" -> host == "fb.watch" || Regex("/(reels?|share|watch|videos?|story\\.php|groups/[^/]+/permalink)\\b|^/[^/]+/videos/")
                .containsMatchIn(path + if (query.isNotEmpty()) "?$query" else "")
            "x" -> host == "t.co" || "/status/" in path
            "reddit" -> host == "redd.it" || host.startsWith("v.") || Regex("/comments/|/s/").containsMatchIn(path)
            "twitch" -> host.startsWith("clips.") || "/clip/" in path || "/videos/" in path
            "instagram" -> host == "instagr.am" || Regex("/(reels?|p|tv|share)/").containsMatchIn(path)
            else -> true
        }
        return if (ok) key else null
    }

    fun isShortLink(url: String): Boolean {
        val u = runCatching { URI(url) }.getOrNull() ?: return false
        val host = u.host?.lowercase() ?: return false
        if (host in SHORT_HOSTS) return true
        return SHORT_PATHS.any { (h, p) -> (host == h || host.endsWith(".$h")) && u.rawPath.orEmpty().startsWith(p) }
    }

    /** Follows share / short links to the real post. */
    fun expand(url: String): String {
        if (!isShortLink(url)) return url
        return runCatching {
            val (final, html) = page(url)
            if (final.trimEnd('/') != url.trimEnd('/')) return final
            (Regex("http-equiv=\"refresh\"[^>]+URL=([^\"]+)\"", RegexOption.IGNORE_CASE).find(html)
                ?: Regex("<link[^>]+rel=\"canonical\"[^>]+href=\"([^\"]+)\"").find(html)
                ?: Regex("<meta[^>]+property=\"og:url\"[^>]+content=\"([^\"]+)\"").find(html))
                ?.groupValues?.get(1)?.let { Net.unescape(it) } ?: final
        }.getOrDefault(url)
    }

    private fun result(platform: String, found: Boolean = false, title: String = "", artist: String = "",
                       album: String = "", original: Boolean = false, via: String = ""): Result {
        val (site, kind) = SITES[platform] ?: ("This site" to "post")
        return Result(platform, site, kind, found, artist.trim(), title.trim(), album.trim(), original, via)
    }

    private fun song(platform: String, title: String, artist: String, album: String = "", via: String = ""): Result? {
        if (title.isBlank()) return null
        if (isOriginal(title) || (artist.isNotBlank() && isOriginal(artist)))
            return result(platform, title = title, artist = artist, original = true, via = via)
        return result(platform, found = true, title = title, artist = artist, album = album, via = via)
    }

    // ------------------------------------------------------------------ TikTok
    fun parseTiktok(page: String): Result? {
        val raw = Regex("<script id=\"__UNIVERSAL_DATA_FOR_REHYDRATION__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL)
            .find(page)?.groupValues?.get(1) ?: return null
        val item = runCatching {
            JSONObject(raw).getJSONObject("__DEFAULT_SCOPE__").getJSONObject("webapp.video-detail")
                .getJSONObject("itemInfo").getJSONObject("itemStruct")
        }.getOrNull() ?: return null
        val music = item.optJSONObject("music") ?: JSONObject()
        val title = music.optString("title").trim()
        if (title.isEmpty()) return result("tiktok", via = "TikTok page")
        val artist = music.optString("authorName")
        if (music.optBoolean("original") || isOriginal(title))
            return result("tiktok", title = title, artist = artist, original = true, via = "TikTok page").copy(card = songCard(music))
        return song("tiktok", title, artist, music.optString("album"), "TikTok page")
    }

    /** The song card TikTok shows under a post whose "original sound" is really a released
     *  song (music.tt2dsp: its ids on Apple Music = platform 1 and Spotify = 3). */
    fun songCard(music: JSONObject): Map<String, String> {
        val out = linkedMapOf<String, String>()
        val infos = music.optJSONObject("tt2dsp")?.optJSONArray("tt_to_dsp_song_infos") ?: return out
        for (i in 0 until infos.length()) {
            val o = infos.optJSONObject(i) ?: continue
            val id = o.opt("SongId")?.toString()?.trim().orEmpty()
            val key = when (o.optInt("Platform")) { 1 -> "apple"; 3 -> "spotify"; else -> null }
            if (id.isNotEmpty() && key != null && key !in out) out[key] = id
        }
        return out
    }

    /** iTunes lookup (public, no key) -> (title, artist, album). */
    fun parseItunes(data: JSONObject): Triple<String, String, String>? {
        val rs = data.optJSONArray("results") ?: return null
        for (i in 0 until rs.length()) {
            val r = rs.optJSONObject(i) ?: continue
            val t = r.optString("trackName"); val a = r.optString("artistName")
            if (t.isNotBlank() && a.isNotBlank()) return Triple(t, a, r.optString("collectionName"))
        }
        return null
    }

    /** open.spotify.com/embed/track/<id> page data -> (title, artists, ""). */
    fun parseSpotifyEmbed(page: String): Triple<String, String, String>? {
        val raw = Regex("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL)
            .find(page)?.groupValues?.get(1) ?: return null
        val ent = runCatching {
            JSONObject(raw).getJSONObject("props").getJSONObject("pageProps").getJSONObject("state")
                .getJSONObject("data").getJSONObject("entity")
        }.getOrNull() ?: return null
        val title = ent.optString("name").ifBlank { ent.optString("title") }.trim()
        val arts = ent.optJSONArray("artists") ?: JSONArray()
        val artists = (0 until arts.length()).mapNotNull { arts.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }.joinToString(", ")
        return if (title.isNotEmpty() && artists.isNotEmpty()) Triple(title, artists, "") else null
    }

    /** Title and artist for a song card: Apple's iTunes lookup, then Spotify's embed page. */
    private fun fromSongCard(card: Map<String, String>): Result? {
        card["apple"]?.let { id ->
            runCatching { parseItunes(JSONObject(Net.request("https://itunes.apple.com/lookup?id=$id&entity=song").second)) }.getOrNull()
                ?.let { (t, a, al) -> return song("tiktok", t, a, al, "TikTok song card") }
        }
        card["spotify"]?.let { id ->
            runCatching { parseSpotifyEmbed(page("https://open.spotify.com/embed/track/$id").second) }.getOrNull()
                ?.let { (t, a, al) -> return song("tiktok", t, a, al, "TikTok song card") }
        }
        return null
    }

    /** TikTok now and then serves a page without the post data: one retry. An "original
     *  sound" that TikTok itself recognised as a released song gets that song. */
    private fun tiktok(url: String) = (1..2).firstNotNullOfOrNull { runCatching { parseTiktok(page(url).second) }.getOrNull() }
        ?.let { r -> if (!r.found && r.card.isNotEmpty()) fromSongCard(r.card) ?: r else r }

    // ------------------------------------------------------------------ YouTube Shorts
    private fun walk(o: Any?, key: String, out: MutableList<Any> = mutableListOf()): List<Any> {
        when (o) {
            is JSONObject -> o.keys().forEach { k -> val v = o.get(k); if (k == key) out += v; walk(v, key, out) }
            is JSONArray -> for (i in 0 until o.length()) walk(o.get(i), key, out)
        }
        return out
    }

    private fun text(v: Any?): String = when (v) {
        is JSONObject -> v.optString("content").ifBlank { v.optString("simpleText") }.ifBlank {
            v.optJSONArray("runs")?.let { r -> (0 until r.length()).joinToString("") { r.getJSONObject(it).optString("text") } }.orEmpty()
        }
        is String -> v
        else -> ""
    }

    fun parseYoutube(page: String): Result? {
        val raw = Regex("var ytInitialData\\s*=\\s*(\\{.*?\\});\\s*</script>", RegexOption.DOT_MATCHES_ALL).find(page)?.groupValues?.get(1)
            ?: return null
        val data = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        for (vm in walk(data, "videoAttributeViewModel")) {
            if (vm !is JSONObject) continue
            song("youtube", text(vm.opt("title")), text(vm.opt("subtitle")), text(vm.opt("secondarySubtitle")), "YouTube page")?.let { return it }
        }
        return result("youtube", via = "YouTube page")
    }

    private fun youtube(url: String): Result? {
        val id = Regex("/shorts/([\\w-]{6,})").find(url)?.groupValues?.get(1)
        val target = if (id != null) "https://www.youtube.com/watch?v=$id" else url
        // one retry: YouTube now and then answers without the page data
        return (1..2).firstNotNullOfOrNull { runCatching { parseYoutube(page(target, mapOf("Cookie" to "CONSENT=YES+1; SOCS=CAI")).second) }.getOrNull() }
    }

    // ------------------------------------------------------------------ Instagram
    private const val IG_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private const val IG_APP_ID = "936619743392459"
    private const val IG_DOC_ID = "27130156389949648"
    private const val IG_QUERY = "PolarisLoggedOutDesktopWWWPostRootContentQuery"

    fun instagramPk(shortcode: String): java.math.BigInteger =
        shortcode.take(11).fold(java.math.BigInteger.ZERO) { n, c -> n.multiply(64.toBigInteger()).add(IG_ALPHABET.indexOf(c).toBigInteger()) }

    fun parseInstagram(data: JSONObject): Result? {
        val media = data.optJSONObject("data")?.optJSONObject("xig_polaris_media") ?: return null
        walk(media, "music_asset_info").filterIsInstance<JSONObject>().firstOrNull { it.optString("title").isNotBlank() }?.let {
            return song("instagram", it.optString("title"), it.optString("display_artist"), via = "Instagram")
        }
        walk(media, "original_sound_info").filterIsInstance<JSONObject>().firstOrNull { it.length() > 0 }?.let {
            return result("instagram", title = it.optString("original_audio_title").ifBlank { "Original audio" },
                artist = it.optJSONObject("ig_artist")?.optString("username").orEmpty(), original = true, via = "Instagram")
        }
        return result("instagram", via = "Instagram")
    }

    private fun instagram(url: String): Result? = runCatching {
        val code = Regex("instagram\\.com/(?:[\\w.]+/)?(?:reels?|p|tv)/([\\w-]+)").find(url)?.groupValues?.get(1) ?: return null
        val cookies = mutableMapOf<String, String>()
        fun open(u: String, headers: Map<String, String>): HttpURLConnection = (URL(u).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000; readTimeout = 25_000
            setRequestProperty("User-Agent", DESKTOP_UA)
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (cookies.isNotEmpty()) setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
        }
        fun keep(c: HttpURLConnection) = c.headerFields.filterKeys { it.equals("Set-Cookie", true) }.values.flatten()
            .forEach { v -> v.substringBefore(';').split('=', limit = 2).takeIf { it.size == 2 }?.let { cookies[it[0]] = it[1] } }
        val home = open("https://www.instagram.com/", NAV)
        val html = try { keep(home); home.inputStream.bufferedReader().use { it.readText() } } finally { home.disconnect() }
        val lsd = Regex("\\[\"LSD\",\\[\\],\\{\"token\":\"([^\"]+)\"").find(html)?.groupValues?.get(1) ?: return null
        val form = mapOf("lsd" to lsd, "fb_api_caller_class" to "RelayModern", "fb_api_req_friendly_name" to IG_QUERY,
            "server_timestamps" to "true", "variables" to JSONObject().put("media_id", instagramPk(code).toString()).toString(),
            "doc_id" to IG_DOC_ID).entries.joinToString("&") { "${it.key}=${Net.enc(it.value)}" }
        val c = open("https://www.instagram.com/api/graphql", mapOf(
            "Accept" to "*/*", "Accept-Language" to "en-US,en;q=0.9", "Content-Type" to "application/x-www-form-urlencoded",
            "X-IG-App-ID" to IG_APP_ID, "X-FB-LSD" to lsd, "X-FB-Friendly-Name" to IG_QUERY,
            "X-CSRFToken" to cookies["csrftoken"].orEmpty(), "X-Requested-With" to "XMLHttpRequest",
            "Referer" to url, "Origin" to "https://www.instagram.com",
            "Sec-Fetch-Mode" to "cors", "Sec-Fetch-Site" to "same-origin", "Sec-Fetch-Dest" to "empty"))
        try {
            c.requestMethod = "POST"; c.doOutput = true
            c.outputStream.use { it.write(form.toByteArray()) }
            if (c.responseCode != 200) return null
            parseInstagram(JSONObject(c.inputStream.bufferedReader().use { it.readText() }))
        } finally { c.disconnect() }
    }.getOrNull()

    // ------------------------------------------------------------------ Facebook
    private val FB_TRACK = Regex(
        "\"soundtrack_info\":(null|\\{[^{}]*\\}),\"track_title\":(null|\"(?:[^\"\\\\]|\\\\.)*\")" +
            ".{0,2500}?\"id\":\"([A-Za-z0-9+/=]{16,})\"", RegexOption.DOT_MATCHES_ALL)

    fun facebookVideoId(url: String): String? =
        (Regex("/(?:reels?|videos)/(?:[^/?]+/)?(\\d{6,})").find(url) ?: Regex("[?&](?:v|story_fbid)=(\\d{6,})").find(url))?.groupValues?.get(1)

    fun parseFacebook(page: String, videoId: String?): Result? {
        var hit: Pair<String, String>? = null
        for (m in FB_TRACK.findAll(page)) {
            val owner = runCatching { String(Base64.getDecoder().decode(m.groupValues[3].trimEnd('=').let { it + "=".repeat((4 - it.length % 4) % 4) })) }.getOrDefault("")
            if (hit == null) hit = m.groupValues[1] to m.groupValues[2]
            if (videoId != null && owner.endsWith(videoId)) { hit = m.groupValues[1] to m.groupValues[2]; break }
        }
        val (infoRaw, trackRaw) = hit ?: return null
        val info = if (infoRaw == "null") null else JSONObject(infoRaw)
        val track = if (trackRaw == "null") "" else JSONArray("[$trackRaw]").getString(0)
        if (info == null || track.isBlank()) return result("facebook", via = "Facebook page")
        val (artist, title) = if (" · " in track) track.split(" · ", limit = 2).let { it[0] to it[1] } else "" to track
        if (info.optString("type") != "LIBRARY_MUSIC" || isOriginal(title) || isOriginal(track))
            return result("facebook", title = title, artist = artist, original = true, via = "Facebook page")
        return song("facebook", title, artist, via = "Facebook page")
    }

    private fun facebook(url: String): Result? = runCatching {
        val (final, html) = page(url)
        val vid = facebookVideoId(final) ?: facebookVideoId(url)
        var res = parseFacebook(html, vid)
        if (res == null && vid != null && "/reel/" !in final)
            res = runCatching { parseFacebook(page("https://www.facebook.com/reel/$vid").second, vid) }.getOrNull()
        if (res == null && vid != null) res = result("facebook", via = "Facebook page")
        res
    }.getOrNull()

    // ------------------------------------------------------------------ main
    fun noSongReason(r: Result): String {
        if (r.isOriginal) {
            val name = if (r.artist.isBlank() || r.title.lowercase().contains(r.artist.lowercase())) r.title else "${r.title} - ${r.artist}"
            val what = if (r.platform == "instagram" || r.platform == "facebook") "original audio" else "an original sound"
            return "This ${r.site} ${r.kind} uses $what, no song to download" + if (name.isNotBlank()) " ($name)" else ""
        }
        if (r.platform in NO_SONG_DATA) return "${r.site} doesn't say which song is in this video, so there's no song to download"
        if (r.via.isNotBlank()) return "This ${r.site} ${r.kind} doesn't say which song it uses"
        return "Couldn't read the song from this ${r.site} ${r.kind}: it may be private or deleted, or ${r.site} didn't answer. Try again later"
    }

    /** The song attached to a video post (found = false + reason when there is none). */
    fun findSong(input: String): Result {
        val url = expand(input)
        val platform = platformOf(url) ?: platformOf(input) ?: "other"
        var r = when (platform) {
            "tiktok" -> tiktok(url)
            "youtube" -> youtube(url)
            "instagram" -> instagram(url)
            "facebook" -> facebook(url)
            else -> null
        } ?: result(platform)
        if (platform == "instagram" || platform == "facebook")
            r = r.copy(kind = if (Regex("/reels?/|/share/r/").containsMatchIn(url)) "reel" else if (platform == "facebook") "video" else "post")
        return if (r.found) r else r.copy(reason = noSongReason(r))
    }

    fun describe(r: Result) = "Song from ${r.from}: " + if (r.artist.isNotBlank()) "${r.artist} - ${r.title}" else r.title
}
