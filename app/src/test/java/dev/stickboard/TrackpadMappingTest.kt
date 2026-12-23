package dev.stickboard

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TrackpadMappingTest {
    /** Where a stick at ([x], [y]) puts the cursor on this half. */
    private fun Half.cursorFor(x: Float, y: Float) =
        FloatArray(2).also { TrackpadMapping.map(x, y, trackpadReach, it) }

    /** Whether [key], when already selected, stays selected with the cursor at [p] (see KeyboardController). */
    private fun Half.holds(key: Key, p: FloatArray): Boolean {
        val (l, t, r, b) = boundsOf(key)!!
        val mx = (r - l) * KeyboardController.STICKY_MARGIN
        val my = (b - t) * KeyboardController.STICKY_MARGIN
        return p[0] in l - mx..r + mx && p[1] in t - my..b + my
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun everyKeyCanBeReachedFromEveryOtherKey() {
        for ((name, half) in allHalves) {
            val keys = half.rows.flatten()
            val reached = HashSet<Pair<Key, Key>>()
            for (ix in -STEPS..STEPS) for (iy in -STEPS..STEPS) {
                val x = ix / STEPS.toFloat()
                val y = iy / STEPS.toFloat()
                if (hypot(x, y) > 1f) continue
                val p = half.cursorFor(x, y)
                val target = half.keyAt(p[0], p[1])!!
                keys.filterNot { half.holds(it, p) }.forEach { from -> reached += from to target }
            }
            val missing = keys.flatMap { from -> keys.map { from to it } }
                .filter { (from, to) -> from !== to && (from to to) !in reached }
                .map { (from, to) -> "'${from.label}' to '${to.label}'" }
            assertEquals("$name: no stick position moves the selection", emptyList<String>(), missing)
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun fullTiltLandsOnAnEdgeKeyAndClearsTheKeysInsideIt() {
        for ((name, half) in allHalves) {
            val (left, top, right, bottom) = half.trackpadReach
            for (degrees in 0 until 360) {
                val angle = Math.toRadians(degrees.toDouble())
                val p = half.cursorFor(cos(angle).toFloat(), sin(angle).toFloat())
                val (row, index) = half.positionOf(half.keyAt(p[0], p[1])!!)!!
                val keys = half.rows[row]

                val inside = ArrayList<Key>()
                if (p[0] near left) {
                    assertEquals("$name: column at $degrees°", 0, index)
                    inside += keys[1]
                }
                if (p[0] near right) {
                    assertEquals("$name: column at $degrees°", keys.lastIndex, index)
                    inside += keys[keys.lastIndex - 1]
                }
                if (p[1] near top) {
                    assertEquals("$name: row at $degrees°", 0, row)
                    inside += half.rows[1]
                }
                if (p[1] near bottom) {
                    assertEquals("$name: row at $degrees°", half.rows.lastIndex, row)
                    inside += half.rows[half.rows.lastIndex - 1]
                }

                assertFalse("$name: full tilt at $degrees° stops short of the edge", inside.isEmpty())
                for (key in inside) {
                    assertFalse(
                        "$name: full tilt at $degrees° cannot leave '${key.label}' for '${keys[index].label}'",
                        half.holds(key, p),
                    )
                }
            }
        }
    }

    private infix fun Float.near(other: Float) = kotlin.math.abs(this - other) < 1e-3f

    private companion object {
        const val STEPS = 100
    }
}
