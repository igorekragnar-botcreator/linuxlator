package dev.linuxlator.runtime

import android.content.Context
import dev.linuxlator.data.Container
import java.io.File

/**
 * Builds proot invocations. The heavy lifting (Xvfb, x11vnc, PulseAudio,
 * XFCE) happens inside the guest rootfs via /usr/local/bin/linuxlator-*.
 */
class ProotCommandBuilder(private val context: Context) {

    fun rootfs(container: Container): File =
        File(context.filesDir, "containers/${container.id}/rootfs")

    fun provisionCommand(container: Container): List<String> =
        baseCommand(container, fakeRoot = true, fakeId = null) +
            listOf("/bin/sh", "/usr/local/bin/linuxlator-provision")

    fun sessionCommand(container: Container): List<String> =
        baseCommand(container, fakeRoot = false, fakeId = readUidGid(container)) +
            listOf(
                "/bin/bash",
                "-lc",
                "exec /usr/local/bin/linuxlator-start-desktop"
            )

    fun environment(container: Container, provisioning: Boolean): Map<String, String> {
        val runtime = RuntimeAssets.ensureExtracted(context)
        val common = linkedMapOf(
            "PROOT_TMP_DIR" to RuntimeAssets.tmpDir(context).absolutePath,
            "PROOT_LOADER" to File(runtime, "loader").absolutePath,
            "LD_LIBRARY_PATH" to runtime.absolutePath,
            "TERM" to "xterm-256color",
            "LANG" to "C.UTF-8",
            "LC_ALL" to "C.UTF-8",
            // Android sets TMPDIR to its own cache dir, which does not exist
            // inside the guest. Debian maintainer scripts (dictionaries-common)
            // then fail with "Cannot make temporary directory".
            "TMPDIR" to "/tmp",
            "TMP" to "/tmp",
            "TEMP" to "/tmp"
        )
        if (provisioning) {
            common["HOME"] = "/root"
            common["USER"] = "root"
            common["DEBIAN_FRONTEND"] = "noninteractive"
        } else {
            common["HOME"] = "/home/linuxlator"
            common["USER"] = "linuxlator"
            common["LOGNAME"] = "linuxlator"
            common["DISPLAY"] = ":0"
            common["PULSE_SERVER"] = "tcp:127.0.0.1:4713"
            common["XDG_RUNTIME_DIR"] = "/tmp/runtime-linuxlator"
            common["LL_WIDTH"] = container.width.toString()
            common["LL_HEIGHT"] = container.height.toString()
            common["LL_DPI"] = container.dpi.toString()
            common["LL_RAM_MB"] = container.ramMb.toString()
            common["LL_CPU_CORES"] = container.cpuCores.toString()
            common["LL_AUDIO"] = if (container.audioEnabled) "1" else "0"
            common["LIBGL_ALWAYS_SOFTWARE"] = "1"
            common["GALLIUM_DRIVER"] = "llvmpipe"
            common["MESA_LOADER_DRIVER_OVERRIDE"] = "llvmpipe"
        }
        return common
    }

    fun uidGid(container: Container): String = readUidGid(container)

    private fun baseCommand(
        container: Container,
        fakeRoot: Boolean,
        fakeId: String?
    ): List<String> {
        val runtime = RuntimeAssets.ensureExtracted(context)
        val rootfs = rootfs(container)
        require(File(rootfs, "bin").exists() || File(rootfs, "usr").exists()) {
            "Rootfs контейнера не распакован"
        }
        val workDir = if (fakeRoot) "/root" else "/home/linuxlator"
        val command = mutableListOf<String>()
        command += File(runtime, "proot").absolutePath
        command += "--kill-on-exit"
        command += "--link2symlink"
        if (fakeRoot) {
            command += "-0"
        }
        if (fakeId != null) {
            command += "-i"
            command += fakeId
        }
        command += "-r"
        command += rootfs.absolutePath
        command += "-w"
        command += workDir
        command += "-b"
        command += "/dev"
        command += "-b"
        command += "/proc"
        command += "-b"
        command += "/sys"
        command += "-b"
        command += "${RuntimeAssets.resolvConf(context).absolutePath}:/etc/resolv.conf"
        command += "-b"
        command += "${RuntimeAssets.hostsFile(context).absolutePath}:/etc/hosts"
        command += "-b"
        command += "${RuntimeAssets.shmDir(context).absolutePath}:/dev/shm"
        return command
    }

    private fun readUidGid(container: Container): String {
        val file = File(rootfs(container), "etc/linuxlator/uid")
        val value = runCatching { file.readText().trim() }.getOrNull()
        return if (value != null && Regex("^\\d+:\\d+$").matches(value)) {
            value
        } else {
            "1000:1000"
        }
    }

}
