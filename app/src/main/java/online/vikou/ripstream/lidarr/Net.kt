package online.vikou.ripstream.lidarr

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Small blocking HTTP helpers for Lidarr mode (call from Dispatchers.IO). */
internal object Net {
    const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131 Mobile Safari/537.36"
    const val PREVIEW_UA = "facebookexternalhit/1.1"   // link-preview bots get the og: tags without JavaScript

    class HttpException(val code: Int, message: String) : IOException(message)

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun request(
        url: String, method: String = "GET", body: String? = null,
        headers: Map<String, String> = emptyMap(), ua: String = BROWSER_UA,
    ): Pair<String, String> {   // (final URL after redirects, body)
        var target = URL(url)
        repeat(6) {
            val c = target.openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.requestMethod = method
                c.connectTimeout = 12_000
                c.readTimeout = 45_000
                c.setRequestProperty("User-Agent", ua)
                c.setRequestProperty("Accept-Language", "en")
                headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(body.toByteArray()) }
                }
                val code = c.responseCode
                if (code in 300..399 && method == "GET") {
                    val loc = c.getHeaderField("Location") ?: throw HttpException(code, "Redirect without location")
                    target = URL(target, loc); return@repeat
                }
                val stream = if (code in 200..299) c.inputStream else c.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) throw HttpException(code, errorText(text) ?: "HTTP $code")
                return target.toString() to text
            } finally {
                c.disconnect()
            }
        }
        throw HttpException(310, "Too many redirects")
    }

    fun get(url: String, headers: Map<String, String> = emptyMap(), ua: String = BROWSER_UA) =
        request(url, headers = headers, ua = ua).second

    fun json(url: String, headers: Map<String, String> = emptyMap()) = JSONObject(get(url, headers))

    /** Follows redirects only (short links). */
    fun finalUrl(url: String): String = runCatching { request(url).first }.getOrDefault(url)

    /** og:/twitter: meta tags of a page. */
    fun meta(url: String, ua: String = PREVIEW_UA): Map<String, String> {
        val html = runCatching { get(url, ua = ua) }.getOrDefault("")
        val out = mutableMapOf<String, String>()
        Regex("""<meta[^>]+?(?:property|name)=["']([^"']+)["'][^>]*?content=["']([^"']*)["']""").findAll(html)
            .forEach { out.putIfAbsent(it.groupValues[1], unescape(it.groupValues[2])) }
        Regex("""<meta[^>]+?content=["']([^"']*)["'][^>]*?(?:property|name)=["']([^"']+)["']""").findAll(html)
            .forEach { out.putIfAbsent(it.groupValues[2], unescape(it.groupValues[1])) }
        Regex("<title[^>]*>([^<]*)</title>").find(html)?.let { out.putIfAbsent("title", unescape(it.groupValues[1])) }
        out["__html"] = html
        return out
    }

    fun unescape(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace(Regex("&#(\\d+);")) { it.groupValues[1].toInt().toChar().toString() }

    private fun errorText(body: String): String? = runCatching {
        val o = JSONObject(body)
        o.optString("message").ifBlank { o.optString("detail") }.ifBlank { null }
    }.getOrNull() ?: runCatching {
        // Lidarr validation errors: [{"propertyName":..,"errorMessage":..}]
        org.json.JSONArray(body).getJSONObject(0).optString("errorMessage").ifBlank { null }
    }.getOrNull()
}
