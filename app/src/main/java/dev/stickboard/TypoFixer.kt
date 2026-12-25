package dev.stickboard

import android.content.Context
import android.os.Build
import android.provider.UserDictionary
import android.util.Log
import android.view.inputmethod.InputConnection
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager

/**
 * Fixes the word in front of a typed space if the device's spell checker finds a clear typo in it. The checker
 * answers a moment later, so a fix only goes in while the text is still what it was, plus what was typed since.
 */
class TypoFixer(
    private val context: Context,
    private val connection: () -> InputConnection?,
    private val onChanged: () -> Unit,
) : SpellCheckerSession.SpellCheckerSessionListener {

    private var session: SpellCheckerSession? = null

    /** A word the checker was asked about. It starts at [start] in the text sent; [after] followed it. */
    private class Question(val id: Int, val word: String, val start: Int, val after: String) {
        var typedSince = ""
    }

    private val questions = ArrayList<Question>()
    private var lastId = 0

    /** The last fix, while the caret is still right behind it: [typed], which starts with [word], became [fixed]. */
    private class Fix(val word: String, val typed: String, val fixed: String)

    private var lastFix: Fix? = null

    /** Lower-case words whose fix the user took back. */
    private val keep = HashSet<String>()

    /** Connects to the spell checker, if there is one and it is turned on. */
    fun start() {
        if (session?.isSessionDisconnected == false) return
        stop()
        session = try {
            open(context.getSystemService(TextServicesManager::class.java))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't use the spell checker", e)
            null
        }
    }

    /** Uses the language chosen for the spell checker in Android's settings. */
    private fun open(services: TextServicesManager): SpellCheckerSession? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return services.newSpellCheckerSession(null, null, this, true)
        val params = SpellCheckerSession.SpellCheckerSessionParams.Builder()
            .setShouldReferToSpellCheckerLanguageSettings(true)
            .setSupportedAttributes(
                SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY or SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or
                    SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS or
                    SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR,
            ).build()
        return services.newSpellCheckerSession(params, context.mainExecutor, this)
    }

    fun stop() {
        forget()
        session?.close()
        session = null
    }

    /** The text was edited in some other way than by typing on. */
    fun forget() {
        questions.clear()
        lastFix = null
    }

    /** [text] was typed into the field. */
    fun onTyped(text: String) {
        lastFix = null
        questions.forEach { it.typedSince += text }
        questions.removeAll { it.typedSince.length > TOO_LATE }
        if (text == " ") ask()
    }

    private fun ask() {
        val session = session ?: return
        val line = connection()?.getTextBeforeCursor(LOOKBACK, 0)?.toString()?.substringAfterLast('\n') ?: return
        val match = LAST_WORD.find(line) ?: return
        val (word, after) = match.destructured
        if (word.length < 2 || word.drop(1).any { it.isUpperCase() } || word.lowercase() in keep) return
        val start = match.groups[1]!!.range.first
        // Letters left out on purpose, as in "goin'", unless that is a closing quote.
        if (after[0] in "'’" && (start == 0 || line[start - 1] !in "'‘")) return
        questions += Question(++lastId, word, start, after)
        val text = line.substring(0, start + word.length)
        session.getSentenceSuggestions(arrayOf(TextInfo(text, lastId, lastId)), SUGGESTIONS)
    }

    override fun onGetSentenceSuggestions(results: Array<SentenceSuggestionsInfo?>?) {
        for (result in results.orEmpty()) for (i in 0 until (result?.suggestionsCount ?: 0)) {
            val finding = result!!.getSuggestionsInfoAt(i) ?: continue
            val asked = questions.find { it.id == finding.sequence } ?: continue
            if (result.getOffsetAt(i) != asked.start || result.getLengthAt(i) != asked.word.length) continue
            questions -= asked
            val fixed = Typos.fix(asked.word, finding) ?: continue
            if (!inPersonalDictionary(asked.word)) replace(asked, fixed)
        }
    }

    @Deprecated("Android only calls the one for sentences")
    override fun onGetSuggestions(results: Array<SuggestionsInfo?>?) = Unit

    private fun replace(asked: Question, fixed: String) {
        val behind = asked.after + asked.typedSince
        if (swap(asked.word + behind, fixed + behind) && asked.typedSince.isEmpty()) {
            lastFix = Fix(asked.word, asked.word + behind, fixed + behind)
        }
    }

    /** Takes back a fix that was just made. Returns false if there is none. */
    fun undo(): Boolean {
        val fix = lastFix
        forget()
        if (fix == null || !swap(fix.fixed, fix.typed)) return false
        keep += fix.word.lowercase()
        return true
    }

    /** Puts [new] in place of [old], if that is what is in front of the caret. */
    private fun swap(old: String, new: String): Boolean {
        val ic = connection() ?: return false
        if (!ic.getSelectedText(0).isNullOrEmpty()) return false
        if (ic.getTextBeforeCursor(old.length, 0)?.toString() != old) return false
        val same = old.commonPrefixWith(new).length
        ic.beginBatchEdit()
        ic.deleteSurroundingText(old.length - same, 0)
        ic.commitText(new.substring(same), 1)
        ic.endBatchEdit()
        onChanged()
        return true
    }

    /** Android lets the keyboard in use read the personal dictionary. */
    private fun inPersonalDictionary(word: String): Boolean = try {
        context.contentResolver.query(
            UserDictionary.Words.CONTENT_URI, arrayOf(UserDictionary.Words.WORD),
            "${UserDictionary.Words.WORD} = ? COLLATE NOCASE", arrayOf(word), null,
        )?.use { it.count > 0 } ?: false
    } catch (e: RuntimeException) {
        Log.w(TAG, "Can't read the personal dictionary", e)
        false
    }

    private companion object {
        const val TAG = "StickBoard"

        /** Enough of the line for the checker to see what the word is about. */
        const val LOOKBACK = 200
        const val SUGGESTIONS = 3

        /** Once this much was typed after a word, it is no longer fixed. */
        const val TOO_LATE = 40

        /** A word on its own, so not part of an address or a path, then maybe punctuation, then the typed space. */
        val LAST_WORD = Regex("""(?<![^\s("'“‘\[])(\p{L}(?:[\p{L}'’]*\p{L})?)(['’.,!?;:)"”\]…]* )$""")
    }
}

