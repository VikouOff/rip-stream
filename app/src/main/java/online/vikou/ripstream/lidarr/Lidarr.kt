package online.vikou.ripstream.lidarr

import org.json.JSONArray
import org.json.JSONObject

data class LidarrConfig(
    val url: String,
    val apiKey: String,
    val rootFolder: String = "",
    val qualityProfile: Int = 0,
    val metadataProfile: Int = 0,
    /** What to monitor when a whole artist is shared: all | latest | future | none */
    val artistMonitor: String = "all",
)

data class Choice(val id: Int, val name: String)
data class RootFolder(val path: String, val freeBytes: Long)

/** What Lidarr says about an album or artist we added. */
data class Progress(val done: Int, val total: Int, val complete: Boolean, val downloading: String?)

/** Lidarr API v1 (Lidarr 1.x – 3.x). Blocking: call from IO. */
class Lidarr(private val cfg: LidarrConfig) {

    /** Lidarr's metadata server (api.lidarr.audio) has hiccups: lookups are retried. */
    private fun call(method: String, path: String, body: Any? = null): String {
        val tries = if (method == "GET") 4 else 1
        repeat(tries) { i ->
            try {
                return Net.request(cfg.url.trim().trimEnd('/') + "/api/v1" + path, method, body?.toString(),
                    mapOf("X-Api-Key" to cfg.apiKey.trim(), "Accept" to "application/json")).second
            } catch (e: Net.HttpException) {
                if (e.code < 500 || i == tries - 1) throw e
                Thread.sleep(2_000L * (i + 1))
            }
        }
        error("unreachable")
    }

    private fun arr(s: String) = JSONArray(s).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

    fun status(): JSONObject = JSONObject(call("GET", "/system/status"))
    fun rootFolders() = arr(call("GET", "/rootfolder")).map { RootFolder(it.optString("path"), it.optLong("freeSpace")) }
    fun qualityProfiles() = arr(call("GET", "/qualityprofile")).map { Choice(it.getInt("id"), it.optString("name")) }
    fun metadataProfiles() = arr(call("GET", "/metadataprofile")).map { Choice(it.getInt("id"), it.optString("name")) }

    // ------------------------------------------------------------------ find
    private fun firstArtist(s: String) = s.split(Regex(",|\\s+&\\s+|\\s+(feat\\.?|ft\\.?|featuring|x|and)\\s+", RegexOption.IGNORE_CASE))[0].trim()

    private fun sameArtist(a: String, wanted: String): Boolean {
        val x = LinkResolver.norm(a); val w = LinkResolver.norm(firstArtist(wanted))
        return w.isEmpty() || x == w || (w.length >= 4 && (x.startsWith(w) || w.startsWith(x)))
    }

