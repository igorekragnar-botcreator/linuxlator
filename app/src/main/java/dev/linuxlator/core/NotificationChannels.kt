package dev.linuxlator.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

object NotificationChannels {
    const val DOWNLOADS = "downloads"
    const val SESSION = "session"

    fun create(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val downloads = NotificationChannel(
            DOWNLOADS,
            "Загрузка образов",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Прогресс скачивания rootfs"
            setShowBadge(false)
        }
        val session = NotificationChannel(
            SESSION,
            "Linux-сессия",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Запущенный контейнер"
            setShowBadge(false)
        }
        manager.createNotificationChannels(listOf(downloads, session))
    }
}
