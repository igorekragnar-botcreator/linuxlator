package dev.linuxlator

import android.app.Application
import dev.linuxlator.core.AppLog
import dev.linuxlator.core.CrashHandler
import dev.linuxlator.core.NotificationChannels

class LinuxlatorApp : Application() {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        AppLog.init(filesDir)
        AppLog.i("App", "Linuxlator ${BuildConfig.VERSION_NAME} starting")
        NotificationChannels.create(this)
        CrashHandler.install(this)
        graph = AppGraph(this)
    }
}
