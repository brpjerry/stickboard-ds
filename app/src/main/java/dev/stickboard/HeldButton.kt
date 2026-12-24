package dev.stickboard

/**
 * A trigger or D-pad direction, which controllers report as a key, as an axis, or as both at
 * slightly different times. It counts as held from the first signal until both have let go, so one
 * pull presses once however far apart the two signals are.
 */
class HeldButton {
    /** The controller that holds the key down, if any. */
    private var key: Int? = null
    private var axis = false

    /** The key went down on [controller]. Returns true if that starts a press. */
    fun keyDown(controller: Int): Boolean {
        // A key that was already down must have come up unseen, so this is another press.
        val starts = key != null || !axis
        key = controller
        return starts
    }

    fun keyUp() {
        key = null
    }

    /** [controller] disconnected, so its key is no longer down. */
    fun keyGone(controller: Int) {
        if (key == controller) key = null
    }

    /** The axis reached its pressed range. Returns true if that starts a press. */
    fun axisDown(): Boolean {
        val starts = !axis && key == null
        axis = true
        return starts
    }

    fun axisUp() {
        axis = false
    }

    fun release() {
        key = null
        axis = false
    }
}
