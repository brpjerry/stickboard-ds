package dev.stickboard

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A controller can disconnect with a stick tilted or a button held, and never reports the release. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "+nokeys")
class ControllerDisconnectTest {
    private val ime = TestIme()
    private val field = TestEditor(ime.service)

    /** Both cursors, as left x, left y, right x, right y. */
    private val cursors get() = ime.service.kc.run { listOf(cursorX[0], cursorY[0], cursorX[1], cursorY[1]) }

    private val highlighted get() = listOf(0, 1).map { ime.service.kc.hoveredKey(it) }

    private fun open(mode: Prefs.CursorMode) {
        ime.prefs.cursorMode = mode
        ime.open(field)
    }

    private fun tiltBothSticks(controller: Int = TestIme.CONTROLLER) = ime.move(
        MotionEvent.AXIS_X to -0.6f, MotionEvent.AXIS_Y to -0.6f,
        MotionEvent.AXIS_Z to 0.6f, MotionEvent.AXIS_RZ to 0.6f,
        controller = controller,
    )

    private fun assertCursorsStay(expected: List<Float>) {
        for (ms in listOf(0L, 1000L)) {
            ime.passTime(ms)
            assertEquals(expected, cursors)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun relativeCursorsStopWhereTheyAre() {
        open(Prefs.CursorMode.RELATIVE)
        val start = cursors
        tiltBothSticks()
        ime.passTime(48)
        ime.disconnectController()
        val atDisconnect = cursors
        assertNotEquals(start, atDisconnect)
        assertCursorsStay(atDisconnect)

        ime.connectController(BACK)
        tiltBothSticks(BACK)
        ime.passTime(48)
        assertNotEquals("moves again after reconnecting", atDisconnect, cursors)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun consoleSelectionStopsWhereItIs() {
        open(Prefs.CursorMode.CONSOLE)
        val start = cursors
        ime.move(MotionEvent.AXIS_X to -1f)
        val oneStep = cursors
        assertNotEquals(start, oneStep)
        ime.disconnectController()
        assertCursorsStay(oneStep)

        ime.connectController(BACK)
        ime.move(MotionEvent.AXIS_X to -1f, controller = BACK)
        assertNotEquals("the first push after reconnecting steps", oneStep, cursors)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aConsolePushHeldWhenTheControllerWentAwayDoesNotSwallowTheNextOne() {
        open(Prefs.CursorMode.CONSOLE)
        ime.move(MotionEvent.AXIS_X to -1f)
        val oneStep = cursors
        // The app hides the keyboard and shows it for the same field again. No frame runs in between.
        ime.finishInputView()
        ime.disconnectController()
        ime.restart(field)
        ime.connectController(BACK)
        ime.move(MotionEvent.AXIS_X to -1f, controller = BACK)
        assertNotEquals(oneStep, cursors)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun trackpadCursorsRestAsWhenTheSticksAreLetGo() {
        open(Prefs.CursorMode.TRACKPAD)
        val resting = cursors
        val restingKeys = highlighted
        tiltBothSticks()
        assertNotEquals(resting, cursors)
        ime.disconnectController()
        assertEquals("the redraw shows the keys under the cursors", restingKeys, highlighted)
        assertCursorsStay(resting)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theFirstPullAfterReconnectingTypesWhicheverWayTheTriggerIsReported() {
        for ((keyBefore, axisBefore) in WAYS) for ((keyAfter, axisAfter) in WAYS) {
            ime.open(field)
            ime.connectController(GONE)
            if (keyBefore) ime.keyDown(L2, controller = GONE)
            if (axisBefore) ime.move(MotionEvent.AXIS_LTRIGGER to 1f, controller = GONE)
            ime.disconnectController(GONE)

            field.text = ""
            ime.connectController(BACK)
            if (axisAfter) ime.move(MotionEvent.AXIS_LTRIGGER to 1f, controller = BACK)
            if (keyAfter) ime.keyDown(L2, controller = BACK)
            val case = "key $keyBefore, axis $axisBefore, then key $keyAfter, axis $axisAfter"
            assertEquals(case, "f", field.text)
            ime.disconnectController(BACK)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theFirstDpadPressAfterReconnectingMovesTheCaretWhicheverWayItIsReported() {
        for ((keyBefore, axisBefore) in WAYS) for ((keyAfter, axisAfter) in WAYS) {
            ime.open(field)
            ime.connectController(GONE)
            field.arrows.clear()
            if (keyBefore) ime.keyDown(LEFT, controller = GONE)
            if (axisBefore) ime.move(MotionEvent.AXIS_HAT_X to -1f, controller = GONE)
            ime.disconnectController(GONE)
            ime.passTime(REPEAT_DELAY + 500)
            val case = "key $keyBefore, axis $axisBefore, then key $keyAfter, axis $axisAfter"
            assertEquals("$case: no repeat without a controller", listOf(LEFT), field.arrows)

            ime.connectController(BACK)
            if (axisAfter) ime.move(MotionEvent.AXIS_HAT_X to -1f, controller = BACK)
            if (keyAfter) ime.keyDown(LEFT, controller = BACK)
            assertEquals(case, listOf(LEFT, LEFT), field.arrows)
            ime.disconnectController(BACK)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun anotherControllerThatDisconnectsLeavesTheOneInUseAlone() {
        for (mode in Prefs.CursorMode.entries) {
            open(mode)
            ime.connectController(GONE)
            tiltBothSticks()
            ime.passTime(48)
            val before = cursors
            ime.disconnectController(GONE)
            if (mode == Prefs.CursorMode.TRACKPAD) assertEquals(before, cursors)
            ime.passTime(1000)
            if (mode != Prefs.CursorMode.TRACKPAD) assertNotEquals("$mode goes on", before, cursors)
            ime.hide()
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun anotherControllerThatDisconnectsDoesNotReleaseWhatIsHeld() {
        ime.open(field)
        ime.connectController(GONE)
        ime.move(MotionEvent.AXIS_HAT_X to -1f, MotionEvent.AXIS_LTRIGGER to 1f)
        ime.keyDown(R2)
        assertEquals("fj", field.text)
        ime.disconnectController(GONE)
        field.arrows.clear()
        ime.passTime(REPEAT_DELAY + 100)
        assertTrue("the D-pad goes on repeating", field.arrows.size > 1)

        // The same pulls reported again, R2 now on its axis as well.
        ime.move(MotionEvent.AXIS_LTRIGGER to 0.9f, MotionEvent.AXIS_RTRIGGER to 1f)
        assertEquals("fj", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aTriggerKeyHeldOnTheOneThatDisconnectsDoesNotBlockTheOther() {
        ime.open(field)
        ime.connectController(GONE)
        ime.keyDown(L2, controller = GONE)
        ime.move(MotionEvent.AXIS_X to 0.1f)
        ime.disconnectController(GONE)
        ime.move(MotionEvent.AXIS_LTRIGGER to 1f)
        assertEquals("ff", field.text)
    }

    private companion object {
        /** A second controller that disconnects, and the id a controller has once it is back. */
        const val GONE = 8
        const val BACK = 9

        /** How a trigger or the D-pad is reported: as a key, as an axis, or both. */
        val WAYS = listOf(true to false, false to true, true to true)
        const val LEFT = KeyEvent.KEYCODE_DPAD_LEFT
        const val L2 = KeyEvent.KEYCODE_BUTTON_L2
        const val R2 = KeyEvent.KEYCODE_BUTTON_R2
        val REPEAT_DELAY = ViewConfiguration.getKeyRepeatTimeout().toLong()
    }
}
