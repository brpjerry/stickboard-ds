package dev.stickboard

/**
 * A trigger or D-pad direction, which controllers report as a key, as an axis, or as both at
 * slightly different times. It counts as held from the first signal until both have let go, so one
 * pull presses once however far apart the two signals are.
 */
class HeldButton {
    private var key = false
    private var axis = false

    /** The key went down. Returns true if that starts a press. */
    fun keyDown(): Boolean {
        // A key that was already down must have come up unseen, so this is another press.
        val starts = key || !axis
        key = true
        return starts
    }

    fun keyUp() {
        key = false
    }

    /** The axis reached its pressed range. Returns true if that starts a press. */
    fun axisDown(): Boolean {
        val starts = !axis && !key
        axis = true
        return starts
    }

    fun axisUp() {
        axis = false
    }

    fun release() {
        key = false
        axis = false
    }
}
