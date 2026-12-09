package dev.linuxlator.runtime

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.linuxlator.LinuxlatorApp
import dev.linuxlator.MainActivity
import dev.linuxlator.R
import dev.linuxlator.core.AppLog
import dev.linuxlator.core.NotificationChannels
import dev.linuxlator.data.Container
import dev.linuxlator.data.CreateContainerRequest
import dev.linuxlator.data.ImageSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service for the two long operations:
 *  - INSTALL: download (if needed) -> extract -> provision -> start;
 *  - START/STOP: keep the proot session alive while the app is in background.
 */
class SessionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private var work: Job? = null
    private var currentContainerId: String? = null
    private var currentTitle = "Linuxlator"
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification("Подготовка…", null, null))
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Linuxlator:session")
            ?.apply {
                setReferenceCounted(false)
                acquire()
            }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_INSTALL -> {
                if (!started.compareAndSet(false, true)) return START_NOT_STICKY
                handleInstall(intent)
            }

            ACTION_START -> {
                val containerId = intent.getStringExtra(EXTRA_CONTAINER_ID)
                if (containerId == null || !started.compareAndSet(false, true)) return START_NOT_STICKY
                handleStart(containerId)
            }

            ACTION_STOP -> {
                stopSession()
            }

            ACTION_QUIT -> {
                stopSession()
                stopSelf()
            }

            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        graphSafe()?.runtime?.requestStop()
        work?.cancel()
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    private fun handleInstall(intent: Intent) {
        val imageId = intent.getStringExtra(EXTRA_IMAGE_ID)
        if (imageId == null) {
            stopSelf()
            return
        }
        val request = CreateContainerRequest(
            name = intent.getStringExtra(EXTRA_NAME).orEmpty(),
            ramMb = intent.getIntExtra(EXTRA_RAM, 2048),
            cpuCores = intent.getIntExtra(EXTRA_CPU, 2),
            width = intent.getIntExtra(EXTRA_WIDTH, 1280),
            height = intent.getIntExtra(EXTRA_HEIGHT, 800),
            dpi = intent.getIntExtra(EXTRA_DPI, 120),
            gpu = intent.getStringExtra(EXTRA_GPU) ?: "llvmpipe",
            audioEnabled = intent.getBooleanExtra(EXTRA_AUDIO, true)
        )
        SetupStatus.begin(imageId, "Загрузка образа…")

        work = scope.launch {
            val graph = (application as LinuxlatorApp).graph
            try {
                val image = graph.catalog.findOrLoad(imageId)
                    ?: error("Образ $imageId отсутствует в каталоге")
                currentTitle = "Установка ${image.displayName}"
                val archiveReady = graph.downloads.isReady(image)
                ensureFreeSpace(image, archiveReady)

                if (!archiveReady) {
                    SetupStatus.update(
                        SetupStatus.Phase.DOWNLOADING,
                        "Загрузка ${image.displayName}",
                        0f
                    )
                    graph.downloads.download(image) { bytes, total ->
                        val progress = if (total > 0) bytes.toFloat() / total else 0f
                        SetupStatus.update(
                            SetupStatus.Phase.DOWNLOADING,
                            "Загрузка: ${percent(progress)}",
                            progress
                        )
                        notify("Загрузка ${image.displayName}", progress, null)
                    }
                }

                val archive = graph.downloads.archiveFile(image)
                SetupStatus.update(SetupStatus.Phase.EXTRACTING, "Распаковка rootfs…", -1f)
                notify("Распаковка ${image.displayName}", -1f, null)

                val container = graph.containers.create(image, request, archive, graph.extractor) { extracted ->
                    SetupStatus.update(
                        SetupStatus.Phase.EXTRACTING,
                        "Распаковано ${mb(extracted)}",
                        -1f
                    )
                }
                currentContainerId = container.id

                // Full images from Releases already contain XFCE and the
                // /etc/linuxlator/provisioned marker; running apt again would
                // only waste 10-30 minutes.
                if (!graph.provisioner.isProvisioned(container)) {
                    SetupStatus.update(
                        SetupStatus.Phase.PROVISIONING,
                        "Установка XFCE и компонентов (10–30 минут)…",
                        -1f,
                        container.id
                    )
                    notify("Установка окружения", -1f, container.id)

                    val result = graph.provisioner.provision(container, graph.runtime.builder()) { line ->
                        if (line.isNotBlank()) {
                            SetupStatus.update(SetupStatus.Phase.PROVISIONING, line.take(160), -1f)
                        }
                    }
                    if (!result.success) {
                        reportError("Не удалось установить окружение: ${result.message}")
                        return@launch
                    }
                }
                graph.containers.markProvisioned(container.id)
                SetupStatus.done(container.id)
                AppLog.i("SessionService", "контейнер ${container.id} установлен")
                notify("Установка завершена", 1f, container.id, finished = true)
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            } catch (t: Throwable) {
                AppLog.e("SessionService", "установка не удалась", t)
                reportError(humanInstallError(t))
            }
        }
    }

    /**
     * The archive stays in files/downloads, so the install needs room for both
     * the archive and the unpacked desktop. Failing here is much friendlier
     * than an ENOSPC in the middle of unpacking.
     */
    private fun ensureFreeSpace(image: ImageSpec, archiveReady: Boolean) {
        val required = image.installedSize + if (archiveReady) 0 else image.size
        val available = runCatching {
            StatFs(filesDir.path).availableBytes
        }.getOrNull() ?: return
        if (available < required) {
            throw IOException(
                "Недостаточно места: нужно ${gb(required)}, свободно ${gb(available)}. " +
                    "Освободите место и повторите установку."
            )
        }
    }

    private fun humanInstallError(t: Throwable): String {
        val raw = t.message.orEmpty()
        return when {
            raw.contains("ENOSPC", ignoreCase = true) ->
                "Недостаточно места на диске. Освободите место и повторите установку."
            raw.isNotBlank() -> raw
            else -> "Неизвестная ошибка установки"
        }
    }

    private fun gb(bytes: Long): String =
        "%.1f ГБ".format(bytes / (1024.0 * 1024.0 * 1024.0))

    private fun handleStart(containerId: String) {
        work = scope.launch {
            val graph = (application as LinuxlatorApp).graph
            val container = graph.containers.get(containerId)
            if (container == null) {
                AppLog.e("SessionService", "контейнер $containerId не найден")
                stopSelf()
                return@launch
            }
            currentContainerId = container.id
            currentTitle = "Linux: ${container.name}"
            notify("Запуск ${container.name}", -1f, container.id)
            try {
                startRuntime(container)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                AppLog.e("SessionService", "сессия не запущена", t)
                reportError(t.message ?: "Не удалось запустить сессию")
            }
        }
    }

    private suspend fun startRuntime(container: Container) {
        val graph = (application as LinuxlatorApp).graph
        if (!graph.provisioner.isProvisioned(container)) {
            SetupStatus.update(
                SetupStatus.Phase.PROVISIONING,
                "Первый запуск: установка окружения…",
                -1f,
                container.id
            )
            notify("Установка окружения", -1f, container.id)
            val result = graph.provisioner.provision(container, graph.runtime.builder()) { line ->
                if (line.isNotBlank()) {
                    SetupStatus.update(SetupStatus.Phase.PROVISIONING, line.take(160), -1f)
                }
            }
            if (!result.success) {
                reportError("Установка окружения не удалась: ${result.message}")
                return
            }
            graph.containers.markProvisioned(container.id)
        }

        SetupStatus.update(SetupStatus.Phase.STARTING, "Запуск XFCE…", 1f, container.id)
        notify("Запуск ${container.name}", -1f, container.id)

        val runtime = graph.runtime
        val session = scope.async { runtime.start(container) }
        var runningNotified = false
        while (session.isActive) {
            val phase = runtime.state.value.phase
            if (!runningNotified && phase == ProotRuntime.Phase.RUNNING) {
                runningNotified = true
                SetupStatus.done(container.id)
                notify("Linux работает: ${container.name}", 1f, container.id, running = true)
            }
            if (phase == ProotRuntime.Phase.ERROR) break
            delay(400)
        }

        val ok = session.await()
        val message = runtime.state.value.message
            ?: if (ok) "Сессия завершена" else "Сессия завершилась с ошибкой"
        if (!ok && runtime.state.value.phase == ProotRuntime.Phase.ERROR) {
            SetupStatus.error(message)
        }
        notify(message, -1f, container.id, finished = true)
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun stopSession() {
        work?.cancel()
        graphSafe()?.runtime?.requestStop()
        currentContainerId = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notify(
        text: String,
        progress: Float?,
        containerId: String?,
        running: Boolean = false,
        finished: Boolean = false
    ) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val notification = buildNotification(text, progress, containerId, running, finished)
        manager.notify(NOTIFICATION_ID, notification)
        startForeground(NOTIFICATION_ID, notification)
    }

    private fun buildNotification(
        text: String,
        progress: Float?,
        containerId: String?,
        running: Boolean = false,
        finished: Boolean = false
    ): Notification {
        val contentIntent = if (containerId != null) {
            PendingIntent.getActivity(
                this,
                1,
                MainActivity.openIntent(this, containerId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        val builder = NotificationCompat.Builder(this, NotificationChannels.SESSION)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(currentTitle)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(!finished)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)

        when {
            progress != null && progress in 0f..1f && !running && !finished -> {
                builder.setProgress(100, (progress * 100).toInt().coerceIn(0, 100), false)
            }

            progress == null -> builder.setProgress(0, 0, true)
            progress < 0f -> builder.setProgress(0, 0, true)
        }

        if (running) {
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Остановить",
                PendingIntent.getService(
                    this,
                    2,
                    Intent(this, SessionService::class.java).setAction(ACTION_STOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
        return builder.build()
    }

    private fun reportError(message: String) {
        AppLog.e("SessionService", message)
        SetupStatus.error(message)
        notify(message, -1f, currentContainerId, finished = true)
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun graphSafe(): dev.linuxlator.AppGraph? =
        runCatching { (application as LinuxlatorApp).graph }.getOrNull()

    private fun percent(value: Float): String =
        "${(value.coerceIn(0f, 1f) * 100).toInt()}%"

    private fun mb(bytes: Long): String = "%.1f МБ".format(bytes / (1024.0 * 1024.0))

    companion object {
        private const val NOTIFICATION_ID = 4201
        private const val EXTRA_IMAGE_ID = "image_id"
        private const val EXTRA_CONTAINER_ID = "container_id"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_RAM = "ram"
        private const val EXTRA_CPU = "cpu"
        private const val EXTRA_WIDTH = "width"
        private const val EXTRA_HEIGHT = "height"
        private const val EXTRA_DPI = "dpi"
        private const val EXTRA_GPU = "gpu"
        private const val EXTRA_AUDIO = "audio"

        const val ACTION_INSTALL = "dev.linuxlator.action.INSTALL"
        const val ACTION_START = "dev.linuxlator.action.START"
        const val ACTION_STOP = "dev.linuxlator.action.STOP"
        const val ACTION_QUIT = "dev.linuxlator.action.QUIT"

        fun install(context: Context, imageId: String, request: CreateContainerRequest) {
            val intent = Intent(context, SessionService::class.java)
                .setAction(ACTION_INSTALL)
                .putExtra(EXTRA_IMAGE_ID, imageId)
                .putExtra(EXTRA_NAME, request.name)
                .putExtra(EXTRA_RAM, request.ramMb)
                .putExtra(EXTRA_CPU, request.cpuCores)
                .putExtra(EXTRA_WIDTH, request.width)
                .putExtra(EXTRA_HEIGHT, request.height)
                .putExtra(EXTRA_DPI, request.dpi)
                .putExtra(EXTRA_GPU, request.gpu)
                .putExtra(EXTRA_AUDIO, request.audioEnabled)
            ContextCompat.startForegroundService(context, intent)
        }

        fun start(context: Context, containerId: String) {
            val intent = Intent(context, SessionService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_CONTAINER_ID, containerId)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, SessionService::class.java).setAction(ACTION_STOP)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
