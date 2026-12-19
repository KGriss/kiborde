package dev.kiborde.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class ShiftControllerTest {
    private var now = 0L
    private val shift = ShiftController { now }

    private fun tap(delay: Long = 1000) {
        now += delay
        shift.onShiftDown()
        shift.onShiftUp()
    }

    @Test
    fun tapGivesOneShotConsumedByLetter() {
        tap()
        assertEquals(ShiftState.ONE_SHOT, shift.state)
        shift.onLetterTyped()
        assertEquals(ShiftState.OFF, shift.state)
    }

    @Test
    fun doubleTapLocks() {
        tap()
        tap(150)
        assertEquals(ShiftState.LOCKED, shift.state)
        shift.onLetterTyped()
        assertEquals(ShiftState.LOCKED, shift.state)
        tap()
        assertEquals(ShiftState.OFF, shift.state)
    }

    @Test
    fun slowSecondTapTurnsOff() {
        tap()
        tap(800)
        assertEquals(ShiftState.OFF, shift.state)
    }

    @Test
    fun longPressLocks() {
        shift.onShiftLongPress()
        assertEquals(ShiftState.LOCKED, shift.state)
    }

    @Test
    fun tapOnAutoTurnsOff() {
        shift.setAuto(true)
        assertEquals(ShiftState.AUTO, shift.state)
        tap()
        assertEquals(ShiftState.OFF, shift.state)
    }

    @Test
    fun autoNeverOverridesManualStates() {
        tap()
        shift.setAuto(false)
        assertEquals(ShiftState.ONE_SHOT, shift.state)
        shift.onShiftLongPress()
        shift.setAuto(false)
        assertEquals(ShiftState.LOCKED, shift.state)
    }

    @Test
    fun chordingReturnsToOffOnRelease() {
        now += 1000
        shift.onShiftDown()
        shift.onLetterTyped()
        shift.onLetterTyped()
        assertEquals(ShiftState.ONE_SHOT, shift.state)
        shift.onShiftUp()
        assertEquals(ShiftState.OFF, shift.state)
    }
}
