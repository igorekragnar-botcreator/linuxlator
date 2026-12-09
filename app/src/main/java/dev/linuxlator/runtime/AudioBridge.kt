package dev.linuxlator.runtime

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import dev.linuxlator.core.AppLog
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * PulseAudio writes raw s16le 44100 stereo into a FIFO inside the rootfs.
 * We read it from the Android side and stream it to AudioTrack.
 *
 * This is intentionally simple: no resampling, no mixing. The guest is
 * configured to 44100/2ch/s16le by the setup scripts.
 */
class AudioBridge(private val fifo: File) {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null
    private var track: AudioTrack? = null

    @Volatile
    private var input: InputStream? = null

    fun start() {
        if (running.compareAndSet(false, true).not()) return
        thread = Thread({ waitForFifoThenLoop() }, "linuxlator-audio").apply {
            isDaemon = true
            start()
        }
        AppLog.i("Audio", "аудиомост запущен: ${fifo.absolutePath}")
    }

    /**
     * start-desktop.sh creates the FIFO after proot has already started, so a
     * plain exists() check here would race with the guest and silently disable
     * audio. Poll for a short while instead.
     */
    private fun waitForFifoThenLoop() {
        var waited = 0
        while (running.get() && !fifo.exists() && waited < FIFO_WAIT_MS) {
            try {
                Thread.sleep(200)
            } catch (e: InterruptedException) {
                return
            }
            waited += 200
        }
        if (!running.get()) return
        if (!fifo.exists()) {
            AppLog.w("Audio", "FIFO ${fifo.absolutePath} не появился — звук выключен")
            running.set(false)
            return
        }
        loop()
    }

    fun stop() {
        running.set(false)
        runCatching { input?.close() }
        input = null
        runCatching { track?.pause() }
        runCatching { track?.flush() }
        runCatching { track?.release() }
        track = null
        thread?.interrupt()
        thread = null
    }

    private fun loop() {
        val minBuffer = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = if (minBuffer > 0) minBuffer * 2 else 32 * 1024
        val localTrack = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.onFailure { AppLog.e("Audio", "AudioTrack не создан", it) }.getOrNull() ?: return

        track = localTrack
        localTrack.play()
        val buffer = ByteArray(4096)
        try {
            FileInputStream(fifo).use { stream ->
                input = stream
                while (running.get()) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    if (read > 0) localTrack.write(buffer, 0, read)
                }
            }
        } catch (t: Throwable) {
            if (running.get()) AppLog.w("Audio", "поток звука остановлен: ${t.message}")
        } finally {
            input = null
            runCatching { localTrack.pause() }
            runCatching { localTrack.flush() }
            runCatching { localTrack.release() }
            if (track === localTrack) track = null
        }
    }

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val FIFO_WAIT_MS = 20_000
        const val CHANNEL_MASK = AudioFormat.CHANNEL_OUT_STEREO
        const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
    }
}
