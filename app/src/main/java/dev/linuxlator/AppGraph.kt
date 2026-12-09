package dev.linuxlator

import android.content.Context
import dev.linuxlator.data.CatalogRepository
import dev.linuxlator.data.ContainerRepository
import dev.linuxlator.data.SettingsRepository
import dev.linuxlator.download.DownloadManager
import dev.linuxlator.download.ImageExtractor
import dev.linuxlator.runtime.ProotRuntime
import dev.linuxlator.runtime.Provisioner

class AppGraph(context: Context) {
    val appContext: Context = context.applicationContext
    val settings = SettingsRepository(appContext)
    val catalog = CatalogRepository(appContext, settings)
    val containers = ContainerRepository(appContext)
    val extractor = ImageExtractor()
    val downloads = DownloadManager(appContext)
    val provisioner = Provisioner(appContext)
    val runtime = ProotRuntime(appContext, containers, provisioner)
}
