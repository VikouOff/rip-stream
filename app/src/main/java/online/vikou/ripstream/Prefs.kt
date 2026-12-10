package online.vikou.ripstream

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    val serverUrl: String = BuildConfig.DEFAULT_SERVER,
    val navidromeUrl: String = "",  // empty = server decides (its NAVIDROME_URL)
    val username: String = "",
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val theme: String = "mono",
    val customBg: String = "light",
    val customAccent: Long = 0xFF16A34A,
    val autoRip: Boolean = true,
    val notify: Boolean = true,
    val wifiOnly: Boolean = false,
    val publicPlaylists: Boolean = true,
    /** Where songs are downloaded from: deezer | qobuz | tidal | youtube | soundcloud */
    val source: String = "",   // "" = the server's default source
    /** flac | mp3 | flac+mp3: what ends up in the library */
    val format: String = "flac+mp3",
    /** Look for songs missing on the source on the other ones (then YouTube, SoundCloud). */
    val fallback: Boolean = true,
    val qobuzEmail: String = "",
    /** ripstream = send links to a Rip Stream server · lidarr = add them to Lidarr directly */
    val backend: String = "ripstream",
    val lidarrUrl: String = "",
    val lidarrRoot: String = "",
    val lidarrQuality: Int = 0,
    val lidarrMetadata: Int = 0,
    val lidarrArtistMonitor: String = "all",
    /** Lidarr mode: the Subsonic server (Navidrome…) where shared playlists are rebuilt. "" = none */
    val plUrl: String = "",
    val plUser: String = "",
    val plServer: String = "",   // what ping said it is: Navidrome, Gonic…
)

