package online.vikou.ripstream.lidarr

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import online.vikou.ripstream.Job
import online.vikou.ripstream.LogLine
import online.vikou.ripstream.Prefs
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Lidarr mode has no Rip Stream server keeping a job list, so the phone keeps
 * one: each share = one entry, with the Lidarr album / artist ids it added.
 * status: queued (being added) · running (downloading) · wanted (added, Lidarr
 * waits for a release) · done · failed
 */
data class LJob(
    val id: String = UUID.randomUUID().toString().take(12),
    val input: String,
    val kind: String = "",
    val title: String = "",
    val status: String = "queued",
    val albumIds: List<Int> = emptyList(),
    val artistId: Int = 0,
    val done: Int = 0,
    val total: Int = 0,
    val current: String = "",
    val summary: String = "",
    val error: String = "",
    val missing: List<String> = emptyList(),
    val created: Double = System.currentTimeMillis() / 1000.0,
    val notified: Boolean = false,
    /** Playlist shares: the songs (in order), their ids on the playlist server ("" = not there yet). */
    val songs: List<Song> = emptyList(),
    val songIds: List<String> = emptyList(),
    val playlistId: String = "",
    val plDone: Int = -1,          // Lidarr's track count at the last playlist sync
    val plSynced: Double = 0.0,
    val plError: String = "",
    val doneAt: Double = 0.0,      // last time Lidarr brought new tracks
    val site: String = "",         // shared videos: where the song came from ("TikTok post")
) {
    val plCount get() = songIds.count { it.isNotEmpty() }

    val pending get() = status in listOf("queued", "running", "wanted")

    fun toJson(): JSONObject = JSONObject().put("id", id).put("input", input).put("kind", kind).put("title", title)
        .put("status", status).put("albumIds", JSONArray(albumIds)).put("artistId", artistId).put("done", done)
        .put("total", total).put("current", current).put("summary", summary).put("error", error)
        .put("missing", JSONArray(missing)).put("created", created).put("notified", notified)
        .put("songs", JSONArray(songs.map { JSONObject().put("t", it.title).put("a", it.artist).put("al", it.album) }))
        .put("songIds", JSONArray(songIds)).put("playlistId", playlistId).put("plDone", plDone)
        .put("plSynced", plSynced).put("plError", plError).put("doneAt", doneAt).put("site", site)

    /** Same shape as a server job, so the Home / Queue screens show both. */
    fun toJob(): Job {
        val log = mutableListOf<LogLine>()
        if (current.isNotBlank()) log += LogLine("info", current)
        if (summary.isNotBlank()) log += LogLine("info", summary)
        if (error.isNotBlank()) log += LogLine("error", error)
        if (missing.isNotEmpty()) { log += LogLine("info", "No match tracks:"); missing.forEach { log += LogLine("info", "- $it") } }
        val pl = when {
            songs.isEmpty() -> ""
            plError.isNotBlank() -> "Playlist: $plError"
            playlistId.isNotBlank() -> "Playlist: $plCount of ${songs.size} songs" + if (plCount < songs.size) " so far" else ""
            plSynced > 0 -> "Playlist: none of the songs are on your music server yet"
            else -> "To also get the playlist: Settings → Playlists"
        }
        return Job(id, input, if (status == "wanted") "wanted" else status, kind, title, total, done, current,
            listOf(summary, pl).filter { it.isNotBlank() }.joinToString("\n"), "", error, log, created, false, "lidarr", site)
    }

    companion object {
        fun from(o: JSONObject): LJob {
            fun ints(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getInt(it) }
            fun strs(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
            return LJob(o.getString("id"), o.optString("input"), o.optString("kind"), o.optString("title"),
                o.optString("status"), ints(o.optJSONArray("albumIds")), o.optInt("artistId"), o.optInt("done"),
                o.optInt("total"), o.optString("current"), o.optString("summary"), o.optString("error"),
                strs(o.optJSONArray("missing")), o.optDouble("created"), o.optBoolean("notified"),
                o.optJSONArray("songs").let { a -> (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }
                    .map { Song(it.optString("t"), it.optString("a"), it.optString("al")) } },
                strs(o.optJSONArray("songIds")), o.optString("playlistId"), o.optInt("plDone", -1),
                o.optDouble("plSynced", 0.0), o.optString("plError"), o.optDouble("doneAt", 0.0), o.optString("site"))
        }
    }
}

object LidarrJobs {
    private fun sp(c: Context) = c.getSharedPreferences("lidarr_jobs", Context.MODE_PRIVATE)

    @Synchronized fun all(c: Context): List<LJob> = runCatching {
        JSONArray(sp(c).getString("jobs", "[]")).let { a -> (0 until a.length()).map { LJob.from(a.getJSONObject(it)) } }
    }.getOrDefault(emptyList()).sortedByDescending { it.created }

    @Synchronized fun save(c: Context, job: LJob) {
        val list = all(c).filter { it.id != job.id } + job
        sp(c).edit().putString("jobs", JSONArray(list.sortedByDescending { it.created }.take(100).map { it.toJson() }).toString()).apply()
    }

    @Synchronized fun remove(c: Context, id: String) {
        sp(c).edit().putString("jobs", JSONArray(all(c).filter { it.id != id }.map { it.toJson() }).toString()).apply()
    }

    fun get(c: Context, id: String) = all(c).firstOrNull { it.id == id }

    fun clear(c: Context) = sp(c).edit().remove("jobs").apply()

    /** Shared link → Lidarr. Updates the stored job as it goes; returns the final state. */
    fun add(c: Context, lidarr: Lidarr, start: LJob, onUpdate: (LJob) -> Unit = {}): LJob {
        var job = start
        fun set(j: LJob) { job = j; save(c, j); onUpdate(j) }
        try {
            set(job.copy(current = "Reading the link…"))
            val music = LinkResolver.resolve(job.input)
            val site = (music as? Music.Track)?.from.orEmpty()
            set(job.copy(kind = music.kind, title = music.label, site = site, current = "Looking it up in Lidarr…"))
            when (music) {
                is Music.Artist -> {
                    val a = lidarr.findArtist(music.name, music.mbid)
                        ?: throw ResolveException("${music.name} isn't in Lidarr's catalogue (MusicBrainz)")
                    val id = lidarr.addArtist(a)
                    set(job.copy(title = a.optString("artistName"), artistId = id, status = "wanted",
                        current = "", summary = "Artist added to Lidarr"))
                }
                is Music.Album -> {
                    val al = lidarr.findAlbum(music.title, music.artist, music.mbid)
                        ?: throw ResolveException("“${music.title}” by ${music.artist} isn't in Lidarr's catalogue (MusicBrainz)")
                    set(job.copy(title = albumLabel(al), current = "Adding the album…"))
                    val id = lidarr.addAlbum(al)
                    set(job.copy(albumIds = listOf(id), status = "wanted", current = "", summary = "Album added to Lidarr"))
                }
                is Music.Track -> {
                    val (album, artist) = LinkResolver.albumOf(music.song)
                        ?: throw ResolveException("Couldn't find which album “${music.song.title}” is on")
                    val al = lidarr.findAlbum(album, artist)
                        ?: throw ResolveException("The album “$album” by $artist isn't in Lidarr's catalogue (MusicBrainz)")
                    // A song from a video keeps its name: the queue shows "Espresso by Sabrina Carpenter · TikTok post".
                    set(job.copy(title = if (music.from.isNotBlank()) music.label else albumLabel(al), kind = "album",
                        current = "Adding the album with “${music.song.title}”…"))
                    val id = lidarr.addAlbum(al)
                    set(job.copy(albumIds = listOf(id), status = "wanted", current = "",
                        summary = "Lidarr downloads whole albums: added the one with “${music.song.title}”"))
                }
                is Music.Playlist -> {
                    val albums = linkedMapOf<String, Pair<String, String>>()
                    val missing = mutableListOf<String>()
                    val songs = mutableListOf<Song>()
                    music.songs.forEachIndexed { i, s ->
                        set(job.copy(total = music.songs.size, done = i, current = "Finding albums: ${s.artist} - ${s.title}"))
                        val al = LinkResolver.albumOf(s)
                        songs += if (al != null && s.album.isBlank()) s.copy(album = al.first) else s
                        if (al == null) missing += "${s.artist} - ${s.title}"
                        else albums.putIfAbsent(LinkResolver.norm(al.second) + "|" + LinkResolver.norm(al.first), al)
                    }
                    val ids = mutableListOf<Int>()
                    albums.values.forEachIndexed { i, (album, artist) ->
                        set(job.copy(total = albums.size, done = i, current = "Adding $artist - $album"))
                        val found = runCatching { lidarr.findAlbum(album, artist) }.getOrNull()
                        if (found == null) missing += "$artist - $album (album)"
                        else runCatching { ids += lidarr.addAlbum(found) }.onFailure { missing += "$artist - $album (${it.message})" }
                    }
                    if (ids.isEmpty()) throw ResolveException("None of the playlist's albums were found in Lidarr")
                    set(job.copy(albumIds = ids, status = "wanted", done = 0, total = 0, current = "", missing = missing, songs = songs,
                        summary = "${ids.size} album(s) added to Lidarr" + if (missing.isNotEmpty()) ", ${missing.size} not found" else ""))
                }
            }
            return refreshOne(c, lidarr, job.id) ?: job
        } catch (e: MediaSources.NoSong) {
            // A video without a song (original sound, or the site doesn't say): done, with the reason.
            set(job.copy(status = "done", kind = "video", title = e.result.from, site = e.result.from,
                current = "", summary = e.result.reason))
            return job
        } catch (e: Exception) {
            val msg = when (e) {
                is Net.HttpException -> if (e.code == 401) "Lidarr refused the API key" else "Lidarr: ${e.message}"
                is java.io.IOException -> "Can't reach Lidarr (${e.message})"
                else -> e.message ?: "Failed"
            }
            set(job.copy(status = "failed", error = msg, current = ""))
            return job
        }
    }

    private fun albumLabel(al: JSONObject) = "${al.optString("title")} by ${al.optJSONObject("artist")?.optString("artistName").orEmpty()}"

    /** Asks Lidarr how far it got. */
    fun refresh(lidarr: Lidarr, job: LJob): LJob {
        if (!job.pending || (job.albumIds.isEmpty() && job.artistId == 0)) return job
        val p = runCatching { lidarr.progress(job.albumIds, job.artistId) }.getOrNull() ?: return job
        val status = when { p.complete -> "done"; p.downloading != null -> "running"; else -> "wanted" }
        val summary = when (status) {
            "done" -> "In your library (${p.done} tracks)"
            "wanted" -> if (p.total > 0 && p.done > 0) "${p.done}/${p.total} tracks, Lidarr is looking for the rest" else "Waiting for Lidarr to find a release"
            else -> job.summary
        }
        return job.copy(status = status, done = p.done, total = p.total, current = p.downloading ?: "", summary = summary)
    }

    private val lock = Any()

    /** Reloads the job, asks Lidarr for progress, rebuilds its playlist if due, saves. */
    fun refreshOne(c: Context, lidarr: Lidarr, id: String): LJob? = synchronized(lock) {
        val old = get(c, id) ?: return null
        var job = if (old.status == "queued") old else refresh(lidarr, old)
        if (job.done != old.done || (job.status == "done" && old.status != "done")) job = job.copy(doneAt = now())
        if (playlistDue(job)) job = syncPlaylist(c, job)
        save(c, job)
        job
    }

    fun refreshAll(c: Context, lidarr: Lidarr): List<LJob> {
        all(c).filter { (it.pending && it.status != "queued") || playlistDue(it) }.forEach { refreshOne(c, lidarr, it.id) }
        return all(c)
    }

    private fun now() = System.currentTimeMillis() / 1000.0

    /** A playlist share still missing songs, less than a day after Lidarr last brought new tracks. */
    fun playlistWaiting(j: LJob): Boolean = j.kind == "playlist" && j.songs.isNotEmpty() && j.status != "failed" &&
        j.plCount < j.songs.size && (j.plDone < 0 || now() - j.doneAt < 86_400)

    /** Rebuilt when Lidarr has new tracks, then every 10 min for a day (the music server needs time to scan them). */
    fun playlistDue(j: LJob): Boolean = playlistWaiting(j) && (j.done != j.plDone || now() - j.plSynced > 600)

    /** Finds the songs on the Subsonic server (Navidrome…) and creates / updates the playlist, in the shared order. */
    fun syncPlaylist(c: Context, job: LJob): LJob {
        val prefs = Prefs.get(c)
        val sub = prefs.playlistServer ?: return job
        return try {
            if (job.plDone >= 0 && job.done > job.plDone) sub.startScan()
            val ids = job.songs.mapIndexed { i, s ->
                job.songIds.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: runCatching { sub.find(s) }.getOrNull() ?: ""
            }
            val found = ids.filter { it.isNotEmpty() }.distinct()
            var plId = job.playlistId
            if (found.isNotEmpty() && (ids != job.songIds || plId.isBlank()))
                plId = sub.savePlaylist(job.title, plId, found, prefs.settings.value.publicPlaylists)
            job.copy(songIds = ids, playlistId = plId, plDone = job.done, plSynced = now(), plError = "")
        } catch (e: Exception) {
            job.copy(plDone = job.done, plSynced = now(), plError = when (e) {
                is Subsonic.SubsonicException -> if (e.code == 40) "${prefs.settings.value.plServer.ifBlank { "Music server" }} refused the login" else e.message ?: "Failed"
                is java.io.IOException -> "Can't reach ${prefs.settings.value.plServer.ifBlank { "the music server" }}"
                else -> e.message ?: "Failed"
            })
        }
    }
}

/** Every 15 min while something is waiting in Lidarr: notify when it lands in the library. */
class LidarrWatchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val prefs = Prefs.get(applicationContext)
        if (!prefs.isLidarr) { stop(applicationContext); return Result.success() }
        val lidarr = Lidarr(prefs.lidarrConfig)
        val before = LidarrJobs.all(applicationContext).associateBy { it.id }
        val after = LidarrJobs.refreshAll(applicationContext, lidarr)
        after.filter { it.status == "done" && before[it.id]?.status != "done" && !it.notified }.forEach {
            online.vikou.ripstream.RipWorker.notifyLidarrDone(applicationContext, it)
            LidarrJobs.save(applicationContext, it.copy(notified = true))
        }
        if (after.none { it.pending || LidarrJobs.playlistWaiting(it) }) stop(applicationContext)
        return Result.success()
    }

    companion object {
        private const val NAME = "lidarr-watch"
        fun start(c: Context) {
            WorkManager.getInstance(c).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<LidarrWatchWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
        }
        fun stop(c: Context) = WorkManager.getInstance(c).cancelUniqueWork(NAME)
    }
}
