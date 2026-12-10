package online.vikou.ripstream

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.delay
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * One shared link = one worker. It hands the link to the server, then follows
 * the server-side job until it finishes. The rip itself runs on the server, so
 * if Android stops this worker, nothing is lost: it resumes polling on retry.
 */
class RipWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    private val prefs = Prefs.get(ctx)
    private val api = Api(prefs)
    private val notifId = (inputData.getString(KEY_INPUT) ?: id.toString()).hashCode()

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foreground(progressNotification(null, "Sending to the server…", null, 0, 0, false))

    override suspend fun doWork(): Result {
        val input = inputData.getString(KEY_INPUT) ?: return Result.failure()
        // A retry follows the server job it already created instead of creating a second one.
        var jobId = JobIds.get(applicationContext, id.toString())
        runCatching { setForeground(getForegroundInfo()) }

        try {
            if (jobId == null) {
                val source = inputData.getString(KEY_SOURCE) ?: prefs.settings.value.source
                jobId = api.createJob(input, prefs.settings.value.publicPlaylists, source).id
                JobIds.put(applicationContext, id.toString(), jobId)
            }
            var misses = 0
            while (true) {
                val job = try {
                    api.job(jobId).also { misses = 0 }
                } catch (e: ApiException) {
                    if (e.code == 404) return finish(null, input, "The server lost this job (restarted?)")
                    throw e
                } catch (e: IOException) {
                    if (++misses > 20) throw e
                    delay(5_000); continue
                }
                if (!job.isActive) return finish(job, input, null)
                val text = when {
                    job.paused -> "Paused"
                    job.status == "queued" -> "Waiting for the queue…"
                    job.total > 0 -> job.current.ifBlank { "Ripping…" }
                    else -> job.log.lastOrNull()?.text ?: "Working…"
                }
                runCatching { setForeground(foreground(progressNotification(job.id, job.label, text, job.done, job.total, job.paused))) }
                delay(4_000)
            }
        } catch (e: ApiException) {
            if (e.code == 401 || e.code == 400) return finish(null, input, e.message)
            return Result.retry()
        } catch (e: IOException) {
            return Result.retry()
        }
    }

    private fun finish(job: Job?, input: String, error: String?): Result {
        JobIds.remove(applicationContext, id.toString())
        if (!prefs.settings.value.notify || job?.status == "cancelled") return Result.success()
        val failed = error != null || job?.status == "failed"
        val title = when {
            failed -> "Couldn't rip ${job?.label ?: input.take(60)}"
            job?.playlist?.isNotBlank() == true -> "${job.playlist} is ready"
            else -> "${job?.label ?: "Done"} is ready"
        }
        val body = when {
            failed -> error ?: job?.error?.ifBlank { null } ?: job?.log?.lastOrNull { it.type == "error" }?.text ?: "Unknown error"
            job?.playlist?.isNotBlank() == true -> "Playlist created in Navidrome. ${summaryText(job)}"
            else -> summaryText(job!!)
        }
        notify(
            notifId,
            NotificationCompat.Builder(applicationContext, App.CH_DONE)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .apply {
                    if (!failed) addAction(0, "Open Navidrome", PendingIntent.getActivity(
                        applicationContext, 1,
                        Intent(Intent.ACTION_VIEW, Uri.parse(api.navidromeWebUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_IMMUTABLE))
                    if (!failed && job?.missing?.isNotEmpty() == true)
                        addAction(0, "See ${job.missing.size} missing", openApp())
                }
                .build()
        )
        return Result.success()
    }

    private fun summaryText(job: Job): String {
        // Server summary: "12 downloaded, 0 unavailable, 1 no match."
        val s = job.summary.ifBlank { return "Added to your library." }
        return s.replaceFirstChar { it.uppercase() }
    }

    private fun progressNotification(
        jobId: String?, title: String, text: String?, done: Int, total: Int, paused: Boolean,
    ): Notification =
        NotificationCompat.Builder(applicationContext, App.CH_PROGRESS)
            .apply {
                if (jobId != null) {
                    addAction(0, if (paused) "Resume" else "Pause",
                        ActionReceiver.intent(applicationContext, if (paused) "resume" else "pause", jobId))
                    addAction(0, "Cancel", ActionReceiver.intent(applicationContext, "cancel", jobId))
                }
            }
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(if (total > 0) "$title · $done/$total" else title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(total, done, total == 0 && !paused)
            .setContentIntent(openApp())
            .build()

    private fun foreground(n: Notification) =
        if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(notifId + 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(notifId + 1, n)

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        applicationContext, 0,
        Intent(applicationContext, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "queue")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun notify(id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        NotificationManagerCompat.from(applicationContext).notify(id, n)
    }

    companion object {
        const val KEY_INPUT = "input"
        const val KEY_SOURCE = "source"
        const val TAG = "rip"

        fun enqueue(context: Context, input: String, source: String = Prefs.get(context).settings.value.source) {
            val wifiOnly = Prefs.get(context).settings.value.wifiOnly
            val req = OneTimeWorkRequestBuilder<RipWorker>()
                .setInputData(workDataOf(KEY_INPUT to input, KEY_SOURCE to source))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                        .build()
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(TAG)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("rip:$source:${input.hashCode()}", ExistingWorkPolicy.KEEP, req)
        }
    }
}

/** Maps a WorkManager run to its server job id, so retries resume instead of duplicating. */
object JobIds {
    private fun sp(c: Context) = c.getSharedPreferences("jobids", Context.MODE_PRIVATE)
    fun put(c: Context, workId: String, jobId: String) = sp(c).edit().putString(workId, jobId).apply()
    fun get(c: Context, workId: String): String? = sp(c).getString(workId, null)
    fun remove(c: Context, workId: String) = sp(c).edit().remove(workId).apply()
}
