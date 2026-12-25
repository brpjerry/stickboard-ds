package dev.stickboard

import android.inputmethodservice.InputMethodService
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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

    // Bugs caught: 0, False positives: 0
    @Test
    fun theTextStripTakesTheRoomAboveWithoutMovingTheKeyboard() {
        open(position = 0.5f)
        fun top() = window.y + ime.keyboard.roomAbove
        fun bottom() = window.y + window.height - ime.keyboard.roomBelow
        val before = top() to bottom()
        for (shown in listOf(true, false)) {
            ime.prefs.showPreview = shown
            ime.passTime(FRAMES)
            assertEquals(before, top() to bottom())
            assertEquals(shown, ime.keyboard.roomAbove == 0)
        }
    }

    // Bugs caught: 0, False positives: 1
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Regions are empty stubs otherwise.
    fun underTheAppEachTouchInTheSeeThroughMiddleTypesOrReachesTheApp() {
        ime.prefs.screen = Prefs.SCREEN_SAME
        ime.prefs.transparentMiddle = true
        for (width in listOf(70, 97)) {
            ime.prefs.keyboardWidthPct = width
            ime.open(field)
            ime.passTime(FRAMES)
            val insets = InputMethodService.Insets().also(ime.service::onComputeInsets)
            val at = IntArray(2).also(ime.keyboard::getLocationInWindow)
            val y = ime.keyboard.height / 2
            var passed = 0
            for (x in 0 until ime.keyboard.width) {
                val ours = insets.touchableRegion.contains(at[0] + x, at[1] + y)
                field.text = ""
                ime.tap(ime.keyboard, x + 0.5f, y.toFloat())
                assertEquals("$width% wide, at $x", ours, field.text.isNotEmpty())
                if (!ours) passed++
            }
            assertEquals("$width% wide", width == 70, passed > 0)
        }
    }

    private fun touchBehind() = ime.touch(root, MotionEvent.ACTION_OUTSIDE, 0f, 0f)

    /** Touches a key. Returns the screen the controller was moved to for that, or null if it wasn't moved. */
    private fun touchKey(): Int? {
        ime.tap(root, 0f, root.height / 2f)
        assertTrue(
            "the focus would go to what is behind when this window gives it up",
            window.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0,
        )
        val started = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivityForResult ?: return null
        assertEquals(FocusActivity::class.java.name, started.intent.component?.className)
        return started.options.getInt("android.activity.launchDisplayId", -1)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aKeyBringsTheControllerBackAfterEachTouchBehindTheKeyboard() {
        open(position = 0.5f)
        assertNull("nothing else was touched", touchKey())
        for (i in 1..2) {
            touchBehind()
            field.text = ""
            assertEquals(ime.service.imeDisplayId(), touchKey())
            assertEquals("the key still types", 1, field.text.length)
            assertNull("once is enough", touchKey())
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theAppIsLeftAloneIfItStillHasTheController() {
        open(position = 0.5f)
        touchBehind()
        ime.passTime(1_000)
        ime.move(MotionEvent.AXIS_X to 0.1f)
        assertNull(touchKey())
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aStickHeldWhileTouchingWhatIsBehindDoesNotHideThatTheControllerIsGone() {
        open(position = 0.5f)
        touchBehind()
        ime.move(MotionEvent.AXIS_X to 0.9f) // Was already on its way to the app.
        assertNotNull(touchKey())
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun withoutAControllerTheAppIsNeverPaused() {
        ime.disconnectController()
        open(position = 0.5f)
        touchBehind()
        assertNull(touchKey())
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theActivityThatMovesTheControllerClosesAtOnce() {
        assertTrue(Robolectric.buildActivity(FocusActivity::class.java).create().get().isFinishing)
    }

    private companion object {
        /** Long enough for the windows to be laid out again. */
        const val FRAMES = 48L

        /** How far outside the keys a touch still counts, in dp. */
        const val NEAR = 24f
    }
}
