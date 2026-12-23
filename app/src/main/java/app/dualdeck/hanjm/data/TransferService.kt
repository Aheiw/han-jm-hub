package app.dualdeck.hanjm.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import app.dualdeck.hanjm.MainActivity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal data class TransferProgress(val count: Int, val percent: Int?)
internal data class TransferTask(val key: String, val title: String, val state: Transfer, val percent: Int?)

internal class TransferService : Service() {
    private val scope = MainScope()
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var monitoring: Job? = null
    private val completed = linkedMapOf<String, String>()
    private val failed = linkedMapOf<String, String>()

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
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .setProgress(100, progress.percent ?: 0, progress.percent == null)
            .setContentIntent(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    private fun launchIntent(requestCode: Int): PendingIntent {
        val launch = Intent(this, MainActivity::class.java).setAction(MainActivity.DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(this, requestCode, launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun taskAction(key: String, action: String, title: String): Notification.Action {
        val intent = Intent(this, TransferService::class.java).setAction(ACTION_TASK)
            .setData(Uri.parse("hanjm-transfer://task/${Uri.encode(key)}/$action"))
            .putExtra(EXTRA_KEY, key).putExtra(EXTRA_ACTION, action)
        return Notification.Action.Builder(
            android.R.drawable.stat_sys_download, title,
            PendingIntent.getForegroundService(this, (key + action).hashCode(), intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        ).build()
    }

    private fun taskNotification(task: TransferTask): Notification {
        val paused = task.state == Transfer.PAUSED
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(task.title)
            .setContentText(if (paused) "下载已暂停" else "正在下载")
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true).setOngoing(!paused)
            .setGroup("hanjm-download-tasks")
            .setContentIntent(launchIntent(task.key.hashCode()))
            .setProgress(100, task.percent ?: 0, task.percent == null && !paused)
            .addAction(taskAction(task.key, if (paused) "resume" else "pause",
                if (paused) "继续" else "暂停"))
            .addAction(taskAction(task.key, "cancel", "取消"))
            .build()
    }

    private fun resultNotification(success: Boolean, values: Map<String, String>): Notification {
        val title = if (success) "下载完成" else "下载失败"
        val style = Notification.InboxStyle().setBigContentTitle(title)
            .setSummaryText("${values.size} 项")
        values.values.toList().takeLast(5).asReversed().forEach(style::addLine)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(if (success) android.R.drawable.stat_sys_download_done
                else android.R.drawable.stat_notify_error)
            .setContentTitle(title).setContentText("${values.size} 项")
            .setStyle(style).setOnlyAlertOnce(true).setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(launchIntent(if (success) COMPLETED_ID else FAILED_ID))
            .build()
    }

    private suspend fun updateTaskNotifications(library: OfflineLibrary) {
        if (!notifications.areNotificationsEnabled()) return
        val tasks = library.notificationTasks().associateBy { it.key }
        tasks.values.filter {
            it.state == Transfer.ACTIVE || it.state == Transfer.QUEUED
        }.forEach { watchedKeys.add(it.key) }
        val visible = watchedKeys.toList().mapNotNull(tasks::get)
            .filter { it.state == Transfer.ACTIVE || it.state == Transfer.QUEUED || it.state == Transfer.PAUSED }
            .sortedBy { it.state == Transfer.PAUSED }.take(12).map { it.key }.toSet()
        (postedKeys - visible).forEach { notifications.cancel(TASK_TAG, it.hashCode()) }
        watchedKeys.toList().forEach { key ->
            val task = tasks[key]
            when {
                task == null -> watchedKeys.remove(key)
                task.state == Transfer.COMPLETE -> {
                    completed[key] = task.title
                    failed.remove(key)
                    watchedKeys.remove(key)
                    notifications.notify(COMPLETED_ID, resultNotification(true, completed))
                }
                task.state == Transfer.FAILED -> {
                    failed[key] = task.title
                    watchedKeys.remove(key)
                    notifications.notify(FAILED_ID, resultNotification(false, failed))
                }
                key in visible -> notifications.notify(TASK_TAG, key.hashCode(), taskNotification(task))
            }
        }
        postedKeys = visible
    }

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "下载进度", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val library = active ?: retained ?: OfflineLibrary.get(this)
        active = library
        retained = library
        try {
            startForeground(NOTIFICATION_ID, notification(library.progress()))
        } catch (_: IllegalStateException) {
            active = null
            stopSelf(startId)
            return START_NOT_STICKY
        }
        running = true
        monitoring?.cancel()
        monitoring = scope.launch {
            if (intent?.action == ACTION_TASK) {
                val key = intent.getStringExtra(EXTRA_KEY).orEmpty()
                val action = intent.getStringExtra(EXTRA_ACTION).orEmpty()
                watchedKeys.add(key)
                library.transferAction(key, action)
                if (action == "cancel") {
                    watchedKeys.remove(key)
                    postedKeys = postedKeys - key
                    notifications.cancel(TASK_TAG, key.hashCode())
                }
            }
            // DownloadManager applies queue changes asynchronously.
            do {
                delay(350)
                try {
                    updateTaskNotifications(library)
                } catch (_: SecurityException) {
                    // Notification permission can be revoked while a task is running.
                }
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
        private const val COMPLETED_ID = 38
        private const val FAILED_ID = 39
        internal const val TASK_TAG = "hanjm-transfer-task"
        internal const val ACTION_TASK = "app.dualdeck.hanjm.TRANSFER_TASK"
        internal const val EXTRA_KEY = "transfer_key"
        internal const val EXTRA_ACTION = "transfer_action"
        private var active: OfflineLibrary? = null
        private var retained: OfflineLibrary? = null
        private val watchedKeys = linkedSetOf<String>()
        private var postedKeys: Set<String> = emptySet()
        @Volatile internal var running = false
            private set

        internal fun releaseForTests(context: Context, library: OfflineLibrary) {
            if (retained !== library) return
            val manager = context.getSystemService(NotificationManager::class.java)
            postedKeys.forEach { manager.cancel(TASK_TAG, it.hashCode()) }
            manager.cancel(COMPLETED_ID)
            manager.cancel(FAILED_ID)
            postedKeys = emptySet()
            watchedKeys.clear()
            retained = null
            if (active === library) active = null
        }

        // Queue operations and service callbacks run on the main thread.
        fun start(context: Context, library: OfflineLibrary, key: String? = null) {
            if (retained !== library) {
                val manager = context.getSystemService(NotificationManager::class.java)
                postedKeys.forEach { manager.cancel(TASK_TAG, it.hashCode()) }
                postedKeys = emptySet()
                watchedKeys.clear()
            }
            retained = library
            key?.let(watchedKeys::add)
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
