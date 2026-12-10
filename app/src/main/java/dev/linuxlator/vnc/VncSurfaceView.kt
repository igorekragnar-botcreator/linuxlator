package dev.linuxlator.vnc

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import dev.linuxlator.core.AppLog
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SurfaceView that renders the RFB framebuffer and translates touch,
 * physical keys and the soft keyboard into VNC events.
 *
 * Gestures: one finger = left drag, tap = left click, long press = right
 * click, two fingers up/down = mouse wheel.
 */
class VncSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : SurfaceView(context, attrs), SurfaceHolder.Callback, VncClient.Listener {

    enum class State { CONNECTING, CONNECTED, DISCONNECTED }

    var onStateChanged: ((State, String?) -> Unit)? = null

    @Volatile
    var state: State = State.CONNECTING
        private set

    var ctrlDown = false
        private set
    var altDown = false
        private set
    var shiftDown = false
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val dirty = AtomicBoolean(true)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    @Volatile
    private var active = false

    @Volatile
    private var surfaceReady = false

    @Volatile
    private var client: VncClient? = null
    private var connectThread: Thread? = null
    private var renderThread: Thread? = null

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var downTime = 0L
    private var longPressFired = false
    private var scrollAnchor = 0f
    private var scrolling = false

    /** Last string the IME reported through setComposingText. */
    private var composingText = ""

