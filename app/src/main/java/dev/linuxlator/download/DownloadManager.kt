package dev.linuxlator.download

import android.content.Context
import dev.linuxlator.core.AppLog
import dev.linuxlator.data.ImageSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class DownloadState(
    val imageId: String,
    val phase: Phase = Phase.IDLE,
    val bytes: Long = 0L,
    val total: Long = 0L,
    val message: String? = null
) {
    val fraction: Float
        get() = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f

    enum class Phase { IDLE, DOWNLOADING, VERIFYING, DONE, ERROR }
}

class DownloadManager(
    private val context: Context
) {
    private val downloadsDir = File(context.filesDir, DOWNLOADS_DIR).apply { mkdirs() }
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val states: StateFlow<Map<String, DownloadState>> = _states.asStateFlow()

    /** DownloadService and SessionService may request the same image at once. */
    private val imageLocks = ConcurrentHashMap<String, Mutex>()

    fun state(imageId: String): DownloadState? = _states.value[imageId]

    fun archiveFile(image: ImageSpec): File =
        File(downloadsDir, image.id + extensionFor(image.format))

    /**
     * Fast check without re-hashing: a complete file of the expected size is
     * considered downloaded, because SHA-256 is checked right after download.
     */
    fun isReady(image: ImageSpec): Boolean {
        val file = archiveFile(image)
        return file.isFile && file.length() == image.size
    }

    fun markReadyIfPresent(image: ImageSpec) {
        if (_states.value[image.id]?.phase == DownloadState.Phase.DONE) return
        if (isReady(image)) {
            setState(
                DownloadState(
                    imageId = image.id,
                    phase = DownloadState.Phase.DONE,
                    bytes = image.size,
                    total = image.size
                )
            )
        }
    }

    suspend fun download(
        image: ImageSpec,
        onProgress: (bytes: Long, total: Long) -> Unit = { _, _ -> }
    ): File {
        // Two writers to one .part file would corrupt the archive.
        val mutex = imageLocks.computeIfAbsent(image.id) { Mutex() }
        mutex.lock()
        try {
            return downloadLocked(image, onProgress)
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun downloadLocked(
        image: ImageSpec,
        onProgress: (bytes: Long, total: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        markReadyIfPresent(image)
        val target = archiveFile(image)
        if (isReady(image)) {
            setState(
                DownloadState(image.id, DownloadState.Phase.DONE, image.size, image.size)
            )
            return@withContext target
        }

        val part = File(downloadsDir, target.name + ".part")
        var existing = if (part.isFile) part.length() else 0L
        if (existing > image.size) {
            part.delete()
            existing = 0L
        }

        setState(
            DownloadState(
                imageId = image.id,
                phase = DownloadState.Phase.DOWNLOADING,
                bytes = existing,
                total = image.size
            )
        )

        try {
            val requestBuilder = Request.Builder()
                .url(image.url)
                .header("User-Agent", "Linuxlator/${dev.linuxlator.BuildConfig.VERSION_NAME}")
            if (existing > 0) requestBuilder.header("Range", "bytes=$existing-")

            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} ${response.message}")
                }
                val body = response.body ?: throw IOException("Пустой ответ сервера")
                var start = existing
                if (response.code == 206) {
                    val contentRange = response.header("Content-Range")
                    val rangeStart = contentRange
                        ?.substringAfter("bytes ", "")
                        ?.substringBefore('-')
                        ?.toLongOrNull()
                    if (rangeStart != null && rangeStart != existing) start = rangeStart
                } else {
                    start = 0L
                }

                val total = if (start > 0) {
                    val rangeTotal = response.header("Content-Range")
                        ?.substringAfter('/', "")
                        ?.toLongOrNull()
                    rangeTotal ?: (start + body.contentLength()).coerceAtLeast(image.size)
                } else {
                    body.contentLength().takeIf { it > 0 } ?: image.size
                }

                RandomAccessFile(part, "rw").use { raf ->
                    raf.seek(start)
                    raf.setLength(start)
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var written = start
                        var lastReport = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            raf.write(buffer, 0, read)
                            written += read
                            if (written - lastReport >= 256 * 1024 || written == total) {
                                lastReport = written
                                setState(
                                    DownloadState(
                                        image.id,
                                        DownloadState.Phase.DOWNLOADING,
                                        written,
                                        total
                                    )
                                )
                                onProgress(written, total)
                            }
                        }
                    }
                }
            }

            setState(
                DownloadState(
                    imageId = image.id,
                    phase = DownloadState.Phase.VERIFYING,
                    bytes = part.length(),
                    total = image.size
                )
            )
            AppLog.i("Download", "проверка SHA-256 для ${image.id}")
            val valid = Sha256.verify(part, image.sha256) { hashed ->
                setState(
                    DownloadState(
                        image.id,
                        DownloadState.Phase.VERIFYING,
                        hashed,
                        part.length()
                    )
                )
                onProgress(hashed, part.length())
            }
            if (!valid) {
                part.delete()
                throw IOException("SHA-256 не совпал. Файл удалён, скачайте заново.")
            }

            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            setState(
                DownloadState(image.id, DownloadState.Phase.DONE, target.length(), target.length())
            )
            AppLog.i("Download", "образ ${image.id} готов: ${target.absolutePath}")
            target
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            AppLog.e("Download", "ошибка загрузки ${image.id}", t)
            setState(
                DownloadState(
                    imageId = image.id,
                    phase = DownloadState.Phase.ERROR,
                    bytes = if (part.isFile) part.length() else 0L,
                    total = image.size,
                    message = t.message ?: "Ошибка загрузки"
                )
            )
            throw t
        }
    }

    private fun setState(state: DownloadState) {
        _states.update { it + (state.imageId to state) }
    }

    companion object {
        const val DOWNLOADS_DIR = "downloads"

        fun extensionFor(format: String): String = when (format.lowercase()) {
            "tar.xz", "txz" -> ".tar.xz"
            "tar.gz", "tgz" -> ".tar.gz"
            "tar.zst", "tzst" -> ".tar.zst"
            "tar" -> ".tar"
            else -> ".tar.xz"
        }
    }
}
