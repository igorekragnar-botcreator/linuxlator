package dev.linuxlator.vnc

import android.graphics.Bitmap
import android.os.Looper
import dev.linuxlator.core.AppLog
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

/**
 * Minimal RFB 3.8 client: no auth (x11vnc -nopw), Raw and CopyRect
 * encodings, DesktopSize pseudo-encoding, 32bpp ARGB output.
 *
 * [run] blocks until the socket is closed or the server disconnects. All
 * mutating calls ([sendPointer], [sendKey], [sendText]) are serialized on the
 * output stream. Calls made from the Android main thread are queued to a
 * dedicated writer thread, because a socket write on the main thread throws
 * [android.os.NetworkOnMainThreadException].
 */
class VncClient(
    private val host: String = "127.0.0.1",
    private val port: Int = 5900,
    private val listener: Listener,
    /** Retries during guest boot must not flood the shared log. */
    private val quietFailures: Boolean = false
) {
    interface Listener {
        fun onConnecting()
        fun onConnected(width: Int, height: Int)
        fun onFrame()
        fun onDisconnected(reason: String)
    }

    @Volatile
    var bitmap: Bitmap? = null
        private set

    /** True if the current [run] reached ServerInit at least once. */
    @Volatile
    var wasConnected = false
        private set

    @Volatile
    private var running = false

    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    private var width = 0
    private var height = 0
    private var pixels: IntArray = IntArray(0)
    private var outputLock = Any()

    /**
     * Touch and keyboard events arrive on the Android main thread, where a
     * socket write throws NetworkOnMainThreadException. All writes from the
     * main thread go through this single writer to keep RFB message order.
     */
    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "linuxlator-vnc-writer").apply { isDaemon = true }
    }

    fun run() {
        running = true
        listener.onConnecting()
        try {
            connect()
            listener.onConnected(width, height)
            loop()
        } catch (t: Throwable) {
            if (running) {
                val reason = t.message ?: t.javaClass.simpleName
                if (!quietFailures) AppLog.w("VNC", "соединение закрыто: $reason")
                listener.onDisconnected(reason)
            }
        } finally {
            closeQuietly()
            running = false
        }
    }

    fun close() {
        running = false
        runCatching { writer.shutdownNow() }
        closeQuietly()
    }

    private fun connect() {
        val s = Socket()
        s.tcpNoDelay = true
        s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        s.soTimeout = 0
        socket = s
        input = DataInputStream(BufferedInputStream(s.getInputStream()))
        output = DataOutputStream(BufferedOutputStream(s.getOutputStream()))

        val serverVersion = ByteArray(12)
        input!!.readFully(serverVersion)
        val version = String(serverVersion, Charsets.US_ASCII)
        AppLog.i("VNC", "сервер: ${version.trim()}")
        if (!version.startsWith("RFB 003.")) error("Не RFB-сервер: $version")

        val minor = version.substring(8, 11).toIntOrNull() ?: 0
        if (minor < 8) error("Нужен RFB 3.8, сервер предлагает ${version.trim()}")
        sendVersion()

        val securityType = negotiateSecurity()
        if (securityType != SEC_NONE) error("Требуется пароль VNC, MVP поддерживает только -nopw")
        sendClientInit()
        readServerInit()
        wasConnected = true
    }

    private fun sendVersion() {
        write { it.write("RFB 003.008\n".toByteArray(Charsets.US_ASCII)) }
    }

    private fun negotiateSecurity(): Int {
        val count = input!!.readUnsignedByte()
        if (count == 0) {
            val reason = readString()
            error("Сервер отказал: $reason")
        }
        val types = IntArray(count) { input!!.readUnsignedByte() }
        AppLog.i("VNC", "security types: ${types.joinToString()}")
        if (types.contains(SEC_NONE)) {
            write { it.writeByte(SEC_NONE) }
            val result = input!!.readInt()
            if (result != 0) error("SecurityResult=$result: ${readString()}")
            return SEC_NONE
        }
        return types.firstOrNull() ?: -1
    }

    private fun sendClientInit() {
        write { it.writeByte(1) } // shared
    }

    private fun readServerInit() {
        width = input!!.readUnsignedShort()
        height = input!!.readUnsignedShort()
        val pixelFormat = ByteArray(16)
        input!!.readFully(pixelFormat)
        val name = readString()
        AppLog.i("VNC", "framebuffer ${width}x$height «$name»")
        ensureBitmap(width, height)
        sendPixelFormat()
        sendEncodings()
        sendUpdateRequest(incremental = false)
    }

    private fun sendPixelFormat() = write { out ->
        out.writeByte(0) // SetPixelFormat
        out.writeByte(0)
        out.writeByte(0)
        out.writeByte(0)
        out.writeByte(32) // bits per pixel
        out.writeByte(24) // depth
        out.writeByte(0) // little endian
        out.writeByte(1) // true colour
        out.writeShort(255) // red max
        out.writeShort(255) // green max
        out.writeShort(255) // blue max
        out.writeByte(16) // red shift
        out.writeByte(8) // green shift
        out.writeByte(0) // blue shift
        out.writeByte(0)
        out.writeByte(0)
        out.writeByte(0)
    }

    private fun sendEncodings() = write { out ->
        out.writeByte(2) // SetEncodings
        out.writeByte(0)
        out.writeShort(3)
        out.writeInt(ENC_RAW)
        out.writeInt(ENC_COPY_RECT)
        out.writeInt(ENC_DESKTOP_SIZE)
    }

    private fun sendUpdateRequest(incremental: Boolean) = write { out ->
        out.writeByte(3) // FramebufferUpdateRequest
        out.writeByte(if (incremental) 1 else 0)
        out.writeShort(0)
        out.writeShort(0)
        out.writeShort(width)
        out.writeShort(height)
    }

    fun sendPointer(x: Int, y: Int, buttonMask: Int) {
        if (!running || width <= 0 || height <= 0) return
        write { out ->
            out.writeByte(5) // PointerEvent
            out.writeByte(buttonMask and 0xFF)
            out.writeShort(x.coerceIn(0, width - 1))
            out.writeShort(y.coerceIn(0, height - 1))
        }
    }

    fun sendKey(keysym: Int, down: Boolean) {
        if (!running) return
        write { out ->
            out.writeByte(4) // KeyEvent
            out.writeByte(if (down) 1 else 0)
            out.writeShort(0)
            out.writeInt(keysym)
        }
    }

    private fun loop() {
        val source = input ?: return
        while (running) {
            when (val type = source.readUnsignedByte()) {
                MSG_FRAMEBUFFER_UPDATE -> readFramebufferUpdate(source)
                MSG_SET_COLOUR_MAP -> {
                    skip(source, 3) // padding + first-colour
                    val count = source.readUnsignedShort()
                    skip(source, count * 6)
                }

                MSG_BELL -> Unit
                MSG_SERVER_CUT_TEXT -> {
                    skip(source, 3)
                    val length = source.readInt()
                    skip(source, length)
                }

                else -> error("Неизвестный тип сообщения RFB: $type")
            }
        }
    }

    private fun readFramebufferUpdate(source: DataInputStream) {
        source.readUnsignedByte() // padding
        val rects = source.readUnsignedShort()
        var needFullUpdate = false

        repeat(rects) {
            val x = source.readUnsignedShort()
            val y = source.readUnsignedShort()
            val w = source.readUnsignedShort()
            val h = source.readUnsignedShort()
            val encoding = source.readInt()

            when (encoding) {
                ENC_RAW -> readRaw(source, x, y, w, h)
                ENC_COPY_RECT -> {
                    val srcX = source.readUnsignedShort()
                    val srcY = source.readUnsignedShort()
                    copyRect(srcX, srcY, x, y, w, h)
                }

                ENC_DESKTOP_SIZE -> {
                    resize(w, h)
                    needFullUpdate = true
                }

                else -> error("Неподдерживаемое кодирование VNC: $encoding")
            }
        }

        if (needFullUpdate) {
            sendUpdateRequest(incremental = false)
        } else {
            sendUpdateRequest(incremental = true)
        }
        listener.onFrame()
    }

    private fun readRaw(source: DataInputStream, x: Int, y: Int, w: Int, h: Int) {
        if (x + w > width || y + h > height) error("Raw-прямоугольник вне экрана")
        val bytes = ByteArray(w * h * 4)
        source.readFully(bytes)
        val target = pixels
        var index = 0
        val rowStart = y * width + x
        for (row in 0 until h) {
            var pixel = rowStart + row * width
            repeat(w) {
                val blue = bytes[index].toInt() and 0xFF
                val green = bytes[index + 1].toInt() and 0xFF
                val red = bytes[index + 2].toInt() and 0xFF
                target[pixel++] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
                index += 4
            }
        }
        publish(x, y, w, h)
    }

    private fun copyRect(srcX: Int, srcY: Int, dstX: Int, dstY: Int, w: Int, h: Int) {
        if (srcX + w > width || srcY + h > height || dstX + w > width || dstY + h > height) {
            error("CopyRect вне экрана")
        }
        val temp = IntArray(w * h)
        for (row in 0 until h) {
            System.arraycopy(pixels, (srcY + row) * width + srcX, temp, row * w, w)
        }
        for (row in 0 until h) {
            System.arraycopy(temp, row * w, pixels, (dstY + row) * width + dstX, w)
        }
        publish(dstX, dstY, w, h)
    }

    private fun publish(x: Int, y: Int, w: Int, h: Int) {
        val target = bitmap ?: return
        // The render thread draws the same Bitmap; without the lock it could
        // sample a half-updated rectangle (tearing and rare native crashes).
        synchronized(target) {
            target.setPixels(pixels, y * width + x, width, x, y, w, h)
        }
    }

    private fun resize(w: Int, h: Int) {
        if (w == width && h == height) return
        AppLog.i("VNC", "новый размер экрана ${w}x$h")
        width = w
        height = h
        ensureBitmap(w, h)
    }

    private fun ensureBitmap(w: Int, h: Int) {
        require(w in 1..MAX_DIM && h in 1..MAX_DIM) { "Некорректный размер экрана ${w}x$h" }
        width = w
        height = h
        pixels = IntArray(w * h)
        bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            // Bitmap is immutable from the UI thread's point of view; all writes
            // happen through setPixels on this single VNC thread.
            it.eraseColor(0xFF101418.toInt())
        }
    }

    private fun readString(): String {
        val length = input!!.readInt()
        if (length < 0 || length > 1 shl 20) throw EOFException("Некорректная длина строки $length")
        val data = ByteArray(length)
        input!!.readFully(data)
        return String(data, Charsets.UTF_8)
    }

    private fun skip(source: DataInputStream, count: Int) {
        var left = count
        while (left > 0) {
            val skipped = source.skipBytes(left)
            if (skipped <= 0) {
                if (source.read() < 0) throw EOFException()
                left -= 1
            } else {
                left -= skipped
            }
        }
    }

    private fun write(block: (DataOutputStream) -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching { writer.execute { writeNow(block) } }
        } else {
            writeNow(block)
        }
    }

    private fun writeNow(block: (DataOutputStream) -> Unit) {
        val out = output ?: return
        synchronized(outputLock) {
            runCatching {
                block(out)
                out.flush()
            }.onFailure {
                if (running) AppLog.w("VNC", "ошибка записи: ${it.message}")
            }
        }
    }

    private fun closeQuietly() {
        runCatching { writer.shutdownNow() }
        runCatching { socket?.close() }
        socket = null
        input = null
        output = null
    }

    private companion object {
        const val SEC_NONE = 1
        const val MSG_FRAMEBUFFER_UPDATE = 0
        const val MSG_SET_COLOUR_MAP = 1
        const val MSG_BELL = 2
        const val MSG_SERVER_CUT_TEXT = 3
        const val ENC_RAW = 0
        const val ENC_COPY_RECT = 1
        const val ENC_DESKTOP_SIZE = -223
        const val CONNECT_TIMEOUT_MS = 10_000
        const val MAX_DIM = 8192
    }
}
