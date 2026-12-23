package dev.stickboard

import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What Enter and backspace do to a field. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "+nokeys")
class EditingKeysTest {
    private val ime = TestIme()

    private fun field(imeOptions: Int = 0, inputType: Int = InputType.TYPE_CLASS_TEXT, customAction: String? = null) =
        TestEditor(ime.service, inputType, imeOptions).apply {
            info.actionLabel = customAction
            info.actionId = if (customAction == null) 0 else CUSTOM_ID
        }

    private fun TestEditor.enter(): TestEditor {
        val keyboard = this@EditingKeysTest.ime
        keyboard.open(this)
        keyboard.press(KeyEvent.KEYCODE_BUTTON_START)
        return this
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun enterSendsTheFieldsOwnAction() {
        // Apps set a label with or without a standard action beside it; the key shows the label either way.
        for (options in listOf(EditorInfo.IME_ACTION_UNSPECIFIED, EditorInfo.IME_ACTION_DONE)) {
            val field = field(options, customAction = "Log in").enter()
            assertEquals("Log in", ime.service.kc.enterLabel)
            assertEquals(listOf(CUSTOM_ID), field.actions)
            assertEquals(emptyList<Int>(), field.otherKeys)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun enterStaysPlainWhenTheFieldForbidsActions() {
        val options = EditorInfo.IME_FLAG_NO_ENTER_ACTION or EditorInfo.IME_ACTION_SEND
        val multiline = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        for (label in listOf(null, "Log in")) {
            val chat = field(options, multiline, label).enter()
            assertEquals("\n", chat.text)
            assertEquals(emptyList<Int>(), chat.actions)

            val single = field(options, customAction = label).enter()
            assertEquals(listOf(KeyEvent.KEYCODE_ENTER), single.otherKeys)
            assertEquals(emptyList<Int>(), single.actions)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun enterSendsTheStandardActions() {
        for (action in listOf(
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_DONE,
        )) {
            assertEquals(listOf(action), field(action).enter().actions)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun backspaceDeletesOneVisibleCharacter() {
        val field = field()
        ime.open(field)
        for (character in CHARACTERS) {
            field.text = "ab$character$character"
            ime.press(KeyEvent.KEYCODE_BUTTON_X)
            assertEquals("ab$character", field.text)
            ime.press(KeyEvent.KEYCODE_BUTTON_X)
            assertEquals("ab", field.text)
        }
        ime.press(KeyEvent.KEYCODE_BUTTON_X)
        assertEquals("a", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun backspaceKeepsFlagsWholeInALongRow() {
        // Flags are pairs of letters, so where the text is cut off decides which two belong together.
        val field = field()
        ime.open(field)
        for (flags in 1..40) {
            field.text = "a" + FLAG.repeat(flags)
            ime.press(KeyEvent.KEYCODE_BUTTON_X)
            assertEquals("a" + FLAG.repeat(flags - 1), field.text)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun backspaceDeletesOnlyTheSelection() {
        val field = field()
        ime.open(field)
        field.text = "abcd"
        field.setSelection(1, 3)
        ime.press(KeyEvent.KEYCODE_BUTTON_X)
        assertEquals("ad", field.text)
    }

    private companion object {
        const val CUSTOM_ID = 1234
        const val FLAG = "\uD83C\uDDFA\uD83C\uDDF8"
        val CHARACTERS = listOf(
            "x",
            "\uD83D\uDE00", // one code point: grinning face
            "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66", // family of four
            FLAG,
            "\uD83D\uDC4D\uD83C\uDFFD", // thumbs up with a skin tone
            "\u2764\uFE0F", // heart with the emoji variation selector
            "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F", // flag of England
            "e\u0301", // e and a combining acute accent
        )
    }
}
