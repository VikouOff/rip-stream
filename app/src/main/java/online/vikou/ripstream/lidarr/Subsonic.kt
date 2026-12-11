package online.vikou.ripstream.lidarr

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Lidarr has no playlists, so in Lidarr mode the app builds shared playlists on
 * the music server that plays Lidarr's folder, through the Subsonic API
 * (Navidrome, Gonic, Airsonic, Ampache…). Blocking: call from Dispatchers.IO.
 */
class Subsonic(url: String, private val user: String, private val password: String) {
    private val base = url.trim().trimEnd('/').let { if ("://" in it) it else "http://$it" }

    class SubsonicException(val code: Int, message: String) : java.io.IOException(message)

    private fun auth(): String {
        val salt = ByteArray(6).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val token = MessageDigest.getInstance("MD5").digest((password + salt).toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "u=${Net.enc(user)}&t=$token&s=$salt&v=1.16.1&c=RipStream&f=json"
    }

    private fun call(method: String, params: List<Pair<String, String>> = emptyList()): JSONObject {
        val q = params.joinToString("") { "&${it.first}=${Net.enc(it.second)}" }
        val body = Net.get("$base/rest/$method?${auth()}$q")
        val r = runCatching { JSONObject(body).getJSONObject("subsonic-response") }
            .getOrElse { throw SubsonicException(0, "Not a Subsonic/Navidrome server at this address") }
        if (r.optString("status") != "ok") {
            val e = r.optJSONObject("error")
            throw SubsonicException(e?.optInt("code") ?: 0, e?.optString("message")?.ifBlank { null } ?: "Request failed")
        }
        return r
    }

    /** Checks the address and login; returns the server name (Navidrome, gonic…). */
    fun ping(): String {
        val r = call("ping")
        return r.optString("type").ifBlank { "Subsonic" }.replaceFirstChar { it.uppercase() }
    }

    /** Asks the server to look for new files (needs an admin login on Navidrome; ignored otherwise). */
    fun startScan() { runCatching { call("startScan") } }

    /** The library's id for this song, or null. Prefers the album Lidarr was asked for. */
    fun find(song: Song): String? {
        val title = LinkResolver.cleanTitle(song.title)
        val nt = LinkResolver.norm(title)
        val na = LinkResolver.norm(song.artist)
        val nal = LinkResolver.norm(song.album)
        if (nt.isEmpty()) return null
        var best: Pair<Int, String>? = null
        for (query in listOf(title, "${song.artist} $title").distinct()) {
            val hits = runCatching {
                call("search3", listOf("query" to query, "songCount" to "40", "artistCount" to "0", "albumCount" to "0"))
                    .optJSONObject("searchResult3")?.optJSONArray("song")
            }.getOrNull() ?: JSONArray()
            for (i in 0 until hits.length()) {
                val h = hits.getJSONObject(i)
                val ht = LinkResolver.norm(LinkResolver.cleanTitle(h.optString("title")))
                val ha = LinkResolver.norm(h.optString("artist")) + "|" + LinkResolver.norm(h.optString("albumArtist")) +
                    "|" + LinkResolver.norm(h.optString("displayArtist"))
                val titleOk = ht == nt || (nt.length >= 4 && (ht.startsWith(nt) || nt.startsWith(ht)) && ht.length >= 4)
                val artistOk = na.isEmpty() || na in ha || ha.split("|").any { it.isNotEmpty() && it in na }
                if (!titleOk || !artistOk) continue
                var score = if (ht == nt) 10 else 5
                if (nal.isNotEmpty() && LinkResolver.norm(h.optString("album")) == nal) score += 5
                if (best == null || score > best.first) best = score to h.getString("id")
            }
            if ((best?.first ?: 0) >= 10) break
        }
        return best?.second
    }

    /** Creates the playlist, or replaces the songs of the existing one (same order). Returns its id. */
    fun savePlaylist(name: String, playlistId: String, songIds: List<String>, public: Boolean): String {
        val first = songIds.take(BATCH)
        val existing = playlistId.isNotBlank() && runCatching { call("getPlaylist", listOf("id" to playlistId)) }.isSuccess
        val r = call("createPlaylist",
            (if (existing) listOf("playlistId" to playlistId) else listOf("name" to name)) + first.map { "songId" to it })
        val id = r.optJSONObject("playlist")?.optString("id")?.ifBlank { null }
            ?: if (existing) playlistId else findPlaylist(name) ?: throw SubsonicException(0, "Playlist wasn't created")
        songIds.drop(BATCH).chunked(BATCH).forEach { chunk ->
            call("updatePlaylist", listOf("playlistId" to id) + chunk.map { "songIdToAdd" to it })
        }
        runCatching { call("updatePlaylist", listOf("playlistId" to id, "public" to public.toString())) }
        return id
    }

    /** Song ids of a playlist, in order. */
    fun playlistSongs(id: String): List<String> {
        val a = call("getPlaylist", listOf("id" to id)).optJSONObject("playlist")?.optJSONArray("entry") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it).optString("id") }
    }

    private fun findPlaylist(name: String): String? {
        val a = call("getPlaylists").optJSONObject("playlists")?.optJSONArray("playlist") ?: return null
        return (0 until a.length()).map { a.getJSONObject(it) }.lastOrNull { it.optString("name") == name }?.optString("id")
    }

    companion object { private const val BATCH = 120 }
}
