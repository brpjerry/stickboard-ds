package dev.stickboard

import android.provider.UserDictionary
import android.text.InputType
import android.view.KeyEvent
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Typos that are fixed on space, and those that must not be. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "+nokeys", shadows = [TestTextServices::class, TestSpellCheckerSession::class])
class TypoTest {
    private val ime = TestIme()

    @Before
    fun setUp() = TestSpelling.reset()

    private fun field(inputType: Int = InputType.TYPE_CLASS_TEXT) = TestEditor(ime.service, inputType).also(ime::open)

    /** Types [text] a character at a time. The checker answers after each. */
    private fun type(text: String) = text.forEach {
        ime.service.commit(it.toString())
        TestSpelling.answer()
    }

    private fun result(text: String) = field().also { type(text) }.text

    private fun backspace() = ime.press(KeyEvent.KEYCODE_BUTTON_X)

    // Bugs caught: 0, False positives: 1
    @Test
    fun clearTyposAreFixedOnSpace() {
        assertEquals("My keybaord", result("My keybaord"))
        assertEquals("My keyboard ", result("My keybaord "))
        assertEquals("Keyboard, or tomorrow! ", result("Keybaord, or tommorow! "))
        assertEquals("I don't see the (keyboard) ", result("I dont see yhe (keybaord) "))
        assertEquals("say 'keyboard' or ‘keyboard’, ", result("say 'keybaord' or ‘keybaord’, "))
        assertEquals("a swap in a real word", "Meet me at the castle ", result("Meet me at teh castle "))
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun otherWordsStayAsTyped() {
        for (text in listOf(
            "run kubectl ", // The suggestion is something else entirely.
            "my stickboard ", // Two words.
            "go to there house ", // A real word, and no swap.
            "well hmmst ", // The checker itself isn't sure.
            "my wrlod ", // Two letters off, in a short word.
            "keep goin' ", // Left out on purpose.
            "a KEYBAORD ", "a keyBaord ", "a keybaord2 ", "a ~/keybaord ", "a www.keybaord ", "a keybaord.com ", "a @keybaord ",
        )) assertEquals(text, result(text))
    }

    // Bugs caught: 0, False positives: 1
    @Test
    fun wordsInThePersonalDictionaryStay() {
        Robolectric.setupContentProvider(TestPersonalDictionary::class.java, UserDictionary.AUTHORITY)
        TestPersonalDictionary.words = listOf("Keybaord")
        assertEquals("My keybaord and tomorrow ", result("My keybaord and tommorow "))
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun backspaceRightAfterAFixTakesItBackForGood() {
        val field = field()
        type("My keybaord, ")
        assertEquals("My keyboard, ", field.text)
        backspace()
        assertEquals("My keybaord, ", field.text)
        backspace()
        assertEquals("My keybaord,", field.text)
        type(" keybaord ")
        assertEquals("My keybaord, keybaord ", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aFixThatWouldChangeNothingDoesNotUseUpABackspace() {
        val field = field()
        type("Wifi ")
        backspace()
        assertEquals("Wifi", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun fixesWorkInAppsThatSetTheTextAgain() {
        val field = field().apply { setsTextAgain = true }
        type("My keybaord ")
        assertEquals("My keyboard ", field.text)
        backspace()
        assertEquals("My keybaord ", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theTextStripShowsAFixAndItsUndo() {
        ime.prefs.screen = addScreen().toString()
        ime.prefs.showPreview = true
        field()
        ime.passTime(48)
        val strip = ime.keyboard.rootView.all().filterIsInstance<TextView>().single()
        type("keybaord ")
        assertTrue("\"${strip.text}\"", strip.text.contains("keyboard "))
        backspace()
        assertTrue("\"${strip.text}\"", strip.text.contains("keybaord "))
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun laterBackspacesJustDelete() {
        val field = field()
        type("keybaord i")
        backspace()
        backspace()
        assertEquals("keyboard", field.text)

        type(" ")
        field.text = "keyboard and mouse "
        backspace()
        assertEquals("keyboard and mouse", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aLateAnswerFixesTheWordBehindWhatWasTypedSince() {
        val field = field()
        "My keybaord is tommorow bu".forEach { ime.service.commit(it.toString()) }
        TestSpelling.answer()
        assertEquals("My keyboard is tomorrow bu", field.text)
        backspace()
        assertEquals("My keyboard is tomorrow b", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aVeryLateAnswerIsDropped() {
        val field = field()
        val text = "My keybaord " + "is on the other screen, below the app, "
        text.forEach { ime.service.commit(it.toString()) }
        ime.service.commit("and then ")
        TestSpelling.answer()
        assertEquals(text + "and then ", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aLateAnswerIsDroppedOnceTheTextChangedOtherwise() {
        val changes = mapOf<String, TestEditor.() -> Unit>(
            "app" to { text = "Something else" },
            "backspace" to { backspace() },
            "caret" to { setSelection(3, 3) },
            "arrow" to { ime.press(KeyEvent.KEYCODE_DPAD_LEFT) },
            "enter" to { ime.press(KeyEvent.KEYCODE_BUTTON_START) },
        )
        for ((name, change) in changes) {
            val field = field()
            "My keybaord ".forEach { ime.service.commit(it.toString()) }
            field.change()
            val text = field.text
            TestSpelling.answer()
            assertEquals(name, text, field.text)
        }
        val first = field()
        "My keybaord ".forEach { ime.service.commit(it.toString()) }
        val second = field()
        second.text = "My keybaord "
        TestSpelling.answer()
        assertEquals("My keybaord ", first.text)
        assertEquals("My keybaord ", second.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun someFieldsAreNeverChanged() {
        for (variation in listOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_PERSON_NAME, InputType.TYPE_TEXT_VARIATION_FILTER,
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )) {
            val field = field(InputType.TYPE_CLASS_TEXT or variation)
            "a keybaord ".forEach { ime.service.commit(it.toString()) }
            assertEquals("not even asked about", 0, TestSpelling.waiting.size)
            assertEquals("a keybaord ", field.text)
        }
        field(InputType.TYPE_NULL)
        type("a keybaord ")
        assertEquals(0, TestSpelling.waiting.size)
    }

    // Bugs caught: 0, False positives: 1
    @Test
    fun theSettingTurnsItOffAndOnWhileTheKeyboardIsOpen() {
        val field = field()
        ime.prefs.fixTypos = false
        type("keybaord ")
        assertEquals("keybaord ", field.text)
        ime.prefs.fixTypos = true
        type("tommorow ")
        assertEquals("keybaord tomorrow ", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun withoutASpellCheckerTypingWorksAsBefore() {
        TestSpelling.available = false
        assertEquals("My keybaord ", result("My keybaord "))
    }
}
