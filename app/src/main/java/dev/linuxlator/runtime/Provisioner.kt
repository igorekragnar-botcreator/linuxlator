package dev.linuxlator.runtime

import android.content.Context
import dev.linuxlator.core.AppLog
import dev.linuxlator.data.Container
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class Provisioner(private val context: Context) {

    data class Result(
        val success: Boolean,
        val exitCode: Int,
        val logFile: File,
        val message: String = ""
    )

    fun isProvisioned(container: Container): Boolean =
        File(rootfs(container), "etc/linuxlator/provisioned").isFile

    /**
     * Copies setup + start scripts into the rootfs. Idempotent; can be called
     * on every start so script updates ship with the APK.
     */
    fun installScripts(container: Container) {
        val rootfs = rootfs(container)
        val binDir = File(rootfs, "usr/local/bin").apply { mkdirs() }
        val profile = container.installProfile.ifBlank { profileFor(container.imageId) }
        require(profile.isNotBlank()) { "Неизвестный профиль установки для ${container.imageName}" }

        copyAsset("setup/$profile.sh", File(binDir, "linuxlator-provision"))
        copyAsset("start-desktop.sh", File(binDir, "linuxlator-start-desktop"))

        File(binDir, "linuxlator-provision").setExecutable(true, false)
        File(binDir, "linuxlator-start-desktop").setExecutable(true, false)

        File(rootfs, "etc/linuxlator").mkdirs()
        // Debian/Ubuntu cloud rootfs often ships /etc/resolv.conf as a symlink
        // into /run/systemd. proot binds the host file onto this path, so it
        // must be a regular file or DNS inside the guest breaks.
        File(rootfs, "etc").mkdirs()
        replaceSymlinkWithFile(File(rootfs, "etc/resolv.conf"))
        replaceSymlinkWithFile(File(rootfs, "etc/hosts"))
        File(rootfs, "tmp").mkdirs()
        runCatching { File(rootfs, "tmp").setReadable(true, false) }
        runCatching { File(rootfs, "tmp").setWritable(true, false) }
        runCatching { File(rootfs, "tmp").setExecutable(true, false) }
        runCatching { File(rootfs, "home/linuxlator").mkdirs() }
    }

    suspend fun provision(
        container: Container,
        builder: ProotCommandBuilder,
        onOutput: (String) -> Unit
    ): Result = withContext(Dispatchers.IO) {
        installScripts(container)
        val logFile = File(context.filesDir, "containers/${container.id}/logs/provision.log")
        logFile.parentFile?.mkdirs()
        logFile.writeText("")

        val command = builder.provisionCommand(container)
        val env = builder.environment(container, provisioning = true)
        AppLog.i("Provision", "запуск: ${command.joinToString(" ")}")

        try {
            val processBuilder = ProcessBuilder(command)
                .directory(context.filesDir)
                .redirectErrorStream(true)
            processBuilder.environment().putAll(env)
            val process = processBuilder.start()

            logFile.outputStream().buffered().use { fileOut ->
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        fileOut.write((line + "\n").toByteArray())
                        onOutput(line)
                    }
                }
            }
            val code = process.waitFor()
            val success = code == 0 && isProvisioned(container)
            if (!success) {
                AppLog.e("Provision", "код $code, marker=${isProvisioned(container)}")
            }
            Result(success, code, logFile, if (success) "Готово" else "Установка завершилась с кодом $code")
        } catch (t: Throwable) {
            AppLog.e("Provision", "не удалось запустить установку", t)
            runCatching { logFile.appendText("\n${t.stackTraceToString()}\n") }
            Result(false, -1, logFile, t.message ?: "Ошибка запуска proot")
        }
    }

    fun rootfs(container: Container): File =
        File(context.filesDir, "containers/${container.id}/rootfs")

    private fun copyAsset(asset: String, target: File) {
        context.assets.open(asset).use { input ->
            target.outputStream().buffered().use { output -> input.copyTo(output) }
        }
    }

    private fun replaceSymlinkWithFile(file: File) {
        if (file.exists() && !Files.isSymbolicLink(file.toPath())) return
        runCatching {
            if (Files.isSymbolicLink(file.toPath())) file.delete()
            file.parentFile?.mkdirs()
            file.createNewFile()
        }.onFailure {
            AppLog.w("Provision", "не удалось подготовить ${file.absolutePath}: ${it.message}")
        }
    }

    private fun profileFor(imageId: String): String = when {
        imageId.startsWith("debian") -> "debian"
        imageId.startsWith("ubuntu") -> "ubuntu"
        imageId.startsWith("arch") -> "arch"
        imageId.startsWith("alpine") -> "alpine"
        else -> ""
    }

    companion object {
        fun waitForMarker(container: Container, file: File, timeoutSeconds: Long = 5): Boolean {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
            while (System.nanoTime() < deadline) {
                if (file.isFile) return true
                Thread.sleep(100)
            }
            return false
        }
    }
}
