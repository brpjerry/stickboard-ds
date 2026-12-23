package dev.stickboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutTest {
    // Bugs caught: 0, False positives: 0
    @Test
    fun everyPointMapsToTheKeyDrawnThere() {
        for ((name, half) in allHalves) {
            for (ix in 0..STEPS) for (iy in 0..STEPS) {
                val x = ix / STEPS.toFloat()
                val y = iy / STEPS.toFloat()
                val key = half.keyAt(x, y)
                assertNotNull("$name: no key at ($x, $y)", key)
                val (l, t, r, b) = half.boundsOf(key!!)!!
                assertTrue(
                    "$name: ($x, $y) gives '${key.label}', which is drawn at ($l, $t)..($r, $b)",
                    x in l - ROUNDING..r + ROUNDING && y in t - ROUNDING..b + ROUNDING,
                )
            }
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun positionCenterAndLookupAgreeForEveryKey() {
        val center = FloatArray(2)
        for ((name, half) in allHalves) {
            half.rows.forEachIndexed { row, keys ->
                keys.forEachIndexed { index, key ->
                    val at = "$name: '${key.label}'"
                    assertEquals(at, row to index, half.positionOf(key))
                    half.centerOf(row, index, center)
                    assertSame(at, key, half.keyAt(center[0], center[1]))
                    assertEquals(at, index, half.indexAt(row, center[0]))
                }
            }
        }
    }

    private companion object {
        const val STEPS = 200
        const val ROUNDING = 1e-3f
    }
}
