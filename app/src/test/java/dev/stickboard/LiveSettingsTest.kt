package dev.stickboard

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.SeekBar
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowSettings

/** Settings that are changed while the keyboard is open, as with the try-it fields on the settings screen. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w800dp-h1280dp-nokeys")
class LiveSettingsTest {
    private val ime = TestIme()
    private val prefs = ime.prefs
    private val field = TestEditor(ime.service).also { it.text = "hello" }

    /** Adds a second screen and lets the keyboard draw on it. Returns its id. */
    private fun addScreen(): Int {
        ShadowSettings.setCanDrawOverlays(true)
        return ShadowDisplayManager.addDisplay("w620dp-h540dp")
    }

    private fun View.all(): Sequence<View> = sequence {
        yield(this@all)
        if (this@all is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).all())
    }

    /** The one keyboard on any screen. */
    private val keyboard get() =
        WindowInspector.getGlobalWindowViews().flatMap { it.all() }.filterIsInstance<KeyboardView>().single()

    private val overlay get() = keyboard.rootView.layoutParams as WindowManager.LayoutParams

    // Bugs caught: 0, False positives: 0
    @Test
    fun theHeightUnderTheAppFollowsItsSlider() {
        prefs.inlineHeightPct = 25
        ime.open(field)
        ime.passTime(FRAMES)
        val low = keyboard.layoutParams.height
        prefs.inlineHeightPct = 26
        ime.passTime(FRAMES)
        assertTrue("$low to ${keyboard.layoutParams.height}", keyboard.layoutParams.height > low)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theKeyboardMovesToTheChosenScreenAndBack() {
        val other = addScreen()
        prefs.screen = Prefs.SCREEN_SAME
        ime.open(field)
        ime.passTime(FRAMES)
        assertEquals(0, keyboard.display.displayId)
        prefs.screen = other.toString()
        ime.passTime(FRAMES)
        assertEquals(other, keyboard.display.displayId)
        prefs.screen = Prefs.SCREEN_SAME
        ime.passTime(FRAMES)
        assertEquals(0, keyboard.display.displayId)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun choosingAScreenEndsAnEarlierMoveWithTheSelectButton() {
        val other = addScreen()
        prefs.screen = other.toString()
        ime.open(field)
        ime.passTime(FRAMES)
        ime.press(KeyEvent.KEYCODE_BUTTON_SELECT)
        ime.passTime(FRAMES)
        assertEquals(0, keyboard.display.displayId)

        prefs.haptics = !prefs.haptics
        ime.passTime(FRAMES)
        assertEquals("another setting leaves it there", 0, keyboard.display.displayId)

        prefs.screen = Prefs.SCREEN_SAME
        prefs.screen = other.toString()
        ime.passTime(FRAMES)
        assertEquals(other, keyboard.display.displayId)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theHeightAndTheTextStripOnTheOtherScreenFollowTheirSettings() {
        prefs.screen = addScreen().toString()
        prefs.secondaryHeightPct = 80
        ime.open(field)
        ime.passTime(FRAMES)
        val high = overlay.height
        prefs.secondaryHeightPct = 40
        ime.passTime(FRAMES)
        assertEquals(high / 2, overlay.height)

        val strip = keyboard.rootView.all().filterIsInstance<TextView>().single()
        assertEquals(View.GONE, strip.visibility)
        prefs.showPreview = true
        ime.passTime(FRAMES)
        assertEquals(View.VISIBLE, strip.visibility)
        assertTrue("\"${strip.text}\"", strip.text.contains("hello"))
        prefs.showPreview = false
        ime.passTime(FRAMES)
        assertEquals(View.GONE, strip.visibility)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theKeyboardStaysWhereItWasDragged() {
        prefs.screen = addScreen().toString()
        prefs.secondaryHeightPct = 47
        ime.open(field)
        ime.passTime(FRAMES)
        val host = keyboard.dragHost!!
        val free = overlay.y
        for (y in 0..free) {
            host.onDragStart()
            host.onDragMove((y - overlay.y).toFloat())
            assertEquals(y, overlay.y)
            host.onDragEnd()
            ime.passTime(FRAMES)
            assertEquals("after letting go", y, overlay.y)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun everyCursorSpeedIsShownAgainWhenSettingsReopen() {
        fun settings() = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        fun SettingsActivity.speed() = findViewById<SeekBar>(R.id.speed)
        fun SettingsActivity.label() = findViewById<TextView>(R.id.speed_label).text.toString()
        for (step in 0..settings().speed().max) {
            prefs.cursorSpeed = 0.6f + step / 10f
            val reopened = settings()
            assertEquals(step, reopened.speed().progress)
            assertTrue(reopened.label(), reopened.label().endsWith("%.1f".format((6 + step) / 10.0)))
        }
    }

    private companion object {
        /** Long enough for the windows to be laid out again. */
        const val FRAMES = 48L
    }
}
