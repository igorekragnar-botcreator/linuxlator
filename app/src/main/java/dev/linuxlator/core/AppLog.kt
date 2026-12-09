package dev.linuxlator.core

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Two sinks: logcat (debug) and files/app.log (shareable).
 * Process output is written separately to containers/<id>/logs/session.log
 * to avoid flooding the UI with apt/xfce noise.
 */
object AppLog {
    private const val MAX_LINES = 400
    private const val MAX_FILE_BYTES = 2L * 1024 * 1024
    private val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    @Volatile
    private var logFile: File? = null
    private val lock = Any()

    fun init(filesDir: File) {
        val dir = File(filesDir, "logs").apply { mkdirs() }
        logFile = File(dir, "app.log")
        if (logFile?.exists() != true) logFile?.createNewFile()
    }

    fun i(tag: String, message: String) = write("I", tag, message)

    fun w(tag: String, message: String) = write("W", tag, message)

    fun e(tag: String, message: String, error: Throwable? = null) {
        val suffix = error?.let { "\n${Log.getStackTraceString(it)}" }.orEmpty()
        write("E", tag, message + suffix)
    }

    private fun write(level: String, tag: String, message: String) {
        when (level) {
            "E" -> Log.e(tag, message)
            "W" -> Log.w(tag, message)
            else -> Log.i(tag, message)
        }
        synchronized(lock) {
            // SimpleDateFormat and the list are not thread safe; format inside.
            val line = "${timestamp.format(Date())} $level/$tag: $message"
            runCatching { appendToFile(line) }
            val current = _lines.value
            _lines.value = (current + line).takeLast(MAX_LINES)
        }
    }

    /** Keeps app.log bounded; long apt sessions and VNC retries add up fast. */
    private fun appendToFile(line: String) {
        val file = logFile ?: return
        if (file.length() > MAX_FILE_BYTES) {
            val previous = File(file.parentFile, "app.log.1")
            previous.delete()
            if (!file.renameTo(previous)) file.delete()
            file.createNewFile()
        }
        file.appendText(line + "\n")
    }

    fun file(): File? = logFile

    fun readAll(): String = synchronized(lock) {
        val file = logFile
        if (file == null) {
            ""
        } else {
            val previous = File(file.parentFile, "app.log.1")
            buildString {
                if (previous.exists()) append(previous.readText())
                if (file.exists()) append(file.readText())
            }
        }
    }
}
