package online.vikou.ripstream

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * Invisible target of the Android share sheet. Spotify, YouTube, Deezer,
 * Apple Music, SoundCloud, Shazam… all share a text that holds a link.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = sharedText(intent)
        val prefs = Prefs.get(this)

        when {
            shared.isNullOrBlank() ->
                Toast.makeText(this, "Nothing to rip in what was shared", Toast.LENGTH_SHORT).show()
            !prefs.isConfigured || !prefs.settings.value.autoRip ->
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_SHARED, shared)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            else -> {
                RipWorker.enqueue(this, shared)
                Toast.makeText(this, if (prefs.isLidarr) "Sending to Lidarr" else "Added to Rip Stream", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }

    companion object {
        fun sharedText(intent: Intent?): String? {
            if (intent?.action != Intent.ACTION_SEND) return null
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
            // Some apps put the title in the subject and only the link in the text.
            val bareLink = text.startsWith("http") && !text.contains(' ')
            return when {
                text.isEmpty() -> subject.ifEmpty { null }
                bareLink && subject.isNotEmpty() -> "$subject $text"
                else -> text
            }
        }
    }
}
