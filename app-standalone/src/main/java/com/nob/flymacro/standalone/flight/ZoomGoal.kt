package com.nob.flymacro.standalone.flight

import kotlin.math.abs
import kotlin.math.roundToInt

/** The zoom the pilot asked for and the one the camera has: the lens takes a moment to get there. */
class ZoomGoal {

    /** What the camera reports. Null until it does. */
    private var now: Double? = null

    /** What the pilot asked for. Null once the camera has it. */
    private var asked: Double? = null
    private var lastChangeMs = 0L

    /** Where the zoom is going, or where it is. */
    val ratio: Double? get() = asked ?: now

    val isMoving: Boolean get() = asked != null

    fun onZoom(ratio: Double, timeMs: Long) {
        if (ratio != now) lastChangeMs = timeMs
        now = ratio
        if (asked?.let { abs(it - ratio) < SAME } == true) asked = null
    }

    /** Asks for a bit more or less zoom, and returns the new goal. Null when there is nothing to change. */
    fun step(zoomIn: Boolean, range: ClosedFloatingPointRange<Double>, timeMs: Long): Double? {
        val from = ratio ?: return null
        val wanted = if (zoomIn) maxOf(from * STEP, from + SMALLEST) else minOf(from / STEP, from - SMALLEST)
        val goal = ((wanted * 10).roundToInt() / 10.0).coerceIn(range)
        if (abs(goal - from) < SAME) return null
        asked = goal.takeUnless { it == now }
        lastChangeMs = timeMs
        return goal
    }

    /** Some cameras stop at the closest zoom they have, so what they report wins once they stop moving. */
    fun settle(timeMs: Long) {
        if (timeMs - lastChangeMs > SETTLE_MS) forget()
    }

    /** The camera refused, so only what it reports counts. */
    fun forget() {
        asked = null
    }

    private companion object {
        /** Repeated 10 times a second, this doubles the zoom in about a second. */
        const val STEP = 1.08
        const val SMALLEST = 0.1
        const val SAME = 0.05
        const val SETTLE_MS = 3000L
    }
}
