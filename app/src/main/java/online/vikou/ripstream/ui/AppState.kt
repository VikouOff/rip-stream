package online.vikou.ripstream.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import online.vikou.ripstream.lidarr.Choice
import online.vikou.ripstream.lidarr.Lidarr
import online.vikou.ripstream.lidarr.LidarrConfig
import online.vikou.ripstream.lidarr.LidarrJobs
import online.vikou.ripstream.lidarr.RootFolder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import online.vikou.ripstream.Api
import online.vikou.ripstream.ApiException
import online.vikou.ripstream.Job
import online.vikou.ripstream.Prefs
import online.vikou.ripstream.RipWorker
import online.vikou.ripstream.Source

enum class Tab { Home, Queue, Settings }

class AppState(private val context: Context) {
    val prefs = Prefs.get(context)
    val api = Api(prefs)

    var tab by mutableStateOf(Tab.Home)
    var connected by mutableStateOf(prefs.isConfigured)
    var jobs by mutableStateOf<List<Job>>(emptyList())
    var active by mutableStateOf<Job?>(null)       // full detail (whole log) of the running job
    var freeBytes by mutableStateOf<Long?>(null)
    /** The server keeps the music on Google Drive (else on its own disk). */
    var onDrive by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var pendingInput by mutableStateOf("")        // a shared link waiting for confirmation
    var expanded by mutableStateOf<Job?>(null)     // job opened in the history, with its full log
    var sources by mutableStateOf<List<Source>>(emptyList())
    var ripSource by mutableStateOf(prefs.settings.value.source)  // picked on Home for the next rip
    var sourceBusy by mutableStateOf<String?>(null)  // "qobuz" / "tidal" while connecting
    var sourceMessage by mutableStateOf<String?>(null)

    // Lidarr mode: what the Lidarr server offers (Settings pickers)
    val lidarrMode get() = prefs.isLidarr
    var lidarrRoots by mutableStateOf<List<RootFolder>>(emptyList())
    var lidarrQualities by mutableStateOf<List<Choice>>(emptyList())
    var lidarrMetadatas by mutableStateOf<List<Choice>>(emptyList())
    var lidarrVersion by mutableStateOf("")

    private fun lidarr() = Lidarr(prefs.lidarrConfig)

    suspend fun refresh() {
        if (!connected) return
        if (lidarrMode) return refreshLidarr()
        try {
            jobs = api.jobs()
            val running = jobs.firstOrNull { it.status == "running" } ?: jobs.firstOrNull { it.isActive }
            active = running?.let { api.job(it.id) }
            if (freeBytes == null) api.storage().let { (free, drive) -> freeBytes = free; onDrive = drive }
            if (sources.isEmpty()) refreshSources()
            error = null
        } catch (e: ApiException) {
            error = e.message
        } catch (e: Exception) {
            error = "Server unreachable. Check your connection."
        }
    }

    private suspend fun refreshLidarr() = withContext(Dispatchers.IO) {
        try {
            val l = lidarr()
            if (lidarrVersion.isBlank()) lidarrVersion = l.status().optString("version")
            jobs = LidarrJobs.refreshAll(context, l).map { it.toJob() }
            active = jobs.firstOrNull { it.status == "running" } ?: jobs.firstOrNull { it.status == "queued" }
            freeBytes = l.freeBytes()
            error = null
        } catch (e: online.vikou.ripstream.lidarr.Net.HttpException) {
            jobs = LidarrJobs.all(context).map { it.toJob() }
            error = if (e.code == 401) "Lidarr refused the API key" else "Lidarr: ${e.message}"
        } catch (e: Exception) {
            jobs = LidarrJobs.all(context).map { it.toJob() }
            error = "Lidarr unreachable. Check your connection."
        }
    }

