package dev.stickboard

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Controllers report the D-pad and the triggers as keys, as axes, or as both at slightly different times. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "+nokeys")
class HeldButtonsTest {
    private val ime = TestIme()
    private val field = TestEditor(ime.service).also { ime.open(it) }

    private fun hat(x: Float = 0f, y: Float = 0f) = ime.move(MotionEvent.AXIS_HAT_X to x, MotionEvent.AXIS_HAT_Y to y)

    private fun trigger(pull: Float) = ime.move(MotionEvent.AXIS_LTRIGGER to pull)

    /** Holds a D-pad key for [ms] with the repeats Android adds to a held key. */
    private fun keyRepeats(code: Int, ms: Long) {
        var count = 1
        ime.passTime(REPEAT_DELAY)
        for (t in REPEAT_DELAY..ms step REPEAT_INTERVAL) {
            ime.keyDown(code, repeat = count++)
            ime.passTime(REPEAT_INTERVAL)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aHeldAxisDpadRepeatsLikeAHeldKeyUntilItIsReleased() {
        hat(x = -1f)
        assertEquals(listOf(LEFT), field.arrows)
        ime.passTime(REPEAT_DELAY - 50)
        assertEquals("no repeat before the delay", 1, field.arrows.size)
        ime.passTime(50 + 10 * REPEAT_INTERVAL)
        assertTrue("${field.arrows.size} arrows", field.arrows.size in 10..13)
        assertEquals(setOf(LEFT), field.arrows.toSet())

        hat()
        val released = field.arrows.size
        ime.passTime(1000)
        assertEquals(released, field.arrows.size)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun changingDirectionStopsTheOldRepeat() {
        hat(x = 1f)
        ime.passTime(REPEAT_DELAY + 100)
        hat(y = 1f)
        field.arrows.clear()
        ime.passTime(REPEAT_DELAY + 100)
        assertEquals(setOf(DOWN), field.arrows.toSet())
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun rollingBackFromADiagonalKeepsRepeatingTheDirectionStillHeld() {
        hat(x = 1f)
        hat(x = 1f, y = -1f)
        hat(x = 1f)
        field.arrows.clear()
        ime.passTime(REPEAT_DELAY + 100)
        assertTrue("${field.arrows.size} arrows", field.arrows.size > 1)
        assertEquals(setOf(RIGHT), field.arrows.toSet())
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aDpadReportedBothWaysMovesAndRepeatsOnce() {
        val repeats = 1 + (1000 - REPEAT_DELAY) / REPEAT_INTERVAL
        for (axisFirst in listOf(true, false)) {
            field.arrows.clear()
            if (axisFirst) hat(x = 1f)
            ime.keyDown(RIGHT)
            if (!axisFirst) hat(x = 1f)
            assertEquals("one press", listOf(RIGHT), field.arrows)
            keyRepeats(RIGHT, 1000)
            assertTrue("${field.arrows.size} arrows, about $repeats expected", field.arrows.size in repeats..repeats + 2)
            ime.keyUp(RIGHT)
            hat()
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun hidingTheKeyboardStopsTheRepeat() {
        hat(x = 1f)
        ime.passTime(REPEAT_DELAY + 100)
        ime.hide()
        field.arrows.clear()
        ime.passTime(1000)
        assertEquals(emptyList<Int>(), field.arrows)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aControllerThatDisconnectsStopsTheRepeat() {
        hat(x = 1f)
        ime.passTime(REPEAT_DELAY + 100)
        ime.disconnectController()
        field.arrows.clear()
        ime.passTime(1000)
        assertEquals(emptyList<Int>(), field.arrows)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aSlowPullTypesOnceWhicheverSignalComesFirst() {
        for (keyAt in listOf(0.1f, 0.9f)) {
            field.text = ""
            for (step in 1..20) {
                val pull = step / 20f
                trigger(pull)
                if (pull == keyAt) ime.keyDown(L2)
                ime.passTime(50)
            }
            for (step in 19 downTo 0) {
                val pull = step / 20f
                trigger(pull)
                if (pull == keyAt) ime.keyUp(L2)
                ime.passTime(50)
            }
            assertEquals("key at $keyAt", "f", field.text)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun quickPullsEachTypeOnceWithEitherSignalOrBoth() {
        for ((key, axis) in listOf(true to false, false to true, true to true)) {
            ime.passTime(500)
            field.text = ""
            repeat(5) {
                if (key) ime.keyDown(L2)
                if (axis) trigger(1f)
                ime.passTime(30)
                if (axis) trigger(0f)
                if (key) ime.keyUp(L2)
                ime.passTime(30)
            }
            assertEquals("key $key, axis $axis", "fffff", field.text)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aReleaseMissedWhileTheKeyboardWasHiddenDoesNotBlockTheNextPull() {
        for (key in listOf(true, false)) {
            ime.open(field)
            if (key) ime.keyDown(L2) else trigger(1f)
            ime.hide()
            ime.passTime(500)

            ime.open(field)
            field.text = ""
            if (key) ime.keyDown(L2) else trigger(1f)
            assertEquals("key $key", "f", field.text)
            if (key) ime.keyUp(L2) else trigger(0f)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aPullThatMovesToTheNextFieldDoesNotTypeThere() {
        // Typing the enter key can open the next field while the trigger is still on its way down.
        ime.keyDown(L2)
        val next = TestEditor(ime.service)
        ime.open(next)
        ime.passTime(300)
        trigger(1f)
        ime.passTime(300)
        trigger(0f)
        ime.keyUp(L2)
        assertEquals("", next.text)
        trigger(1f)
        assertEquals("f", next.text)
    }

    private companion object {
        const val LEFT = KeyEvent.KEYCODE_DPAD_LEFT
        const val RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT
        const val DOWN = KeyEvent.KEYCODE_DPAD_DOWN
        const val L2 = KeyEvent.KEYCODE_BUTTON_L2
        val REPEAT_DELAY = ViewConfiguration.getKeyRepeatTimeout().toLong()
        val REPEAT_INTERVAL = ViewConfiguration.getKeyRepeatDelay().toLong()
    }
}
