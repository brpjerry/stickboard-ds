package dev.stickboard

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.UserDictionary
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import java.util.concurrent.Executor
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

/** The device's spell checker. It answers when told to, the way Gboard's does for the same words. */
object TestSpelling {
    private class Finding(val attributes: Int, vararg val suggestions: String)

    private const val TYPO = SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or
        SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS
    private const val GRAMMAR = SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR or
        SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS

    private val typos = mapOf(
        "keybaord" to Finding(TYPO, "keyboard", "keyboards", "keyword"),
        "tommorow" to Finding(TYPO, "tomorrow", "Tomorrow", "tomorrow's"),
        "dont" to Finding(TYPO, "don't", "donut", "dint"),
        "kubectl" to Finding(TYPO, "cubicle", "kettle", "Kubota"),
        "stickboard" to Finding(TYPO, "stick board", "sticky board", "kickboard"),
        "yhe" to Finding(TYPO, "the", "yeh", "yh"),
        "wrlod" to Finding(TYPO, "world", "wold"),
        "goin" to Finding(TYPO, "going", "gain"),
        "wifi" to Finding(TYPO, "wifi"), // Only the capital is wrong.
        "hmmst" to Finding(SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO, "hamst"),
    )

    /** Words it knows, but finds wrong after other words. */
    private val wrongInContext = mapOf("teh" to Finding(GRAMMAR, "the"), "there" to Finding(GRAMMAR, "their"))

    var available = true
    internal val waiting = mutableListOf<Pair<SpellCheckerSession.SpellCheckerSessionListener, TextInfo>>()

    /** Call before each test: this outlives them. */
    fun reset() {
        available = true
        waiting.clear()
        TestPersonalDictionary.words = emptyList()
    }

    /** Answers everything that was asked so far. */
    fun answer() {
        for ((listener, asked) in waiting.toList()) listener.onGetSentenceSuggestions(arrayOf(check(asked)))
        waiting.clear()
    }

    private fun check(asked: TextInfo): SentenceSuggestionsInfo {
        val words = Regex("\\p{L}(?:[\\p{L}']*\\p{L})?").findAll(asked.text).toList()
        val findings = words.mapIndexed { i, word ->
            val finding = typos[word.value.lowercase()] ?: wrongInContext[word.value.lowercase()].takeIf { i > 0 }
                ?: Finding(SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY)
            val capital = word.value[0].isUpperCase() && word.value != "Wifi"
            val suggestions = finding.suggestions.map { if (capital) it.replaceFirstChar(Char::uppercase) else it }
            SuggestionsInfo(finding.attributes, suggestions.toTypedArray(), asked.cookie, asked.sequence)
        }
        return SentenceSuggestionsInfo(
            findings.toTypedArray(),
            words.map { it.range.first }.toIntArray(), words.map { it.value.length }.toIntArray(),
        )
    }
}

@Implements(TextServicesManager::class)
class TestTextServices {
    @Implementation
    fun newSpellCheckerSession(
        params: SpellCheckerSession.SpellCheckerSessionParams,
        executor: Executor,
        listener: SpellCheckerSession.SpellCheckerSessionListener,
    ): SpellCheckerSession? {
        if (!TestSpelling.available) return null
        return Shadow.newInstanceOf(SpellCheckerSession::class.java).also {
            Shadow.extract<TestSpellCheckerSession>(it).listener = listener
        }
    }
}

@Implements(SpellCheckerSession::class)
class TestSpellCheckerSession {
    lateinit var listener: SpellCheckerSession.SpellCheckerSessionListener

    @Implementation
    fun getSentenceSuggestions(texts: Array<TextInfo>, limit: Int) {
        texts.forEach { TestSpelling.waiting += listener to it }
    }

    @Implementation
    fun close() {
        TestSpelling.waiting.removeAll { it.first === listener }
    }

    @Implementation
    fun isSessionDisconnected() = false
}

/** Android's personal dictionary. */
class TestPersonalDictionary : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor =
        MatrixCursor(arrayOf(UserDictionary.Words.WORD)).apply {
            for (word in words) if (args == null || args.any { it.equals(word, ignoreCase = true) }) addRow(arrayOf(word))
        }

    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0

    companion object {
        var words = listOf<String>()
    }
}
