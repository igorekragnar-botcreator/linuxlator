package dev.linuxlator.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Sha256Test {

    @Test
    fun `hash matches the known abc vector`() {
        val file = Files.createTempFile("linuxlator", ".txt").toFile()
        try {
            file.writeText("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Sha256.hash(file)
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun `hash matches the empty file vector`() {
        val file = Files.createTempFile("linuxlator", ".empty").toFile()
        try {
            assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                Sha256.hash(file)
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun `verify accepts a matching hash and rejects a wrong one`() {
        val file = Files.createTempFile("linuxlator", ".bin").toFile()
        try {
            file.writeBytes(ByteArray(1024) { (it % 251).toByte() })
            val hash = Sha256.hash(file)
            assertTrue(Sha256.verify(file, hash))
            assertTrue(Sha256.verify(file, hash.uppercase()))
            assertFalse(Sha256.verify(file, "0".repeat(64)))
            assertFalse(Sha256.verify(file, "not-a-hash"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `progress callback reaches the file size`() {
        val file = Files.createTempFile("linuxlator", ".progress").toFile()
        try {
            file.writeBytes(ByteArray(300_000) { 1 })
            var last = 0L
            Sha256.hash(file) { last = it }
            assertEquals(300_000L, last)
        } finally {
            file.delete()
        }
    }
}