/** Decides which of the spell checker's findings are typos clear enough to fix unasked. */
object Typos {
    /** What to put in place of [word], or null to leave it. */
    fun fix(word: String, finding: SuggestionsInfo): String? {
        val attributes = finding.suggestionsAttributes
        if (attributes and SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS == 0) return null
        if (finding.suggestionsCount < 1) return null
        val best = finding.getSuggestionAt(0)
        if (best.any { it.isWhitespace() }) return null
        val typed = word.lowercase()
        val meant = best.lowercase()
        val clear = if (attributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO != 0) {
            edits(typed, meant) <= if (word.length > SHORT) 2 else 1
        } else {
            // A real word that only looks wrong where it is, such as "teh" or "there".
            typed.length == meant.length && typed != meant && edits(typed, meant) == 1 &&
                typed.toList().sorted() == meant.toList().sorted()
        }
        if (!clear) return null
        val fixed = if (word[0].isUpperCase()) best.replaceFirstChar { it.uppercase() } else best
        return fixed.takeIf { it != word }
    }

    /** How many letters to change, add, remove or swap with their neighbor to get from [a] to [b]. */
    fun edits(a: String, b: String): Int {
        val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
        for (i in 1..a.length) for (j in 1..b.length) {
            val same = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + same)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
            }
        }
        return d[a.length][b.length]
    }

    /** Up to this many letters, a word may only be one edit off. */
    private const val SHORT = 5
}
