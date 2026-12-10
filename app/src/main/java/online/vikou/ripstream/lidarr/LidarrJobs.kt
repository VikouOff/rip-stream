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
) {
    val pending get() = status in listOf("queued", "running", "wanted")

    fun toJson(): JSONObject = JSONObject().put("id", id).put("input", input).put("kind", kind).put("title", title)
        .put("status", status).put("albumIds", JSONArray(albumIds)).put("artistId", artistId).put("done", done)
        .put("total", total).put("current", current).put("summary", summary).put("error", error)
        .put("missing", JSONArray(missing)).put("created", created).put("notified", notified)

    /** Same shape as a server job, so the Home / Queue screens show both. */
    fun toJob(): Job {
        val log = mutableListOf<LogLine>()
        if (current.isNotBlank()) log += LogLine("info", current)
        if (summary.isNotBlank()) log += LogLine("info", summary)
        if (error.isNotBlank()) log += LogLine("error", error)
        if (missing.isNotEmpty()) { log += LogLine("info", "No match tracks:"); missing.forEach { log += LogLine("info", "- $it") } }
        return Job(id, input, if (status == "wanted") "wanted" else status, kind, title, total, done, current,
            summary, "", error, log, created, false, "lidarr")
    }

    companion object {
        fun from(o: JSONObject): LJob {
            fun ints(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getInt(it) }
            fun strs(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
            return LJob(o.getString("id"), o.optString("input"), o.optString("kind"), o.optString("title"),
                o.optString("status"), ints(o.optJSONArray("albumIds")), o.optInt("artistId"), o.optInt("done"),
                o.optInt("total"), o.optString("current"), o.optString("summary"), o.optString("error"),
                strs(o.optJSONArray("missing")), o.optDouble("created"), o.optBoolean("notified"))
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
            set(job.copy(kind = music.kind, title = music.label, current = "Looking it up in Lidarr…"))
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
                    set(job.copy(title = albumLabel(al), kind = "album", current = "Adding the album with “${music.song.title}”…"))
                    val id = lidarr.addAlbum(al)
                    set(job.copy(albumIds = listOf(id), status = "wanted", current = "",
                        summary = "Lidarr downloads whole albums: added the one with “${music.song.title}”"))
                }
                is Music.Playlist -> {
                    val albums = linkedMapOf<String, Pair<String, String>>()
                    val missing = mutableListOf<String>()
                    music.songs.forEachIndexed { i, s ->
                        set(job.copy(total = music.songs.size, done = i, current = "Finding albums: ${s.artist} - ${s.title}"))
                        val al = LinkResolver.albumOf(s)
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
                    set(job.copy(albumIds = ids, status = "wanted", done = 0, total = 0, current = "", missing = missing,
                        summary = "${ids.size} album(s) added to Lidarr" + if (missing.isNotEmpty()) ", ${missing.size} not found" else ""))
                }
            }
            return refresh(lidarr, job).also { save(c, it) }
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

    fun refreshAll(c: Context, lidarr: Lidarr): List<LJob> {
        all(c).filter { it.pending && it.status != "queued" }.forEach { save(c, refresh(lidarr, it)) }
        return all(c)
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
        if (after.none { it.pending }) stop(applicationContext)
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
