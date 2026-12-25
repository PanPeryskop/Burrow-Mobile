package io.github.panperyskop.burrow.terminal

import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import io.github.panperyskop.burrow.core.Held
import io.github.panperyskop.burrow.core.TermKey

interface Typist {
    fun type(text: String, held: Held? = null)
    fun press(key: TermKey, held: Held? = null)
}

fun commonStart(a: String, b: String): Int {
    val most = minOf(a.length, b.length)
    var n = 0
    while (n < most && a[n] == b[n]) n++
    if (n > 0 && n < most && a[n - 1].isHighSurrogate()) n--
    return n
}

fun letters(text: String): Int = text.codePointCount(0, text.length)

class TerminalConnection(view: View, private val typist: Typist) : BaseInputConnection(view, false) {
    private var composing = ""

    override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
        replaceComposing(text.toString())
        composing = text.toString()
        return true
    }

    override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
        replaceComposing(text.toString())
        composing = ""
        return true
    }

    override fun finishComposingText(): Boolean {
        composing = ""
        return true
    }

    override fun setComposingRegion(start: Int, end: Int): Boolean = true

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = composing.takeLast(n)

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        repeat(beforeLength) { typist.press(TermKey.BACKSPACE) }
        repeat(afterLength) { typist.press(TermKey.DELETE) }
        composing = composing.dropLast(beforeLength)
        return true
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean = deleteSurroundingText(beforeLength, afterLength)

    override fun performEditorAction(actionCode: Int): Boolean {
        composing = ""
        typist.press(TermKey.ENTER)
        return true
    }

    private fun replaceComposing(next: String) {
        val same = commonStart(composing, next)
        repeat(letters(composing.substring(same))) { typist.press(TermKey.BACKSPACE) }
        val rest = next.substring(same)
        if (rest.isEmpty()) return
        rest.split('\n').forEachIndexed { i, part ->
            if (i > 0) typist.press(TermKey.ENTER)
            if (part.isNotEmpty()) typist.type(part)
        }
    }
}

fun connect(view: View, out: EditorInfo, plain: Boolean, typist: Typist): InputConnection {
    out.inputType = if (plain) {
        EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    } else {
        EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_AUTO_CORRECT
    }
    out.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE or
        EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    out.initialSelStart = 0
    out.initialSelEnd = 0
    return TerminalConnection(view, typist)
}

private val Keys = mapOf(
    KeyEvent.KEYCODE_ENTER to TermKey.ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER to TermKey.ENTER,
    KeyEvent.KEYCODE_TAB to TermKey.TAB,
    KeyEvent.KEYCODE_ESCAPE to TermKey.ESCAPE,
    KeyEvent.KEYCODE_DEL to TermKey.BACKSPACE,
    KeyEvent.KEYCODE_FORWARD_DEL to TermKey.DELETE,
    KeyEvent.KEYCODE_INSERT to TermKey.INSERT,
    KeyEvent.KEYCODE_DPAD_UP to TermKey.UP,
    KeyEvent.KEYCODE_DPAD_DOWN to TermKey.DOWN,
    KeyEvent.KEYCODE_DPAD_LEFT to TermKey.LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT to TermKey.RIGHT,
    KeyEvent.KEYCODE_MOVE_HOME to TermKey.HOME,
    KeyEvent.KEYCODE_MOVE_END to TermKey.END,
    KeyEvent.KEYCODE_PAGE_UP to TermKey.PAGE_UP,
    KeyEvent.KEYCODE_PAGE_DOWN to TermKey.PAGE_DOWN,
    KeyEvent.KEYCODE_F1 to TermKey.F1,
    KeyEvent.KEYCODE_F2 to TermKey.F2,
    KeyEvent.KEYCODE_F3 to TermKey.F3,
    KeyEvent.KEYCODE_F4 to TermKey.F4,
    KeyEvent.KEYCODE_F5 to TermKey.F5,
    KeyEvent.KEYCODE_F6 to TermKey.F6,
    KeyEvent.KEYCODE_F7 to TermKey.F7,
    KeyEvent.KEYCODE_F8 to TermKey.F8,
    KeyEvent.KEYCODE_F9 to TermKey.F9,
    KeyEvent.KEYCODE_F10 to TermKey.F10,
    KeyEvent.KEYCODE_F11 to TermKey.F11,
    KeyEvent.KEYCODE_F12 to TermKey.F12,
)

fun typeHardware(event: KeyEvent, typist: Typist): Boolean {
    val held = Held(event.isCtrlPressed, event.isAltPressed && event.metaState and KeyEvent.META_ALT_RIGHT_ON == 0, event.isShiftPressed)
    Keys[event.keyCode]?.let {
        typist.press(it, held.takeIf { h -> h.ctrl || h.alt || h.shift })
        return true
    }
    val drop = KeyEvent.META_CTRL_MASK or if (held.alt) KeyEvent.META_ALT_MASK else 0
    val code = event.getUnicodeChar(event.metaState and drop.inv())
    if (code == 0 || code and android.view.KeyCharacterMap.COMBINING_ACCENT != 0) return false
    typist.type(String(Character.toChars(code)), Held(held.ctrl, held.alt, false).takeIf { h -> h.ctrl || h.alt })
    return true
}