    private val longPress = Runnable {
        val bmp = client?.bitmap ?: return@Runnable
        longPressFired = true
        val (x, y) = mapToFramebuffer(lastX, lastY, bmp)
        client?.sendPointer(x, y, 0)
        client?.sendPointer(x, y, BUTTON_RIGHT)
        client?.sendPointer(x, y, 0)
    }

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
    }

    fun start() {
        if (active) return
        active = true
        state = State.CONNECTING
        notifyState(null)
        dirty.set(true)

        connectThread = Thread({ connectLoop() }, "linuxlator-vnc").apply {
            isDaemon = true
            start()
        }
        startRenderThread()
    }

    fun stop() {
        active = false
        scrolling = false
        composingText = ""
        handler.removeCallbacks(longPress)
        client?.close()
        client = null
        connectThread?.interrupt()
        connectThread = null
        renderThread?.interrupt()
        renderThread = null
        state = State.DISCONNECTED
        notifyState("остановлено")
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        dirty.set(true)
        if (active) startRenderThread()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        dirty.set(true)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
    }

    private fun connectLoop() {
        var failedAttempts = 0
        while (active) {
            // The guest takes minutes to install on first run, so the client is
            // started before x11vnc is listening. Retry with backoff and keep
            // only the first failure in the log.
            val current = VncClient(
                host = "127.0.0.1",
                port = 5900,
                listener = this,
                quietFailures = failedAttempts > 0
            )
            client = current
            current.run()
            if (current.wasConnected) failedAttempts = 0 else failedAttempts++
            client = null
            if (!active) break
            val delay = (1500L * (failedAttempts + 1)).coerceAtMost(5000L)
            try {
                Thread.sleep(delay)
            } catch (e: InterruptedException) {
                break
            }
        }
    }

    private fun startRenderThread() {
        if (renderThread?.isAlive == true) return
        renderThread = Thread({ renderLoop() }, "linuxlator-vnc-render").apply {
            isDaemon = true
            start()
        }
    }

    private fun renderLoop() {
        while (active && !Thread.currentThread().isInterrupted) {
            if (!surfaceReady) {
                if (!sleepQuietly(16)) break
                continue
            }
            if (!dirty.compareAndSet(true, false)) {
                if (!sleepQuietly(8)) break
                continue
            }
            val bitmap = client?.bitmap
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas()
                if (canvas == null) continue
                canvas.drawColor(0xFF000000.toInt())
                if (bitmap != null && !bitmap.isRecycled) {
                    synchronized(bitmap) {
                        canvas.drawBitmap(bitmap, null, destinationRect(bitmap), paint)
                    }
                }
            } catch (_: Throwable) {
                // Surface went away between the check and lockCanvas.
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }
        }
    }

    /** stop() interrupts this thread; an escaped InterruptedException would
     *  reach the process crash handler, so it must be swallowed here. */
    private fun sleepQuietly(ms: Long): Boolean = try {
        Thread.sleep(ms)
        true
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    private fun destinationRect(bitmap: Bitmap): Rect {
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        if (viewWidth <= 0f || viewHeight <= 0f) return Rect(0, 0, 1, 1)
        val scale = minOf(viewWidth / bitmap.width, viewHeight / bitmap.height)
        val drawnWidth = (bitmap.width * scale).toInt()
        val drawnHeight = (bitmap.height * scale).toInt()
        val left = ((viewWidth - drawnWidth) / 2).toInt()
        val top = ((viewHeight - drawnHeight) / 2).toInt()
        return Rect(left, top, left + drawnWidth, top + drawnHeight)
    }

    override fun onConnected(width: Int, height: Int) {
        state = State.CONNECTED
        dirty.set(true)
        notifyState("${width}×$height")
        AppLog.i("VNC", "подключено к ${width}x$height")
    }

    override fun onConnecting() {
        state = State.CONNECTING
        notifyState("подключение…")
    }

    override fun onFrame() {
        dirty.set(true)
    }

    override fun onDisconnected(reason: String) {
        state = State.DISCONNECTED
        notifyState(reason)
    }

    private fun notifyState(message: String?) {
        handler.post { onStateChanged?.invoke(state, message) }
    }

    // region touch

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val bitmap = client?.bitmap ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Hardware keys (Enter, Esc, arrows) are delivered to the
                // focused view. Without this, focus stays on a toolbar button
                // and Enter activates it instead of reaching the guest.
                requestFocus()
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                downTime = System.currentTimeMillis()
                longPressFired = false
                val (x, y) = mapToFramebuffer(event.x, event.y, bitmap)
                client?.sendPointer(x, y, BUTTON_LEFT)
                handler.postDelayed(longPress, LONG_PRESS_MS)
            }

            MotionEvent.ACTION_MOVE -> {
                if (scrolling || event.pointerCount >= 2) {
                    handler.removeCallbacks(longPress)
                    if (event.pointerCount >= 2) handleScroll(event, bitmap)
                    return true
                }
                lastX = event.x
                lastY = event.y
                if (kotlin.math.abs(event.x - downX) > TOUCH_SLOP ||
                    kotlin.math.abs(event.y - downY) > TOUCH_SLOP
                ) {
                    handler.removeCallbacks(longPress)
                }
                if (!longPressFired) {
                    val (x, y) = mapToFramebuffer(event.x, event.y, bitmap)
                    client?.sendPointer(x, y, BUTTON_LEFT)
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                handler.removeCallbacks(longPress)
                scrolling = true
                scrollAnchor = averageY(event)
                val (x, y) = mapToFramebuffer(event.x, event.y, bitmap)
                client?.sendPointer(x, y, 0) // release the left button
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                if (scrolling) {
                    scrolling = false
                    return true
                }
                if (!longPressFired) {
                    val (x, y) = mapToFramebuffer(event.x, event.y, bitmap)
                    client?.sendPointer(x, y, 0)
                    if (System.currentTimeMillis() - downTime < 250) performClick()
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
                scrolling = false
                if (!longPressFired) client?.sendPointer(0, 0, 0)
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun handleScroll(event: MotionEvent, bitmap: Bitmap) {
        val y = averageY(event)
        val delta = y - scrollAnchor
        if (kotlin.math.abs(delta) > WHEEL_STEP_PX) {
            val (x, py) = mapToFramebuffer(event.x, event.y, bitmap)
            val button = if (delta < 0) BUTTON_WHEEL_UP else BUTTON_WHEEL_DOWN
            client?.sendPointer(x, py, button)
            client?.sendPointer(x, py, 0)
            scrollAnchor = y
        }
    }

    private fun averageY(event: MotionEvent): Float {
        var sum = 0f
        for (i in 0 until event.pointerCount) sum += event.getY(i)
        return sum / event.pointerCount
    }

    private fun mapToFramebuffer(x: Float, y: Float, bitmap: Bitmap): Pair<Int, Int> {
        val dst = destinationRect(bitmap)
        if (dst.width() <= 0 || dst.height() <= 0) return 0 to 0
        val fx = ((x - dst.left) / dst.width().toFloat()).coerceIn(0f, 0.9999f)
        val fy = ((y - dst.top) / dst.height().toFloat()).coerceIn(0f, 0.9999f)
        return (fx * bitmap.width).toInt() to (fy * bitmap.height).toInt()
    }

    // endregion

    // region keyboard

    fun toggleCtrl(): Boolean {
        ctrlDown = !ctrlDown
        return ctrlDown
    }

    fun toggleAlt(): Boolean {
        altDown = !altDown
        return altDown
    }

    fun toggleShift(): Boolean {
        shiftDown = !shiftDown
        return shiftDown
    }

    fun showKeyboard() {
        requestFocus()
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }

    fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(windowToken, 0)
    }

    fun sendText(text: String) {
        VncKeysyms.textToKeysyms(text).forEach { pressWithModifiers(it) }
    }

    fun pressKey(keysym: Int) = pressWithModifiers(keysym)

    fun sendCtrlAltDel() {
        val current = client ?: return
        current.sendKey(VncKeysyms.CONTROL_L, true)
        current.sendKey(VncKeysyms.ALT_L, true)
        current.sendKey(VncKeysyms.DELETE, true)
        current.sendKey(VncKeysyms.DELETE, false)
        current.sendKey(VncKeysyms.ALT_L, false)
        current.sendKey(VncKeysyms.CONTROL_L, false)
    }

    private fun pressWithModifiers(keysym: Int) {
        val current = client ?: return
        if (ctrlDown) current.sendKey(VncKeysyms.CONTROL_L, true)
        if (altDown) current.sendKey(VncKeysyms.ALT_L, true)
        if (shiftDown) current.sendKey(VncKeysyms.SHIFT_L, true)
        current.sendKey(keysym, true)
        current.sendKey(keysym, false)
        if (shiftDown) current.sendKey(VncKeysyms.SHIFT_L, false)
        if (altDown) current.sendKey(VncKeysyms.ALT_L, false)
        if (ctrlDown) current.sendKey(VncKeysyms.CONTROL_L, false)
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType =
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                updateComposing(text?.toString().orEmpty())
                composingText = ""
                return true
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                // Gboard composes word by word and only calls commitText on
                // space/enter. For a terminal we must forward every change.
                updateComposing(text?.toString().orEmpty())
                return true
            }

            override fun finishComposingText(): Boolean {
                composingText = ""
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                composingText = ""
                repeat(beforeLength.coerceAtLeast(0)) {
                    pressWithModifiers(VncKeysyms.BACKSPACE)
                }
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    handleKeyEvent(event)
                }
                return true
            }

            override fun performEditorAction(actionCode: Int): Boolean {
                pressWithModifiers(VncKeysyms.RETURN)
                return true
            }
        }
    }

    /**
     * Turns the IME's current composing string into the minimal backwards
     * deletions and insertions to keep the guest in sync with what the user
     * sees on the soft keyboard.
     */
    private fun updateComposing(next: String) {
        var common = 0
        val max = minOf(composingText.length, next.length)
        while (common < max && composingText[common] == next[common]) common++
        repeat(composingText.length - common) {
            pressWithModifiers(VncKeysyms.BACKSPACE)
        }
        if (next.length > common) sendText(next.substring(common))
        composingText = next
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) return false
        return handleKeyEvent(event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) return false
        return true
    }

    private fun handleKeyEvent(event: KeyEvent): Boolean {
        val current = client ?: return false
        val unicode = event.unicodeChar
        val withModifiers = event.isCtrlPressed || event.isAltPressed || event.isShiftPressed
        val keysym = (if (withModifiers) VncKeysyms.baseKeysym(event.keyCode) else null)
            ?: VncKeysyms.fromAndroidKeyCode(event.keyCode, unicode)
            ?: return false

        if (event.isCtrlPressed) current.sendKey(VncKeysyms.CONTROL_L, true)
        if (event.isAltPressed) current.sendKey(VncKeysyms.ALT_L, true)
        if (event.isShiftPressed) current.sendKey(VncKeysyms.SHIFT_L, true)
        current.sendKey(keysym, true)
        current.sendKey(keysym, false)
        if (event.isShiftPressed) current.sendKey(VncKeysyms.SHIFT_L, false)
        if (event.isAltPressed) current.sendKey(VncKeysyms.ALT_L, false)
        if (event.isCtrlPressed) current.sendKey(VncKeysyms.CONTROL_L, false)
        return true
    }

    // endregion

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val BUTTON_LEFT = 1
        const val BUTTON_RIGHT = 4
        const val BUTTON_WHEEL_UP = 8
        const val BUTTON_WHEEL_DOWN = 16
        const val LONG_PRESS_MS = 550L
        const val TOUCH_SLOP = 12f
        const val WHEEL_STEP_PX = 24f
    }
}