    /** Checks the address + API key, loads root folders and profiles, picks sensible defaults. */
    suspend fun connectLidarr(url: String, key: String): String? = withContext(Dispatchers.IO) {
        val clean = url.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }
        try {
            val l = Lidarr(LidarrConfig(clean, key.trim()))
            val st = l.status()
            if (st.optString("appName").isNotBlank() && !st.optString("appName").equals("Lidarr", true))
                return@withContext "That's ${st.optString("appName")}, not Lidarr"
            val roots = l.rootFolders()
            if (roots.isEmpty()) return@withContext "Lidarr has no root folder yet: add one in Lidarr → Settings → Media Management"
            val q = l.qualityProfiles(); val m = l.metadataProfiles()
            val cur = prefs.settings.value
            prefs.update {
                it.copy(backend = "lidarr", lidarrUrl = clean,
                    lidarrRoot = roots.firstOrNull { r -> r.path == cur.lidarrRoot }?.path ?: roots.first().path,
                    lidarrQuality = q.firstOrNull { c -> c.id == cur.lidarrQuality }?.id
                        ?: q.firstOrNull { c -> c.name.contains("lossless", true) }?.id ?: q.first().id,
                    lidarrMetadata = m.firstOrNull { c -> c.id == cur.lidarrMetadata }?.id
                        ?: m.firstOrNull { c -> c.name.equals("Standard", true) }?.id ?: m.first().id)
            }
            prefs.lidarrKey = key.trim()
            lidarrRoots = roots; lidarrQualities = q; lidarrMetadatas = m; lidarrVersion = st.optString("version")
            connected = true
            null
        } catch (e: online.vikou.ripstream.lidarr.Net.HttpException) {
            when (e.code) { 401 -> "Wrong API key (Lidarr → Settings → General → Security)"; 404 -> "No Lidarr API at this address (check the URL base, e.g. /lidarr)"; else -> "Lidarr: ${e.message}" }
        } catch (e: Exception) {
            "Can't reach $clean. Check the address and your connection (Tailscale on?)."
        }
    }

    /** Suggested playlist server address: the build default, else Navidrome's port on Lidarr's host. */
    fun suggestedPlaylistServer(): String = online.vikou.ripstream.BuildConfig.NAVIDROME_WEB.ifBlank {
        runCatching { java.net.URL(prefs.settings.value.lidarrUrl).let { "${it.protocol}://${it.host}:4533" } }.getOrDefault("http://")
    }

    /** Lidarr mode: checks the Subsonic login, saves it and rebuilds the playlists already shared. */
    suspend fun connectPlaylistServer(url: String, user: String, password: String): String? = withContext(Dispatchers.IO) {
        val clean = url.trim().trimEnd('/').let { if ("://" in it) it else "http://$it" }
        try {
            val name = online.vikou.ripstream.lidarr.Subsonic(clean, user.trim(), password).ping()
            prefs.plPassword = password
            prefs.update { it.copy(plUrl = clean, plUser = user.trim(), plServer = name) }
            LidarrJobs.all(context).filter { it.kind == "playlist" && it.songs.isNotEmpty() }
                .forEach { LidarrJobs.save(context, it.copy(plDone = -1, plError = "")) }
            online.vikou.ripstream.lidarr.LidarrWatchWorker.start(context)
            refresh()
            null
        } catch (e: online.vikou.ripstream.lidarr.Subsonic.SubsonicException) {
            if (e.code == 40) "Wrong username or password" else e.message
        } catch (e: online.vikou.ripstream.lidarr.Net.HttpException) {
            if (e.code == 404) "No Subsonic API at this address (Navidrome: the address you open in the browser)" else "Server: ${e.message}"
        } catch (e: Exception) {
            "Can't reach $clean (${e.message})"
        }
    }

    fun disconnectPlaylistServer() {
        prefs.plPassword = ""
        prefs.update { it.copy(plUrl = "", plUser = "", plServer = "") }
    }

    suspend fun loadLidarrOptions() = withContext(Dispatchers.IO) {
        runCatching {
            val l = lidarr()
            lidarrRoots = l.rootFolders(); lidarrQualities = l.qualityProfiles(); lidarrMetadatas = l.metadataProfiles()
            lidarrVersion = l.status().optString("version")
        }
    }

    fun available(id: String) = sources.firstOrNull { it.id == id }?.available ?: (id == "deezer" || id == "youtube" || id == "soundcloud")

    /** The server's default source (setup.sh), if this login can use it. */
    val serverDefault: String
        get() = sources.firstOrNull { it.isDefault && it.available }?.id
            ?: sources.firstOrNull { it.available }?.id ?: "deezer"

    /** The user's pick, or the server's default when they haven't chosen. */
    val defaultSource: String get() = prefs.settings.value.source.ifBlank { serverDefault }

    suspend fun refreshSources() {
        runCatching { sources = api.sources() }
        if (ripSource.isBlank() || !available(ripSource)) ripSource = defaultSource
    }

    /** "" = follow the server's default source. */
    fun setDefaultSource(id: String) {
        prefs.update { it.copy(source = id) }
        ripSource = id.ifBlank { serverDefault }
    }

    suspend fun connectQobuz(email: String, password: String) {
        sourceBusy = "qobuz"; sourceMessage = null
        try {
            api.connectQobuz(email.trim(), password)
            prefs.update { it.copy(qobuzEmail = email.trim()) }
            prefs.qobuzPassword = password
            sourceMessage = "Qobuz connected"
        } catch (e: ApiException) {
            sourceMessage = e.message
        } catch (e: Exception) {
            sourceMessage = "Server unreachable"
        }
        refreshSources(); sourceBusy = null
    }

    suspend fun disconnectQobuz() {
        runCatching { api.connectQobuz("", "") }
        prefs.update { it.copy(qobuzEmail = "", source = if (it.source == "qobuz") "" else it.source) }
        prefs.qobuzPassword = ""
        ripSource = ""
        refreshSources()
    }

    /** Opens Tidal's login page in the browser and waits (max 5 min) until it's done. */
    suspend fun connectTidal() {
        sourceBusy = "tidal"; sourceMessage = "Log in to Tidal in the browser, then come back"
        try {
            val login = api.tidalStart()
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(login.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val until = System.currentTimeMillis() + 300_000
            while (System.currentTimeMillis() < until) {
                delay(login.interval.coerceAtLeast(2) * 1000)
                val tokens = api.tidalPoll(login.deviceCode) ?: continue
                prefs.tidalTokens = tokens.toString()
                sourceMessage = "Tidal connected"
                break
            }
            if (prefs.tidalTokens.isBlank()) sourceMessage = "Tidal login timed out, try again"
        } catch (e: ApiException) {
            sourceMessage = e.message
        } catch (e: Exception) {
            sourceMessage = "Server unreachable"
        }
        refreshSources(); sourceBusy = null
    }

    suspend fun disconnectTidal() {
        runCatching { api.tidalDisconnect() }
        prefs.tidalTokens = ""
        prefs.update { it.copy(source = if (it.source == "tidal") "" else it.source) }
        ripSource = ""
        refreshSources()
    }

    suspend fun connect(username: String, password: String, arl: String, server: String, navidrome: String): String? {
        prefs.update { it.copy(serverUrl = server, navidromeUrl = navidrome) }
        return try {
            api.login(username.trim(), password, arl.trim(), navidrome)
            prefs.update { it.copy(username = username.trim()) }
            prefs.password = password
            prefs.arl = arl.trim()
            connected = true
            null
        } catch (e: ApiException) {
            e.message ?: "Login refused"
        } catch (e: Exception) {
            "Can't reach ${server}. Check the address and your connection (Tailscale on?)."
        }
    }

    fun rip(input: String) {
        if (input.isBlank()) return
        RipWorker.enqueue(context, input.trim(), if (lidarrMode) "lidarr" else ripSource)
        pendingInput = ""
        tab = Tab.Queue
    }

    suspend fun control(job: Job, action: String) {
        if (lidarrMode) {   // only "remove from this list": what's in Lidarr stays there
            LidarrJobs.remove(context, job.id); refresh(); return
        }
        try {
            when (action) {
                "pause" -> api.pause(job.id)
                "resume" -> api.resume(job.id)
                "cancel" -> api.cancel(job.id)
            }
            refresh()
        } catch (e: Exception) {
            error = "Server unreachable. Check your connection."
        }
    }

    suspend fun toggleDetails(job: Job) {
        if (expanded?.id == job.id) { expanded = null; return }
        if (lidarrMode) { expanded = job; return }
        expanded = runCatching { api.job(job.id) }.getOrDefault(job)
    }

    fun signOut() {
        prefs.signOut()
        connected = false
        jobs = emptyList(); active = null; freeBytes = null; onDrive = false; sources = emptyList()
        lidarrRoots = emptyList(); lidarrVersion = ""
        online.vikou.ripstream.lidarr.LidarrWatchWorker.stop(context)
    }
}