/** Plain settings in SharedPreferences; password and ARL encrypted with a Keystore AES key. */
class Prefs private constructor(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("ripstream", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings

    private fun read() = Settings(
        serverUrl = sp.getString("serverUrl", null) ?: Settings().serverUrl,
        navidromeUrl = sp.getString("navidromeUrl", null) ?: Settings().navidromeUrl,
        username = sp.getString("username", "") ?: "",
        mode = runCatching { ThemeMode.valueOf(sp.getString("mode", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM),
        theme = sp.getString("theme", "mono") ?: "mono",
        customBg = sp.getString("customBg", "light") ?: "light",
        customAccent = sp.getLong("customAccent", 0xFF16A34A),
        autoRip = sp.getBoolean("autoRip", true),
        notify = sp.getBoolean("notify", true),
        wifiOnly = sp.getBoolean("wifiOnly", false),
        publicPlaylists = sp.getBoolean("publicPlaylists", true),
        source = sp.getString("source", "") ?: "",
        format = sp.getString("format", "flac+mp3") ?: "flac+mp3",
        fallback = sp.getBoolean("fallback", true),
        qobuzEmail = sp.getString("qobuzEmail", "") ?: "",
        backend = sp.getString("backend", "ripstream") ?: "ripstream",
        lidarrUrl = sp.getString("lidarrUrl", "") ?: "",
        lidarrRoot = sp.getString("lidarrRoot", "") ?: "",
        lidarrQuality = sp.getInt("lidarrQuality", 0),
        lidarrMetadata = sp.getInt("lidarrMetadata", 0),
        lidarrArtistMonitor = sp.getString("lidarrArtistMonitor", "all") ?: "all",
        plUrl = sp.getString("plUrl", "") ?: "",
        plUser = sp.getString("plUser", "") ?: "",
        plServer = sp.getString("plServer", "") ?: "",
    )

    fun update(block: (Settings) -> Settings) {
        val s = block(_settings.value)
        sp.edit()
            .putString("serverUrl", s.serverUrl.trim().trimEnd('/'))
            .putString("navidromeUrl", s.navidromeUrl.trim().trimEnd('/'))
            .putString("username", s.username.trim())
            .putString("mode", s.mode.name)
            .putString("theme", s.theme)
            .putString("customBg", s.customBg)
            .putLong("customAccent", s.customAccent)
            .putBoolean("autoRip", s.autoRip)
            .putBoolean("notify", s.notify)
            .putBoolean("wifiOnly", s.wifiOnly)
            .putBoolean("publicPlaylists", s.publicPlaylists)
            .putString("source", s.source)
            .putString("format", s.format)
            .putBoolean("fallback", s.fallback)
            .putString("qobuzEmail", s.qobuzEmail.trim())
            .putString("backend", s.backend)
            .putString("lidarrUrl", s.lidarrUrl.trim().trimEnd('/'))
            .putString("lidarrRoot", s.lidarrRoot)
            .putInt("lidarrQuality", s.lidarrQuality)
            .putInt("lidarrMetadata", s.lidarrMetadata)
            .putString("lidarrArtistMonitor", s.lidarrArtistMonitor)
            .putString("plUrl", s.plUrl.trim().trimEnd('/'))
            .putString("plUser", s.plUser.trim())
            .putString("plServer", s.plServer)
            .apply()
        _settings.value = read()
    }

    var password: String
        get() = decrypt(sp.getString("pw", null))
        set(v) = sp.edit().putString("pw", encrypt(v)).apply()

    var arl: String
        get() = decrypt(sp.getString("arl", null))
        set(v) = sp.edit().putString("arl", encrypt(v)).apply()

    var qobuzPassword: String
        get() = decrypt(sp.getString("qobuzPw", null))
        set(v) = sp.edit().putString("qobuzPw", encrypt(v)).apply()

    /** Tidal OAuth tokens (JSON) from the device login, re-sent at each server login. */
    var tidalTokens: String
        get() = decrypt(sp.getString("tidal", null))
        set(v) = sp.edit().putString("tidal", encrypt(v)).apply()

    /** Lidarr API key (Lidarr → Settings → General → Security). */
    var lidarrKey: String
        get() = decrypt(sp.getString("lidarrKey", null))
        set(v) = sp.edit().putString("lidarrKey", encrypt(v)).apply()

    /** Password of the playlist server (Lidarr mode). */
    var plPassword: String
        get() = decrypt(sp.getString("plPw", null))
        set(v) = sp.edit().putString("plPw", encrypt(v)).apply()

    /** Where Lidarr-mode playlists go, or null if not set up. */
    val playlistServer: online.vikou.ripstream.lidarr.Subsonic?
        get() = settings.value.takeIf { it.plUrl.isNotBlank() && it.plUser.isNotBlank() }
            ?.let { s -> plPassword.takeIf { it.isNotBlank() }?.let { online.vikou.ripstream.lidarr.Subsonic(s.plUrl, s.plUser, it) } }

    val isLidarr: Boolean get() = settings.value.backend == "lidarr"

    val lidarrConfig: online.vikou.ripstream.lidarr.LidarrConfig
        get() = settings.value.let {
            online.vikou.ripstream.lidarr.LidarrConfig(it.lidarrUrl, lidarrKey, it.lidarrRoot,
                it.lidarrQuality, it.lidarrMetadata, it.lidarrArtistMonitor)
        }

    var token: String
        get() = sp.getString("token", "") ?: ""
        set(v) = sp.edit().putString("token", v).apply()

    val isConfigured: Boolean get() =
        if (isLidarr) settings.value.lidarrUrl.isNotBlank() && lidarrKey.isNotBlank() && settings.value.lidarrRoot.isNotBlank()
        else settings.value.username.isNotBlank() && password.isNotBlank()

    fun signOut() {
        sp.edit().remove("pw").remove("arl").remove("token").remove("qobuzPw").remove("tidal").remove("lidarrKey").remove("plPw").apply()
        update { it.copy(username = "", qobuzEmail = "", source = "", lidarrRoot = "", plUser = "", plServer = "") }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String?): String {
        if (stored.isNullOrEmpty()) return ""
        return runCatching {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
            String(c.doFinal(raw, 12, raw.size - 12))
        }.getOrDefault("")
    }

    companion object {
        private const val ALIAS = "ripstream-secrets"
        @Volatile private var instance: Prefs? = null
        fun get(context: Context): Prefs =
            instance ?: synchronized(this) { instance ?: Prefs(context.applicationContext).also { instance = it } }
    }
}
