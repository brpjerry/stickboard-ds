package dev.stickboard

import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Apps restart input whenever they set a field's text themselves, which can be after every character. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "+nokeys")
class RestartedInputTest {
    private val ime = TestIme()

    private fun field(inputType: Int = InputType.TYPE_CLASS_TEXT, imeOptions: Int = 0) =
        TestEditor(ime.service, inputType, imeOptions)

    private fun type(times: Int = 1) = repeat(times) { ime.press(KeyEvent.KEYCODE_BUTTON_A) }

    private fun capsLock() = repeat(2) { ime.press(KeyEvent.KEYCODE_BUTTON_L1) }

    // Bugs caught: 0, False positives: 0
    @Test
    fun capsLockAndTheSymbolsLayerStayWhenTheAppSetsTheTextAgain() {
        val field = field().apply { setsTextAgain = true }
        ime.open(field)
        capsLock()
        type(3)
        assertEquals("FFF", field.text)

        field.text = ""
        ime.press(KeyEvent.KEYCODE_BUTTON_R1)
        type(3)
        val symbol = field.text.first()
        assertNotEquals('F', symbol)
        assertEquals("$symbol$symbol$symbol", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theCursorStaysOnItsKeyInEveryStickMode() {
        for (mode in Prefs.CursorMode.entries) {
            ime.prefs.cursorMode = mode
            val field = field().apply { setsTextAgain = true }
            ime.open(field)
            type()
            ime.move(MotionEvent.AXIS_X to -1f)
            ime.passTime(200)
            // A trackpad cursor follows the stick, so there it has to stay tilted.
            if (mode != Prefs.CursorMode.TRACKPAD) ime.move(MotionEvent.AXIS_X to 0f)
            type(3)
            val (home, moved) = field.text.toList()
            assertNotEquals("$mode: the stick moved the cursor", home, moved)
            assertEquals("$mode", "$home$moved$moved$moved", field.text)
            ime.move(MotionEvent.AXIS_X to 0f)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aRestartStillUpdatesAutomaticCapitalsAndTheEnterKey() {
        val field = field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        ime.open(field)
        type(2)
        assertEquals("Ff", field.text)

        // A chat box, cleared after sending.
        field.text = ""
        field.info.imeOptions = EditorInfo.IME_ACTION_SEND
        ime.restart(field)
        type(2)
        assertEquals("Ff", field.text)
        assertEquals("Send", ime.service.kc.enterLabel)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun anotherFieldOrInputTypeStartsFresh() {
        val first = field()
        ime.open(first)
        ime.move(MotionEvent.AXIS_X to -1f)
        ime.passTime(200)
        ime.move(MotionEvent.AXIS_X to 0f)
        capsLock()
        ime.press(KeyEvent.KEYCODE_BUTTON_R1)

        val second = field()
        ime.open(second)
        type()
        assertEquals("f", second.text)

        // The same field can turn into a number field.
        capsLock()
        second.info.inputType = InputType.TYPE_CLASS_NUMBER
        ime.restart(second)
        assertEquals(true, ime.service.kc.symbols)
        assertEquals(KeyboardController.Shift.OFF, ime.service.kc.shift)
    }
}
