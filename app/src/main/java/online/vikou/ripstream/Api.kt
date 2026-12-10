package online.vikou.ripstream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class LogLine(val type: String, val text: String)

data class Job(
    val id: String,
    val input: String,
    val status: String,        // queued | running | done | failed
    val kind: String,          // track | album | playlist | artist | ""
    val title: String,
    val total: Int,
    val done: Int,
    val current: String,
    val summary: String,
    val playlist: String,
    val error: String,
    val log: List<LogLine>,
    val created: Double,
    val paused: Boolean,
) {
    val isActive get() = status == "queued" || status == "running"

    /** Songs the server could not find, from the "No match tracks:" block of the log. */
    val missing: List<String>
        get() = log.dropWhile { it.text != "No match tracks:" }.drop(1)
            .map { it.text.trim() }.filter { it.startsWith("- ") }.map { it.removePrefix("- ") }
    val label get() = title.ifBlank { input.take(80) }
    val progress: Float get() = if (total > 0) done.toFloat() / total else 0f

    companion object {
        fun from(o: JSONObject): Job {
            val log = o.optJSONArray("log") ?: JSONArray()
            return Job(
                id = o.getString("id"),
                input = o.optString("input"),
                status = o.optString("status"),
                kind = o.optString("kind"),
                title = o.optString("title"),
                total = o.optInt("total"),
                done = o.optInt("done"),
                current = o.optString("current"),
                summary = o.optString("summary"),
                playlist = o.optString("playlist"),
                error = o.optString("error"),
                log = (0 until log.length()).map {
                    val l = log.getJSONObject(it); LogLine(l.optString("t"), l.optString("m"))
                },
                created = o.optDouble("created"),
                paused = o.optBoolean("paused"),
            )
        }
    }
}

class ApiException(val code: Int, message: String) : IOException(message)

/** Talks to streamrip-web. Logs in again by itself when the session has expired. */
class Api(private val prefs: Prefs) {

    private val base get() = prefs.settings.value.serverUrl.trimEnd('/')

    suspend fun login(
        username: String = prefs.settings.value.username,
        password: String = prefs.password,
        arl: String = prefs.arl,
        navidromeUrl: String = prefs.settings.value.navidromeUrl,
    ): String {
        val body = JSONObject()
            .put("navidrome_url", navidromeUrl)
            .put("username", username)
            .put("password", password)
            .put("arl", arl)
        val res = JSONObject(request("POST", "/api/login", body.toString(), auth = false))
        val token = res.getString("token")
        prefs.token = token
        return token
    }

    suspend fun createJob(input: String, public: Boolean = true): Job =
        Job.from(JSONObject(authed("POST", "/api/jobs",
            JSONObject().put("input", input).put("public", public).toString())))

    suspend fun cancel(id: String): Job = Job.from(JSONObject(authed("POST", "/api/jobs/$id/cancel", "{}")))
    suspend fun pause(id: String): Job = Job.from(JSONObject(authed("POST", "/api/jobs/$id/pause", "{}")))
    suspend fun resume(id: String): Job = Job.from(JSONObject(authed("POST", "/api/jobs/$id/resume", "{}")))

    /**
     * Navidrome's web UI for the "Open Navidrome" action, first match wins:
     * the Navidrome URL from Advanced if it is not a local address, the build-time
     * NAVIDROME_WEB, the server URL without a trailing /rip (same-domain setup),
     * else the server URL itself.
     */
    val navidromeWebUrl: String
        get() {
            val nd = prefs.settings.value.navidromeUrl.trim().trimEnd('/')
            val local = Regex("//(127\\.|localhost|10\\.0\\.2\\.2)")
            return when {
                nd.startsWith("http") && !local.containsMatchIn(nd) -> nd
                BuildConfig.NAVIDROME_WEB.isNotBlank() -> BuildConfig.NAVIDROME_WEB
                base.endsWith("/rip") -> base.removeSuffix("/rip")
                else -> base
            }
        }

    suspend fun jobs(): List<Job> {
        val arr = JSONArray(authed("GET", "/api/jobs?limit=50"))
        return (0 until arr.length()).map { Job.from(arr.getJSONObject(it)) }
    }

    suspend fun job(id: String): Job = Job.from(JSONObject(authed("GET", "/api/jobs/$id")))

    suspend fun storageFreeBytes(): Long = JSONObject(authed("GET", "/api/storage")).optLong("free")

    private suspend fun authed(method: String, path: String, body: String? = null): String {
        if (prefs.token.isBlank()) relogin("")
        val used = prefs.token
        return try {
            request(method, path, body, auth = true)
        } catch (e: ApiException) {
            if (e.code != 401) throw e
            relogin(used)
            request(method, path, body, auth = true)
        }
    }

    /** Several workers can hit an expired session at once: only the first one logs in. */
    private suspend fun relogin(expired: String) = loginLock.withLock {
        if (prefs.token == expired) login()
    }

    companion object {
        private val loginLock = Mutex()
    }

    private suspend fun request(method: String, path: String, body: String?, auth: Boolean): String =
        withContext(Dispatchers.IO) {
            val conn = URL(base + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 10_000
                conn.readTimeout = 60_000
                conn.setRequestProperty("Accept", "application/json")
                if (auth) conn.setRequestProperty("Authorization", "Bearer ${prefs.token}")
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toByteArray()) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) {
                    val detail = runCatching { JSONObject(text).optString("detail") }.getOrNull()
                    throw ApiException(code, detail?.ifBlank { null } ?: "HTTP $code")
                }
                text
            } finally {
                conn.disconnect()
            }
        }
}
