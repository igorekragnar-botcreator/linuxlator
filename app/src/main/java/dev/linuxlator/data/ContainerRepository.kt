package dev.linuxlator.data

import android.content.Context
import dev.linuxlator.core.AppLog
import dev.linuxlator.download.ImageExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class ContainerRepository(private val context: Context) {
    private val root = File(context.filesDir, CONTAINERS_DIR)
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    private val _containers = MutableStateFlow<List<Container>>(emptyList())
    val containers: StateFlow<List<Container>> = _containers.asStateFlow()

    init {
        root.mkdirs()
        refresh()
        cleanupOrphans()
    }

    fun refresh() {
        val list = root.listFiles()
            ?.asSequence()
            ?.filter { it.isDirectory }
            ?.mapNotNull { read(it) }
            ?.sortedByDescending { it.createdAt }
            ?.toList()
            .orEmpty()
        _containers.value = list
    }

    fun get(id: String): Container? = _containers.value.firstOrNull { it.id == id }
        ?: root.listFiles()?.firstOrNull { it.name == id }?.let { read(it) }

    fun dir(id: String): File = File(root, id)

    fun rootfs(id: String): File = File(dir(id), "rootfs")

    fun logsDir(id: String): File = File(dir(id), "logs").apply { mkdirs() }

    fun logFile(id: String): File = File(logsDir(id), "session.log")

    fun provisionLogFile(id: String): File = File(logsDir(id), "provision.log")

    suspend fun create(
        image: ImageSpec,
        request: CreateContainerRequest,
        archive: File,
        extractor: ImageExtractor,
        onProgress: (extractedBytes: Long) -> Unit
    ): Container = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val containerDir = File(root, id)
        val rootfs = File(containerDir, "rootfs")
        try {
            rootfs.mkdirs()
            extractor.extract(archive, rootfs, onProgress)
            val container = Container(
                id = id,
                name = request.name.trim().ifEmpty { image.displayName },
                imageId = image.id,
                imageName = image.displayName,
                installProfile = image.installProfile,
                ramMb = request.ramMb,
                cpuCores = request.cpuCores,
                width = request.width,
                height = request.height,
                dpi = request.dpi,
                gpu = request.gpu,
                audioEnabled = request.audioEnabled,
                createdAt = System.currentTimeMillis(),
                installedAt = System.currentTimeMillis()
            )
            write(container)
            refresh()
            AppLog.i("Containers", "создан контейнер ${container.id} (${container.name})")
            container
        } catch (t: Throwable) {
            AppLog.e("Containers", "не удалось создать контейнер", t)
            runCatching { containerDir.deleteRecursively() }
            throw t
        }
    }

    fun update(container: Container) {
        write(container)
        refresh()
    }

    fun markProvisioned(id: String) {
        val current = get(id) ?: return
        if (!current.provisioned) update(current.copy(provisioned = true))
    }

    fun markLaunched(id: String) {
        val current = get(id) ?: return
        update(current.copy(lastLaunchedAt = System.currentTimeMillis()))
    }

    fun delete(id: String): Boolean {
        val removed = dir(id).deleteRecursively()
        refresh()
        return removed
    }

    fun sizeOnDisk(id: String): Long = sizeOf(dir(id))

    fun totalSizeOnDisk(): Long = sizeOf(root)

    private fun read(dir: File): Container? {
        val file = File(dir, "container.json")
        if (!file.isFile) return null
        return runCatching {
            json.decodeFromString(Container.serializer(), file.readText())
        }.onFailure {
            AppLog.w("Containers", "битый container.json в ${dir.name}: ${it.message}")
        }.getOrNull()
    }

    private fun write(container: Container) {
        val dir = dir(container.id)
        dir.mkdirs()
        File(dir, "container.json").writeText(
            json.encodeToString(Container.serializer(), container)
        )
    }

    private fun cleanupOrphans() {
        root.listFiles()?.forEach { child ->
            if (child.isDirectory && !File(child, "container.json").isFile) {
                AppLog.w("Containers", "удаляю незавершённую установку ${child.name}")
                runCatching { child.deleteRecursively() }
            }
        }
    }

    private fun sizeOf(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { sizeOf(it) } ?: 0L
    }

    companion object {
        const val CONTAINERS_DIR = "containers"
    }
}
