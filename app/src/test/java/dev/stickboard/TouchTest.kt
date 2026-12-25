package dev.stickboard

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Touching the keyboard on the other screen, where something else is behind and around it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w800dp-h1280dp-nokeys")
class TouchTest {
    private val ime = TestIme()
    private val field = TestEditor(ime.service)
    private val root: View get() = ime.keyboard.rootView
    private val window get() = root.layoutParams as WindowManager.LayoutParams
    private val dp = ime.service.resources.displayMetrics.density

    private fun open(position: Float, heightPct: Int = 50) {
        ime.prefs.screen = addScreen().toString()
        ime.prefs.keyboardWidthPct = 70
        ime.prefs.secondaryHeightPct = heightPct
        ime.prefs.secondaryPosition = position
        ime.open(field)
        ime.passTime(FRAMES)
    }

    /** What a tap types, or "" for nothing. */
    private fun typed(x: Float, y: Float): String {
        field.text = ""
        ime.tap(root, x, y)
        return field.text
    }

    // Bugs caught: 1, False positives: 0
    @Test
    fun touchesThatJustMissTheKeysTypeTheNearestOne() {
        open(position = 0.5f)
        val w = root.width.toFloat()
        val h = root.height.toFloat()
        assertEquals("1", typed(0f, 0f))
        assertEquals("0", typed(w - 1, 0f))
        assertEquals("the lowest row is there up to the window's edge", " ", typed(w * 0.33f, h - 1))

        // From left to right through the top row: every digit in order, and nothing only in the middle.
        val across = (0 until root.width step 2).map { typed(it.toFloat(), h / 6) }
        assertEquals(listOf("1", "2", "3", "4", "5", "", "6", "7", "8", "9", "0"), across.fold(listOf<String>()) { seen, key ->
            if (seen.lastOrNull() == key) seen else seen + key
        })
        val gap = 0.3f * w
        assertEquals(gap - 2 * NEAR * dp, across.count { it.isEmpty() } * 2f, 6 * dp)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theRoomAroundTheKeysEndsAtTheScreensEdge() {
        open(position = 0f)
        assertEquals(0, window.y)
        assertEquals(0, ime.keyboard.roomAbove)
        assertEquals((KeyboardView.ROOM * dp).toInt(), ime.keyboard.roomBelow)
        ime.prefs.secondaryPosition = 1f
        ime.passTime(FRAMES)
        assertEquals((KeyboardView.ROOM * dp).toInt(), ime.keyboard.roomAbove)
        assertEquals(0, ime.keyboard.roomBelow)
        ime.prefs.secondaryHeightPct = 100
        ime.passTime(FRAMES)
        assertEquals(0, ime.keyboard.roomAbove + ime.keyboard.roomBelow)
    }

    private val takesFocus get() = window.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0
    private val highlight get() = ime.service.kc.hoveredKey(0)

    private fun touchBehind() = ime.touch(root, MotionEvent.ACTION_OUTSIDE, 0f, 0f)
    private fun touchKey() = ime.tap(root, 0f, root.height / 2f)

    // Bugs caught: 0, False positives: 0
    @Test
    fun theSticksWorkAgainAfterTouchingWhatIsBehindAndThenAKey() {
        open(position = 0.5f)
        touchBehind()
        assertFalse("what was touched gets the controller", takesFocus)
        touchKey()
        assertTrue(takesFocus)
        assertNull(highlight)

        ime.focused = root
        ime.move(MotionEvent.AXIS_X to 1f)
        assertNotNull(highlight)
        ime.move(MotionEvent.AXIS_X to 0f)
        field.text = ""
        ime.press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(" ", field.text)
        assertTrue(takesFocus)

        touchBehind()
        assertFalse("and gets it back when it is touched again", takesFocus)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theAppKeepsTheControllerWhileNothingElseTookIt() {
        open(position = 0.5f)
        touchKey()
        assertFalse("nothing else was touched", takesFocus)

        touchBehind()
        ime.passTime(1_000)
        ime.move(MotionEvent.AXIS_X to 0.1f)
        touchKey()
        assertFalse("the app still got the controller's input", takesFocus)

        touchBehind()
        touchKey()
        assertTrue(takesFocus)
        ime.passTime(1_000)
        ime.move(MotionEvent.AXIS_X to 0f)
        assertFalse("the user went back to the app", takesFocus)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aStickHeldWhileTouchingWhatIsBehindDoesNotHideThatTheControllerIsGone() {
        open(position = 0.5f)
        touchBehind()
        ime.move(MotionEvent.AXIS_X to 0.9f) // Was already on its way to the app.
        touchKey()
        assertTrue(takesFocus)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun withoutAControllerTheKeyboardNeverTakesFocus() {
        ime.disconnectController()
        open(position = 0.5f)
        touchBehind()
        touchKey()
        assertFalse(takesFocus)
    }

    private companion object {
        /** Long enough for the windows to be laid out again. */
        const val FRAMES = 48L

        /** How far outside the keys a touch still counts, in dp. */
        const val NEAR = 24f
    }
}
