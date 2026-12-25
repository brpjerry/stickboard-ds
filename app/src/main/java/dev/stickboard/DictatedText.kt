package dev.stickboard

import android.view.inputmethod.InputConnection

/**
 * Keeps the words in a field in step with what was heard so far, which can still change while the user
 * speaks. It edits the text itself instead of using Android's composing text: that is lost whenever an app
 * sets its text again, and the words would then appear twice.
 *
 * [raw] is for fields that take keys rather than text, such as terminals. What they got can't be corrected,
 * so they only get what is final. [charBefore] is the character the words go after, if any.
 */
class DictatedText(
    private val raw: Boolean,
    private val charBefore: Char?,
    private val connection: () -> InputConnection?,
) {
    /** What the field got so far. */
    private var shown = ""

    /**
     * Puts the final words [done] and the possibly changing words [live] in the field, in place of those
     * from before. Returns false, and changes nothing, once those are no longer in front of the caret.
     */
    fun show(done: String, live: String): Boolean {
        val words = (if (raw) done else done + live).trimStart()
        val text = if (words.isNotEmpty() && needsSpace()) " $words" else words
        if (text == shown) return true
        val ic = connection() ?: return false
        if (!raw && shown.isNotEmpty()) {
            // Ignore case: some fields turn everything into capitals.
            val before = ic.getTextBeforeCursor(shown.length, 0)?.toString()
            if (!shown.equals(before, ignoreCase = true)) return false
        }
        val keep = shown.commonPrefixWith(text).length
        ic.beginBatchEdit()
        if (shown.length > keep) ic.deleteSurroundingText(shown.length - keep, 0)
        if (text.length > keep) ic.commitText(text.substring(keep), 1)
        ic.endBatchEdit()
        shown = text
        return true
    }

    private fun needsSpace() = charBefore != null && (charBefore.isLetterOrDigit() || charBefore in ".,!?;:)]}…%")
}
