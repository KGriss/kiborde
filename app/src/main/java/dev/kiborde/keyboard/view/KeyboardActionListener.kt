package dev.kiborde.keyboard.view

import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.TouchPoint
import dev.kiborde.keyboard.layout.Key

/** Events emitted by [KeyboardView]. All callbacks run on the main thread. */
interface KeyboardActionListener {
    /** A key was touched (feedback: haptics / sound). */
    fun onKeyDown(key: Key)

    /**
     * A CHARACTER key (or a long-press popup item) produced [text], already cased for the shift
     * state. [x]/[y] are the touch point in key view coordinates (NaN for popup items).
     */
    fun onCharacter(key: Key, text: String, x: Float, y: Float)

    /** SPACE, ENTER, SYMBOLS, SYMBOLS_MORE, ALPHA, NUMPAD, EMOJI, LANGUAGE released. */
    fun onSpecialKey(key: Key)

    /** Long press on a key without popup (space, emoji, symbols...). Return true if handled. */
    fun onLongPress(key: Key): Boolean

    fun onShiftDown()
    fun onShiftUp()
    fun onShiftLongPress()

    fun onDelete(repeat: Boolean)

    /** Accelerated backspace repeat: delete the previous word. */
    fun onDeleteWord()

    /** Space-bar swipe started / ended. */
    fun onCursorGesture(active: Boolean)
    fun onCursorMove(delta: Int)

    /** Backspace swipe to the left: select [words] words before the cursor. */
    fun onBackspaceSwipe(words: Int)
    fun onBackspaceSwipeEnd()

    /** Gesture-typing trace (key view coordinates, uptime timestamps). */
    fun onGesture(points: List<TouchPoint>, times: List<Long>)

    fun onGeometryChanged(geometry: KeyboardGeometry)
}

/** Preferences consumed by the key view. */
data class KeyboardViewConfig(
    val showHints: Boolean = true,
    val popupPreview: Boolean = true,
    val keyBorders: Boolean = true,
    val labelScale: Float = 1f,
    val longPressDelayMs: Long = 300,
    val gestureTyping: Boolean = true,
    val gestureTrail: Boolean = true,
    val spaceSwipe: Boolean = true,
    val backspaceSwipe: Boolean = true,
)
