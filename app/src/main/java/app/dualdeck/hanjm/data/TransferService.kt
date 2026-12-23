package app.dualdeck.hanjm.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import app.dualdeck.hanjm.MainActivity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal data class TransferProgress(val count: Int, val percent: Int?)

internal class TransferService : Service() {
    private val scope = MainScope()
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(progress: TransferProgress): Notification {
        val launch = Intent(this, MainActivity::class.java).setAction(MainActivity.DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Hanjm 下载")
            .setContentText("剩余 ${progress.count} 项")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setProgress(100, progress.percent ?: 0, progress.percent == null)
            .setContentIntent(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "下载进度", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val library = active
        if (library == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, notification(library.progress()))
        } catch (_: IllegalStateException) {
            active = null
            stopSelf(startId)
            return START_NOT_STICKY
        }
        running = true
        scope.launch {
            // DownloadManager applies queue changes asynchronously.
            do {
                delay(1000)
                val progress = library.progress()
                if (progress.count == 0) break
                if (notifications.areNotificationsEnabled()) {
                    notifications.notify(NOTIFICATION_ID, notification(progress))
                }
            } while (active === library)
            if (active === library) active = null
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        active?.pauseAll()
        active = null
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        running = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 37
        private var active: OfflineLibrary? = null
        @Volatile internal var running = false
            private set

        // Queue operations and service callbacks run on the main thread.
        fun start(context: Context, library: OfflineLibrary) {
            if (active === library) return
            active = library
            try {
                context.startForegroundService(Intent(context, TransferService::class.java))
            } catch (_: IllegalStateException) {
                // The app may already be backgrounded. Keep the persistent queue intact.
                active = null
            }
        }
    }
}
