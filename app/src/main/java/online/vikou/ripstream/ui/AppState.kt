package online.vikou.ripstream.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import online.vikou.ripstream.Api
import online.vikou.ripstream.ApiException
import online.vikou.ripstream.Job
import online.vikou.ripstream.Prefs
import online.vikou.ripstream.RipWorker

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

    suspend fun refresh() {
        if (!connected) return
        try {
            jobs = api.jobs()
            val running = jobs.firstOrNull { it.status == "running" } ?: jobs.firstOrNull { it.isActive }
            active = running?.let { api.job(it.id) }
            if (freeBytes == null) freeBytes = api.storageFreeBytes()
            error = null
        } catch (e: ApiException) {
            error = e.message
        } catch (e: Exception) {
            error = "Server unreachable. Is Tailscale on?"
        }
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
        RipWorker.enqueue(context, input.trim())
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
            error = "Server unreachable. Is Tailscale on?"
        }
    }

    suspend fun toggleDetails(job: Job) {
        if (expanded?.id == job.id) { expanded = null; return }
        expanded = runCatching { api.job(job.id) }.getOrDefault(job)
    }

    fun signOut() {
        prefs.signOut()
        connected = false
        jobs = emptyList(); active = null; freeBytes = null
    }
}
