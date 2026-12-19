package dev.kiborde.ime

enum class ShiftState {
    OFF,

    /** Shift tapped once: the next letter is upper case. */
    ONE_SHOT,

    /** Automatic capitalisation (sentence start): behaves like [ONE_SHOT]. */
    AUTO,

    /** Caps lock (double tap or long press). */
    LOCKED;

    val isUpper: Boolean get() = this != OFF
}

/**
 * Shift state machine: off → one-shot (tap) → caps lock (double tap / long press) → off.
 * Also supports chording: letters typed while shift is held are upper case and shift goes back
 * to off on release.
 */
class ShiftController(private val clock: () -> Long) {

    var state: ShiftState = ShiftState.OFF
        private set

    var onChange: ((ShiftState) -> Unit)? = null

    private var lastTapTime = -1_000_000L
    private var lastTapFromLocked = false
    private var held = false
    private var typedWhileHeld = false

    private fun set(s: ShiftState) {
        if (s != state) {
            state = s
            onChange?.invoke(s)
        }
    }

    /** Shift key pressed (fires on touch down for responsiveness and chording). */
    fun onShiftDown() {
        val now = clock()
        held = true
        typedWhileHeld = false
        val doubleTap = now - lastTapTime < DOUBLE_TAP_MS && !lastTapFromLocked
        lastTapFromLocked = state == ShiftState.LOCKED
        lastTapTime = now
        when {
            doubleTap && state != ShiftState.LOCKED -> set(ShiftState.LOCKED)
            state == ShiftState.OFF -> set(ShiftState.ONE_SHOT)
            else -> set(ShiftState.OFF)
        }
    }

    fun onShiftUp() {
        held = false
        if (typedWhileHeld && state != ShiftState.LOCKED) set(ShiftState.OFF)
        typedWhileHeld = false
    }

    fun onShiftLongPress() {
        lastTapTime = -1_000_000L
        set(ShiftState.LOCKED)
    }

    /** A letter was typed: one-shot / auto shift is consumed (unless shift is physically held). */
    fun onLetterTyped() {
        if (held) {
            typedWhileHeld = true
            return
        }
        if (state == ShiftState.ONE_SHOT || state == ShiftState.AUTO) set(ShiftState.OFF)
    }

    /** Applies automatic capitalisation; never overrides a manual choice. */
    fun setAuto(shouldCapitalize: Boolean) {
        if (held) return
        when {
            shouldCapitalize && state == ShiftState.OFF -> set(ShiftState.AUTO)
            !shouldCapitalize && state == ShiftState.AUTO -> set(ShiftState.OFF)
        }
    }

    fun reset() {
        held = false
        typedWhileHeld = false
        set(ShiftState.OFF)
    }

    companion object {
        const val DOUBLE_TAP_MS = 300L
    }
}
