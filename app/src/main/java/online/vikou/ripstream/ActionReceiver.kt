package online.vikou.ripstream

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pause / Resume / Cancel buttons of the progress notification. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val jobId = intent.getStringExtra(EXTRA_JOB) ?: return
        val action = intent.getStringExtra(EXTRA_ACTION) ?: return
        val api = Api(Prefs.get(context))
        val pending = goAsync()
        scope.launch {
            val ok = runCatching {
                when (action) {
                    "pause" -> api.pause(jobId)
                    "resume" -> api.resume(jobId)
                    "cancel" -> api.cancel(jobId)
                }
            }.isSuccess
            if (!ok) withContext(Dispatchers.Main) {
                Toast.makeText(context, "Server unreachable", Toast.LENGTH_SHORT).show()
            }
            pending.finish()
        }
    }

    companion object {
        private const val EXTRA_JOB = "job"
        private const val EXTRA_ACTION = "action"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun intent(context: Context, action: String, jobId: String): PendingIntent = PendingIntent.getBroadcast(
            context, (action + jobId).hashCode(),
            Intent(context, ActionReceiver::class.java).putExtra(EXTRA_JOB, jobId).putExtra(EXTRA_ACTION, action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
