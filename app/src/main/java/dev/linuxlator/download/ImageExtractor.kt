package dev.linuxlator.download

import dev.linuxlator.core.AppLog
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.util.Locale

/**
 * Safe tar extractor for rootfs archives.
 *
 * Security rules:
 *  - entry paths must stay inside the destination directory (no zip-slip);
 *  - symlink targets are written verbatim: absolute targets like /usr/bin/x
 *    must stay absolute, because proot resolves them inside the rootfs;
 *  - device nodes and FIFOs are skipped: proot binds Android's /dev anyway;
 *  - hard links are created inside the destination, with copy fallback.
 */
class ImageExtractor {

    fun extract(
        archive: File,
        destination: File,
        onProgress: (extractedBytes: Long) -> Unit = {}
    ) {
        require(archive.isFile) { "Архив не найден: ${archive.absolutePath}" }
        destination.mkdirs()
        val base = destination.canonicalFile
        var extracted = 0L
        var lastReport = 0L

        openStream(archive).use { compressed ->
            TarArchiveInputStream(BufferedInputStream(compressed, BUFFER_SIZE)).use { tar ->
                while (true) {
                    val entry = tar.nextEntry ?: break
                    val target = resolveSafely(base, entry.name)
                        ?: throw SecurityException("Небезопасный путь в архиве: ${entry.name}")

                    when {
                        entry.isDirectory -> {
                            target.mkdirs()
                            applyMode(target, entry)
                        }

                        entry.isSymbolicLink -> {
                            target.parentFile?.mkdirs()
                            deleteExisting(target)
                            try {
                                Files.createSymbolicLink(target.toPath(), Paths.get(entry.linkName))
                            } catch (t: Throwable) {
                                AppLog.w(
                                    "Extractor",
                                    "symlink ${entry.name} -> ${entry.linkName} создан как файл: ${t.message}"
                                )
                                target.writeText("")
                                applyMode(target, entry)
                            }
                        }

                        entry.isLink -> {
                            target.parentFile?.mkdirs()
                            deleteExisting(target)
                            val linkTarget = resolveSafely(base, entry.linkName)
                            if (linkTarget != null && linkTarget.isFile) {
                                runCatching {
                                    Files.createLink(target.toPath(), linkTarget.toPath())
                                }.onFailure {
                                    runCatching {
                                        Files.copy(
                                            linkTarget.toPath(),
                                            target.toPath(),
                                            StandardCopyOption.REPLACE_EXISTING
                                        )
                                    }
                                }
                            } else {
                                AppLog.w("Extractor", "жёсткая ссылка без цели: ${entry.name}")
                            }
                            applyMode(target, entry)
                        }

                        entry.isFile -> {
                            target.parentFile?.mkdirs()
                            deleteExisting(target)
                            target.outputStream().buffered(BUFFER_SIZE).use { output ->
                                tar.copyTo(output, BUFFER_SIZE)
                            }
                            applyMode(target, entry)
                            target.setLastModified(entry.modTime.time)
                            extracted += entry.size.coerceAtLeast(0)
                            if (extracted - lastReport >= REPORT_STEP) {
                                lastReport = extracted
                                onProgress(extracted)
                            }
                        }

                        else -> {
                            AppLog.w(
                                "Extractor",
                                "пропущен специальный файл ${entry.name} (mode=${entry.mode.toString(8)})"
                            )
                        }
                    }
                }
            }
        }
        onProgress(extracted)
        AppLog.i("Extractor", "распаковано $extracted байт в ${base.absolutePath}")
    }

    private fun openStream(archive: File): InputStream {
        val raw = BufferedInputStream(archive.inputStream(), BUFFER_SIZE)
        val name = archive.name.lowercase(Locale.US)
        return when {
            name.endsWith(".tar.gz") || name.endsWith(".tgz") ->
                GzipCompressorInputStream(raw)
            name.endsWith(".tar.xz") || name.endsWith(".txz") ->
                XZCompressorInputStream(raw)
            name.endsWith(".tar.zst") || name.endsWith(".tzst") ->
                ZstdCompressorInputStream(raw)
            else -> {
                raw.close()
                throw IllegalArgumentException("Неподдерживаемый формат архива: ${archive.name}")
            }
        }
    }

    /** Returns null when the entry escapes the destination. */
    private fun resolveSafely(base: File, entryName: String): File? {
        val normalized = entryName.replace('\\', '/')
        if (normalized.startsWith("/") || WINDOWS_DRIVE.containsMatchIn(normalized)) return null
        val candidate = File(base, normalized)
        val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        val basePath = base.path
        return if (canonical.path == basePath || canonical.path.startsWith(basePath + File.separator)) {
            candidate
        } else {
            null
        }
    }

    private fun deleteExisting(target: File) {
        if (target.exists() || Files.isSymbolicLink(target.toPath())) {
            runCatching { Files.deleteIfExists(target.toPath()) }
        }
    }

    private fun applyMode(target: File, entry: TarArchiveEntry) {
        val mode = entry.mode
        if (mode and 0b001_001_001 != 0) target.setExecutable(true, false)
        if (mode and 0b000_010_000 != 0) target.setWritable(true, true)
        if (entry.isDirectory) target.setReadable(true, false)
    }

    private companion object {
        const val BUFFER_SIZE = 1 shl 16
        const val REPORT_STEP = 32L * 1024 * 1024
        val WINDOWS_DRIVE = Regex("^[A-Za-z]:")
    }
}
