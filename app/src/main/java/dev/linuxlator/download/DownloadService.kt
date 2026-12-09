package dev.linuxlator.download

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.linuxlator.LinuxlatorApp
import dev.linuxlator.MainActivity
import dev.linuxlator.R
import dev.linuxlator.core.AppLog
import dev.linuxlator.core.NotificationChannels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private var job: Job? = null
    private var title = "Загрузка образа"
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification(null))
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Linuxlator:download")
            ?.apply {
                setReferenceCounted(false)
                acquire()
            }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val imageId = intent?.getStringExtra(EXTRA_IMAGE_ID)
        if (imageId == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started.compareAndSet(false, true)) return START_NOT_STICKY

        val graph = (application as LinuxlatorApp).graph
        job = scope.launch {
            val image = runCatching { graph.catalog.findOrLoad(imageId) }.getOrNull()
            if (image == null) {
                AppLog.e("DownloadService", "образ $imageId не найден в каталоге")
                stopSelf()
                return@launch
            }
            title = "Загрузка ${image.displayName}"
            try {
                graph.downloads.download(image) { bytes, total ->
                    updateNotification(image.displayName, bytes, total, null)
                }
            } catch (_: Throwable) {
                // Error is already exposed through DownloadManager.states.
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateNotification(name: String, bytes: Long, total: Long, error: String?) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(Progress(name, bytes, total, error)))
        if (error != null) {
            AppLog.w("DownloadService", error)
        }
    }

    private fun buildNotification(progress: Progress?): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, NotificationChannels.DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setOngoing(progress != null)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)

        if (progress != null) {
            if (progress.error != null) {
                builder.setContentText(progress.error)
                    .setProgress(0, 0, false)
                    .setOngoing(false)
            } else if (progress.total > 0) {
                val percent = ((progress.bytes * 100) / progress.total).coerceIn(0, 100)
                builder.setProgress(100, percent.toInt(), false)
                    .setContentText("${formatMb(progress.bytes)} из ${formatMb(progress.total)}")
            } else {
                builder.setProgress(0, 0, true)
                    .setContentText("Подготовка…")
            }
        } else {
            builder.setProgress(0, 0, true)
                .setContentText("Подготовка…")
        }
        return builder.build()
    }

    private fun formatMb(bytes: Long): String =
        "%.1f МБ".format(bytes / (1024.0 * 1024.0))

    private data class Progress(
        val name: String,
        val bytes: Long,
        val total: Long,
        val error: String?
    )

    companion object {
        private const val EXTRA_IMAGE_ID = "image_id"
        private const val NOTIFICATION_ID = 4101
        private const val CHANNEL_ID = NotificationChannels.DOWNLOADS

        fun start(context: Context, imageId: String) {
            val intent = Intent(context, DownloadService::class.java)
                .putExtra(EXTRA_IMAGE_ID, imageId)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
