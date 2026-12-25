package dev.stickboard

import android.view.View
import android.view.inputmethod.BaseInputConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Words that change while they are being spoken, and what the field makes of them. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "+nokeys")
class DictatedTextTest {
    private val ime = TestIme()
    private val field = TestEditor(ime.service).also { ime.open(it) }

    /** Dictation at the caret of [field] as it is now. */
    private fun dictation(raw: Boolean = false) =
        DictatedText(raw, field.getTextBeforeCursor(1, 0)?.lastOrNull()) { ime.service.currentInputConnection }

    // Bugs caught: 0, False positives: 0
    @Test
    fun wordsAreCorrectedInPlace() {
        field.text = "ab"
        field.setSelection(0, 0)
        val dictated = dictation()
        for (live in listOf("Wear", "Where is", "Where is \uD83D\uDE00", "Where is \uD83D\uDE01", "Where is the save point?")) {
            assertTrue(dictated.show("", live))
            assertEquals(live + "ab", field.text)
        }
        assertTrue(dictated.show("Where is the safe point?", ""))
        assertTrue(dictated.show("Where is the safe point?", " Over"))
        assertEquals("Where is the safe point? Overab", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aSpaceGoesInFrontOnlyWhereOneIsNeeded() {
        val expected = mapOf(
            "" to "Hi", "a" to "a Hi", "7" to "7 Hi", "Yes." to "Yes. Hi", "(a)" to "(a) Hi",
            "a " to "a Hi", "a\n" to "a\nHi", "(" to "(Hi", "@" to "@Hi",
        )
        for ((before, after) in expected) {
            field.text = before
            dictation().show("", "Hi")
            assertEquals(after, field.text)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aFieldForRawKeysGetsOnlyWhatIsFinal() {
        val dictated = dictation(raw = true)
        assertTrue(dictated.show("", "List fires"))
        assertEquals("", field.text)
        assertTrue(dictated.show("List files.", " In"))
        assertEquals("List files.", field.text)
        assertTrue(dictated.show("List files. In here.", ""))
        assertEquals("List files. In here.", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun wordsAreNotDoubledWhenTheAppSetsTheTextAgain() {
        field.setsTextAgain = true
        val dictated = dictation()
        for (live in listOf("The", "The quick", "The quack fox", "The quick fox.")) {
            assertTrue(dictated.show("", live))
            assertEquals(live, field.text)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun nothingIsAddedOnceTheWordsAreGoneOrTheCaretMoved() {
        for (change in listOf<() -> Unit>({ field.text = "" }, { field.setSelection(1, 1) })) {
            field.text = ""
            val dictated = dictation()
            dictated.show("", "Send this")
            change()
            val left = field.text
            assertFalse(dictated.show("Send this now", ""))
            assertEquals(left, field.text)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aFieldThatUpperCasesItsTextKeepsWorking() {
        val shouting = object : BaseInputConnection(View(ime.service), true) {
            override fun commitText(text: CharSequence, newCursorPosition: Int) =
                super.commitText(text.toString().uppercase(), newCursorPosition)
        }
        val dictated = DictatedText(raw = false, charBefore = null) { shouting }
        for (live in listOf("The", "The quack", "The quick fox")) assertTrue(dictated.show("", live))
        assertEquals("THE QUICK FOX", shouting.editable.toString())
    }
}
