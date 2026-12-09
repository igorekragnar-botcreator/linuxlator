package dev.linuxlator.download

import java.io.File
import java.security.MessageDigest

object Sha256 {
    fun hash(file: File, onProgress: ((Long) -> Unit)? = null): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        file.inputStream().buffered(1 shl 16).use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
                total += read
                onProgress?.invoke(total)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun verify(
        file: File,
        expected: String,
        onProgress: ((Long) -> Unit)? = null
    ): Boolean {
        val normalized = expected.trim().lowercase()
        if (!normalized.matches(Regex("[0-9a-f]{64}"))) return false
        return hash(file, onProgress).equals(normalized, ignoreCase = true)
    }
}
