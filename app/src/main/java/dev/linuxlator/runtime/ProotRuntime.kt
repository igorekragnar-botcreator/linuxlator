package dev.linuxlator.runtime

import android.content.Context
import dev.linuxlator.core.AppLog
import dev.linuxlator.data.Container
import dev.linuxlator.data.ContainerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the single active proot session. The proot process lives in the same
 * network namespace as Android, so x11vnc inside the rootfs is reachable on
 * 127.0.0.1:5900 without any port forwarding.
 */
class ProotRuntime(
    private val context: Context,
    private val containers: ContainerRepository,
    private val provisioner: Provisioner
) {
    enum class Phase { IDLE, STARTING, RUNNING, STOPPING, ERROR }

    data class SessionState(
        val phase: Phase = Phase.IDLE,
        val containerId: String? = null,
        val message: String? = null,
        val logLines: List<String> = emptyList()
    ) {
        val active: Boolean get() = phase == Phase.STARTING || phase == Phase.RUNNING || phase == Phase.STOPPING
    }

    private val builder = ProotCommandBuilder(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    @Volatile
    private var process: Process? = null

    @Volatile
    private var audio: AudioBridge? = null

    @Volatile
    private var stopping = false

    private var readerJob: Job? = null

    val isRunning: Boolean
        get() = _state.value.phase == Phase.RUNNING

    fun runningContainerId(): String? = _state.value.containerId

    /**
     * Runs provisioning when the marker is missing, then starts the desktop
     * script. Suspends until the session ends.
     */
    suspend fun start(container: Container): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val current = _state.value
            if (current.phase == Phase.RUNNING && current.containerId == container.id) return@withContext true
            if (current.active) {
                AppLog.w("Runtime", "останавливаю предыдущую сессию ${current.containerId}")
                stopInternal()
            }
            stopping = false
        }

        _state.value = SessionState(
            phase = Phase.STARTING,
            containerId = container.id,
            message = "Подготовка контейнера…"
        )

        try {
            provisioner.installScripts(container)

            if (!provisioner.isProvisioned(container)) {
                _state.update { it.copy(message = "Первый запуск: установка XFCE и компонентов…") }
                AppLog.i("Runtime", "provisioning ${container.id}")
                val result = provisioner.provision(container, builder) { line ->
                    appendLog(line)
                }
                if (!result.success) {
                    fail("Установка окружения не удалась: ${result.message}")
                    return@withContext false
                }
                containers.markProvisioned(container.id)
            }

            if (stopping) {
                _state.value = SessionState(Phase.IDLE, message = "Остановлено")
                return@withContext false
            }

            val command = builder.sessionCommand(container)
            val environment = builder.environment(container, provisioning = false)
            val logFile = containers.logFile(container.id)
            logFile.parentFile?.mkdirs()
            synchronized(lock) { logFile.writeText("") }

            AppLog.i("Runtime", "запуск ${command.joinToString(" ")}")
            val processBuilder = ProcessBuilder(command)
                .directory(context.filesDir)
                .redirectErrorStream(true)
            processBuilder.environment().putAll(environment)
            val started = processBuilder.start()
            process = started

            if (stopping) {
                started.destroy()
            }

            _state.update {
                it.copy(
                    phase = Phase.RUNNING,
                    message = "Сессия запущена",
                    logLines = (it.logLines + "proot: $started").takeLast(MAX_LOG_LINES)
                )
            }

            readerJob = scope.launch { readOutput(started, logFile) }

            if (container.audioEnabled) {
                startAudio(container)
            }

            val exit = started.waitFor()
            val wasStopping = stopping
            readerJob?.join()

            audio?.stop()
            audio = null
            process = null

            if (wasStopping) {
                _state.value = SessionState(Phase.IDLE, message = "Сессия остановлена")
                AppLog.i("Runtime", "сессия ${container.id} остановлена")
                true
            } else {
                val failed = exit != 0
                _state.value = SessionState(
                    phase = if (failed) Phase.ERROR else Phase.IDLE,
                    containerId = container.id,
                    message = if (failed) "proot завершился с кодом $exit" else "Сессия завершена",
                    logLines = _state.value.logLines
                )
                AppLog.w("Runtime", "proot exit=$exit")
                !failed
            }
        } catch (t: Throwable) {
            if (stopping) {
                _state.value = SessionState(Phase.IDLE, message = "Сессия остановлена")
                true
            } else {
                fail(t.message ?: "Не удалось запустить proot")
                false
            }
        } finally {
            process = null
        }
    }

    suspend fun stop() = withContext(Dispatchers.IO) {
        stopInternal()
    }

    /** Fire-and-forget variant for Service.onDestroy. */
    fun requestStop() {
        audio?.stop()
        audio = null
        stopping = true
        val current = process
        process = null
        runCatching { current?.destroy() }
    }

    private fun stopInternal() {
        stopping = true
        _state.update { it.copy(phase = Phase.STOPPING, message = "Останавливаю…") }
        audio?.stop()
        audio = null
        val current = process
        if (current != null) {
            current.destroy()
            if (!current.waitFor(5, TimeUnit.SECONDS)) {
                current.destroyForcibly()
                current.waitFor(3, TimeUnit.SECONDS)
            }
        }
        process = null
    }

    private fun startAudio(container: Container) {
        val fifo = File(containers.rootfs(container.id), "tmp/pulse-sink.raw")
        val bridge = AudioBridge(fifo)
        audio = bridge
        bridge.start()
    }

    private fun readOutput(process: Process, logFile: File) {
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    appendLog(line)
                    synchronized(lock) {
                        runCatching { logFile.appendText(line + "\n") }
                    }
                }
            }
        } catch (t: Throwable) {
            if (!stopping) AppLog.w("Runtime", "чтение вывода остановлено: ${t.message}")
        }
    }

    private fun appendLog(line: String) {
        val trimmed = line.trimEnd()
        if (trimmed.isEmpty()) return
        _state.update { it.copy(logLines = (it.logLines + trimmed).takeLast(MAX_LOG_LINES)) }
    }

    private fun fail(message: String) {
        AppLog.e("Runtime", message)
        _state.update { it.copy(phase = Phase.ERROR, message = message) }
    }

    fun builder(): ProotCommandBuilder = builder

    fun logFile(containerId: String): File = containers.logFile(containerId)

    private companion object {
        const val MAX_LOG_LINES = 400
    }
}
