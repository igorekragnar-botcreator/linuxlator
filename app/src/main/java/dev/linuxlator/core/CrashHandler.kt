package dev.linuxlator.core

import android.content.Context
import android.content.Intent
import dev.linuxlator.ui.error.CrashActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

class CrashHandler private constructor(private val context: Context) :
    Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = File(context.filesDir, "logs/crash-$stamp.txt").apply { parentFile?.mkdirs() }
        runCatching {
            file.writeText(
                buildString {
                    appendLine("Linuxlator crash report")
                    appendLine("time: ${Date()}")
                    appendLine("thread: ${thread.name}")
                    appendLine("device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                    appendLine("sdk: ${android.os.Build.VERSION.SDK_INT}")
                    appendLine("abis: ${android.os.Build.SUPPORTED_ABIS.joinToString()}")
                    appendLine()
                    appendLine(android.util.Log.getStackTraceString(throwable))
                    appendLine()
                    appendLine("--- app.log ---")
                    appendLine(AppLog.readAll())
                }
            )
        }
        AppLog.e("Crash", "Uncaught exception in ${thread.name}", throwable)

        runCatching {
            val intent = Intent(context, CrashActivity::class.java)
                .putExtra(CrashActivity.EXTRA_LOG_PATH, file.absolutePath)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            context.startActivity(intent)
        }

        android.os.Process.killProcess(android.os.Process.myPid())
        exitProcess(10)
    }

    companion object {
        fun install(context: Context) {
            val handler = CrashHandler(context.applicationContext)
            Thread.setDefaultUncaughtExceptionHandler(handler)
        }
    }
}