    /** Best album in Lidarr's catalogue (MusicBrainz) for this title + artist, or null. */
    fun findAlbum(title: String, artist: String, mbid: String = ""): JSONObject? {
        if (mbid.isNotBlank()) arr(call("GET", "/album/lookup?term=${Net.enc("lidarr:$mbid")}")).firstOrNull()?.let { return it }
        val w = LinkResolver.norm(title)
        fun score(c: JSONObject): Double {
            if (!sameArtist(c.optJSONObject("artist")?.optString("artistName").orEmpty(), artist)) return -1.0
            val t = LinkResolver.norm(c.optString("title"))
            var s = when {
                t == w -> 3.0
                t.startsWith(w) || w.startsWith(t) -> 2.0
                w.length >= 4 && (t.contains(w) || w.contains(t)) -> 1.5
                else -> 0.0
            }
            if (c.optString("albumType") == "Album") s += 0.3
            val secondary = c.optJSONArray("secondaryTypes")?.length() ?: 0
            if (secondary > 0 && !Regex("live|remix|compilation|soundtrack", RegexOption.IGNORE_CASE).containsMatchIn(title)) s -= 0.5
            return s
        }
        for (term in listOf("${firstArtist(artist)} $title", title)) {
            val best = arr(call("GET", "/album/lookup?term=${Net.enc(term)}")).maxByOrNull { score(it) }
            if (best != null && score(best) >= 1.5) return best
        }
        // Fallback: MusicBrainz search, then Lidarr by MusicBrainz id.
        val q = "releasegroup:\"${title.replace("\"", "")}\" AND artist:\"${firstArtist(artist).replace("\"", "")}\""
        val rg = runCatching {
            Net.json("https://musicbrainz.org/ws/2/release-group?fmt=json&limit=1&query=${Net.enc(q)}",
                mapOf("User-Agent" to "RipStream/1.0 +https://github.com/VikouOff/rip-stream"))
                .optJSONArray("release-groups")?.optJSONObject(0)
        }.getOrNull()
        if (rg != null && rg.optInt("score") >= 90)
            return arr(call("GET", "/album/lookup?term=${Net.enc("lidarr:" + rg.getString("id"))}")).firstOrNull()
        return null
    }

    fun findArtist(name: String, mbid: String = ""): JSONObject? {
        val list = arr(call("GET", "/artist/lookup?term=${Net.enc(if (mbid.isNotBlank()) "lidarr:$mbid" else name)}"))
        if (mbid.isNotBlank()) return list.firstOrNull()
        return list.firstOrNull { LinkResolver.norm(it.optString("artistName")) == LinkResolver.norm(name) }
            ?: list.firstOrNull { sameArtist(it.optString("artistName"), name) }
    }

    // ------------------------------------------------------------------ add
    private fun search(name: String, ids: Pair<String, Any>) {
        call("POST", "/command", JSONObject().put("name", name).put(ids.first, ids.second))
    }

    private fun monitorArtist(id: Int) {
        val a = JSONObject(call("GET", "/artist/$id"))
        if (!a.optBoolean("monitored")) call("PUT", "/artist/$id", a.put("monitored", true))
    }

    /** Adds (or re-monitors) an album and starts a search. Returns its Lidarr id. */
    fun addAlbum(found: JSONObject): Int {
        var id = found.optInt("id")
        if (id <= 0) {
            val artist = found.getJSONObject("artist")
            if (artist.optInt("id") <= 0) {
                artist.put("qualityProfileId", cfg.qualityProfile).put("metadataProfileId", cfg.metadataProfile)
                    .put("rootFolderPath", cfg.rootFolder).put("monitored", true).put("monitorNewItems", "none")
                    .put("addOptions", JSONObject().put("monitor", "none")
                        .put("albumsToMonitor", JSONArray().put(found.getString("foreignAlbumId")))
                        .put("searchForMissingAlbums", false))
            }
            found.put("monitored", true).put("addOptions", JSONObject().put("searchForNewAlbum", true))
            id = JSONObject(call("POST", "/album", found)).getInt("id")
            // Lidarr refreshes the new artist in the background; wait for it before searching.
            val until = System.currentTimeMillis() + 90_000
            while (System.currentTimeMillis() < until) {
                Thread.sleep(3_000)
                val busy = arr(call("GET", "/command")).any {
                    it.optString("name") == "RefreshArtist" && it.optString("status") in listOf("queued", "started")
                }
                if (!busy) break
            }
        }
        val album = runCatching { JSONObject(call("GET", "/album/$id")) }.getOrNull()
            ?: arr(call("GET", "/album?foreignAlbumId=${found.getString("foreignAlbumId")}")).first().also { id = it.getInt("id") }
        if (!album.optBoolean("monitored"))
            call("PUT", "/album/monitor", JSONObject().put("albumIds", JSONArray().put(id)).put("monitored", true))
        monitorArtist(album.optInt("artistId"))
        search("AlbumSearch", "albumIds" to JSONArray().put(id))
        return id
    }

    /** Adds (or re-monitors) an artist with the chosen monitoring and starts a search. */
    fun addArtist(found: JSONObject): Int {
        val existing = found.optInt("id")
        if (existing > 0) {
            monitorArtist(existing)
            if (cfg.artistMonitor != "none") search("ArtistSearch", "artistId" to existing)
            return existing
        }
        found.put("qualityProfileId", cfg.qualityProfile).put("metadataProfileId", cfg.metadataProfile)
            .put("rootFolderPath", cfg.rootFolder).put("monitored", true)
            .put("monitorNewItems", if (cfg.artistMonitor == "none") "none" else "all")
            .put("addOptions", JSONObject().put("monitor", cfg.artistMonitor)
                .put("searchForMissingAlbums", cfg.artistMonitor != "none"))
        return JSONObject(call("POST", "/artist", found)).getInt("id")
    }

    // ------------------------------------------------------------------ progress
    private fun stats(o: JSONObject) = o.optJSONObject("statistics") ?: JSONObject()

    fun progress(albumIds: List<Int>, artistId: Int): Progress {
        val queue = runCatching {
            arr(JSONObject(call("GET", "/queue?pageSize=200&includeAlbum=true")).getJSONArray("records").toString())
        }.getOrDefault(emptyList())
        if (artistId > 0) {
            val s = stats(JSONObject(call("GET", "/artist/$artistId")))
            val q = queue.filter { it.optInt("artistId") == artistId }
            val total = s.optInt("trackCount")
            return Progress(s.optInt("trackFileCount"), total, total > 0 && s.optInt("trackFileCount") >= total && q.isEmpty(),
                q.firstOrNull()?.let(::queueText))
        }
        var done = 0; var total = 0; var allDone = albumIds.isNotEmpty()
        for (id in albumIds) {
            val s = stats(runCatching { JSONObject(call("GET", "/album/$id")) }.getOrDefault(JSONObject()))
            done += s.optInt("trackFileCount"); total += s.optInt("trackCount")
            if (s.optInt("trackCount") == 0 || s.optInt("trackFileCount") < s.optInt("trackCount")) allDone = false
        }
        val q = queue.filter { it.optInt("albumId") in albumIds }
        return Progress(done, total, allDone && q.isEmpty(), q.firstOrNull()?.let(::queueText))
    }

    private fun queueText(r: JSONObject): String {
        val size = r.optDouble("size"); val left = r.optDouble("sizeleft")
        val pct = if (size > 0) " ${(100 * (size - left) / size).toInt()}%" else ""
        val title = r.optJSONObject("album")?.optString("title") ?: r.optString("title")
        return when (r.optString("trackedDownloadState")) {
            "importPending", "importing" -> "Importing $title"
            else -> "Downloading $title$pct"
        }
    }

    fun freeBytes(): Long? = runCatching {
        rootFolders().firstOrNull { it.path.trimEnd('/') == cfg.rootFolder.trimEnd('/') }?.freeBytes
            ?: rootFolders().firstOrNull()?.freeBytes
    }.getOrNull()

    /** Lidarr's page for an album / artist, for "Open in Lidarr". */
    fun webUrl(albumForeignId: String? = null, artistForeignId: String? = null): String {
        val base = cfg.url.trim().trimEnd('/')
        return when {
            albumForeignId != null -> "$base/album/$albumForeignId"
            artistForeignId != null -> "$base/artist/$artistForeignId"
            else -> base
        }
    }
}
