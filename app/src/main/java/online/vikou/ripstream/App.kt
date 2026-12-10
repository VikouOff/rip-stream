package online.vikou.ripstream

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_PROGRESS, "Ripping", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress while music is being ripped"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_DONE, "Finished", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When a track, album or playlist is ready"
            }
        )
    }

    companion object {
        const val CH_PROGRESS = "progress"
        const val CH_DONE = "done"
    }
}
