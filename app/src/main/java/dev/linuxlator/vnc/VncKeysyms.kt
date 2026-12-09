package dev.linuxlator.vnc

import android.view.KeyEvent

/** X11 keysyms used by the on-screen panel and physical keyboards. */
object VncKeysyms {
    const val BACKSPACE = 0xFF08
    const val TAB = 0xFF09
    const val RETURN = 0xFF0D
    const val ESCAPE = 0xFF1B
    const val DELETE = 0xFFFF
    const val HOME = 0xFF50
    const val LEFT = 0xFF51
    const val UP = 0xFF52
    const val RIGHT = 0xFF53
    const val DOWN = 0xFF54
    const val PAGE_UP = 0xFF55
    const val PAGE_DOWN = 0xFF56
    const val END = 0xFF57
    const val INSERT = 0xFF63
    const val F1 = 0xFFBE
    const val SHIFT_L = 0xFFE1
    const val CONTROL_L = 0xFFE3
    const val CAPS_LOCK = 0xFFE5
    const val ALT_L = 0xFFE9
    const val SUPER_L = 0xFFEB

    fun fromAndroidKeyCode(keyCode: Int, unicodeChar: Int): Int? {
        return when (keyCode) {
            KeyEvent.KEYCODE_DEL -> BACKSPACE
            KeyEvent.KEYCODE_FORWARD_DEL -> DELETE
            KeyEvent.KEYCODE_TAB -> TAB
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> RETURN
            KeyEvent.KEYCODE_ESCAPE -> ESCAPE
            KeyEvent.KEYCODE_DPAD_LEFT -> LEFT
            KeyEvent.KEYCODE_DPAD_UP -> UP
            KeyEvent.KEYCODE_DPAD_RIGHT -> RIGHT
            KeyEvent.KEYCODE_DPAD_DOWN -> DOWN
            KeyEvent.KEYCODE_MOVE_HOME -> HOME
            KeyEvent.KEYCODE_MOVE_END -> END
            KeyEvent.KEYCODE_PAGE_UP -> PAGE_UP
            KeyEvent.KEYCODE_PAGE_DOWN -> PAGE_DOWN
            KeyEvent.KEYCODE_INSERT -> INSERT
            KeyEvent.KEYCODE_CAPS_LOCK -> CAPS_LOCK
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> SHIFT_L
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> CONTROL_L
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> ALT_L
            KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> SUPER_L
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> F1 + (keyCode - KeyEvent.KEYCODE_F1)
            else -> keysymForUnicode(unicodeChar)
        }
    }

    fun keysymForUnicode(codePoint: Int): Int? {
        if (codePoint <= 0) return null
        return when {
            codePoint < 0x100 -> codePoint
            codePoint in 0x100..0x10FFFF -> 0x01000000 or codePoint
            else -> null
        }
    }

    /** Base (unshifted) keysym for a hardware key, used with modifiers. */
    fun baseKeysym(keyCode: Int): Int? = when {
        keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z ->
            'a'.code + (keyCode - KeyEvent.KEYCODE_A)
        keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ->
            '0'.code + (keyCode - KeyEvent.KEYCODE_0)
        else -> null
    }

    fun textToKeysyms(text: String): List<Int> = text.codePoints().toArray().map { cp ->
        when (cp) {
            '\n'.code -> RETURN
            '\t'.code -> TAB
            else -> keysymForUnicode(cp)
        }
    }.filterNotNull()
}
