package online.vikou.ripstream.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.delay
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
    var error by mutableStateOf<String?>(null)
    var pendingInput by mutableStateOf("")        // a shared link waiting for confirmation
    var expanded by mutableStateOf<Job?>(null)     // job opened in the history, with its full log
    var sources by mutableStateOf<List<Source>>(emptyList())
    var ripSource by mutableStateOf(prefs.settings.value.source)  // picked on Home for the next rip
    var sourceBusy by mutableStateOf<String?>(null)  // "qobuz" / "tidal" while connecting
    var sourceMessage by mutableStateOf<String?>(null)

    suspend fun refresh() {
        if (!connected) return
        try {
            jobs = api.jobs()
            val running = jobs.firstOrNull { it.status == "running" } ?: jobs.firstOrNull { it.isActive }
            active = running?.let { api.job(it.id) }
            if (freeBytes == null) freeBytes = api.storageFreeBytes()
            if (sources.isEmpty()) refreshSources()
            error = null
        } catch (e: ApiException) {
            error = e.message
        } catch (e: Exception) {
            error = "Server unreachable. Check your connection."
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
        RipWorker.enqueue(context, input.trim(), ripSource)
        pendingInput = ""
        tab = Tab.Queue
    }

    suspend fun control(job: Job, action: String) {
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
        expanded = runCatching { api.job(job.id) }.getOrDefault(job)
    }

    fun signOut() {
        prefs.signOut()
        connected = false
        jobs = emptyList(); active = null; freeBytes = null; sources = emptyList()
    }
}
