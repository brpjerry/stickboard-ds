package dev.stickboard

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Test

class ConsoleNavigatorTest {
    private val navigator = ConsoleNavigator()

    /** Feeds the left stick, tilted by [tilt] toward [degrees] (0 = right, 90 = down). */
    private fun push(degrees: Double, now: Long, tilt: Double = 1.0): Int {
        val angle = Math.toRadians(degrees)
        return navigator.update(
            0, (cos(angle) * tilt).toFloat(), (sin(angle) * tilt).toFloat(), now, DELAY, INTERVAL,
        )
    }

    /** Times at which holding the stick right steps, when it is read every [every] ms from [from] through [to]. */
    private fun stepsWhileHeld(from: Long, to: Long, every: Long) =
        (from..to step every).filter { push(RIGHT, it) != NONE }

    // Bugs caught: 0, False positives: 0
    @Test
    fun eachPushStepsOnceTowardTheStick() {
        val columnAndRow = listOf(1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)
        columnAndRow.forEachIndexed { i, expected ->
            val start = i * 1000L
            val direction = push(i * 45.0, start)
            assertEquals(expected, ConsoleNavigator.DX[direction] to ConsoleNavigator.DY[direction])
            // An unsteady hold is still the same push.
            assertEquals(NONE, push(i * 45.0, start + 10, tilt = 0.4))
            assertEquals(NONE, push(i * 45.0, start + 20, tilt = 0.8))
            assertEquals(NONE, push(0.0, start + 30, tilt = 0.0))
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aLightTouchDoesNotStep() {
        assertEquals(NONE, push(RIGHT, 0, tilt = 0.3))
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun holdingRepeatsAfterTheDelayAndThenAtTheInterval() {
        assertEquals(
            listOf(0, DELAY, DELAY + INTERVAL, DELAY + 2 * INTERVAL),
            stepsWhileHeld(from = 0, to = DELAY + 2 * INTERVAL, every = 1),
        )
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theRepeatRateDoesNotDriftWithTheFrameRate() {
        // 16 ms frames never line up with the interval; rounding up every step would lose some.
        val steps = stepsWhileHeld(from = 0, to = DELAY + 20 * INTERVAL + 16, every = 16)
        assertEquals("the push, the first repeat and 20 more", 22, steps.size)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aStallIsFollowedByOneStepAndNotABurst() {
        push(RIGHT, 0)
        val resumed = DELAY + 10 * INTERVAL
        assertEquals(
            listOf(resumed, resumed + INTERVAL, resumed + 2 * INTERVAL),
            stepsWhileHeld(from = resumed, to = resumed + 2 * INTERVAL, every = 1),
        )
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun noiseOnTheBorderBetweenTwoDirectionsDoesNotStep() {
        for (sector in 0 until 8) {
            val border = sector * 45 + 22.5
            navigator.reset()
            push(border - 5, 0)
            for (now in 10L until DELAY step 10) {
                val wobble = if (now % 20 == 0L) -5 else 5
                assertEquals("around $border°", NONE, push(border + wobble, now))
            }
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun rollingTheStickToAnotherDirectionStepsAtOnce() {
        assertEquals(0, push(RIGHT, 0))
        assertEquals(2, push(DOWN, 10))
        assertEquals("the delay starts over", NONE, push(DOWN, DELAY + 5))
        assertEquals(2, push(DOWN, DELAY + 10))
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theSticksAreIndependent() {
        assertEquals(0, navigator.update(0, 1f, 0f, 0, DELAY, INTERVAL))
        assertEquals(4, navigator.update(1, -1f, 0f, 10, DELAY, INTERVAL))
        assertEquals(NONE, navigator.update(0, 1f, 0f, 20, DELAY, INTERVAL))
        assertEquals(NONE, navigator.update(1, -1f, 0f, 30, DELAY, INTERVAL))
    }

    private companion object {
        const val NONE = -1
        const val RIGHT = 0.0
        const val DOWN = 90.0
        const val DELAY = 400L
        const val INTERVAL = 100L
    }
}
