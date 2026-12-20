package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.MoveCommand
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// How every macro flies, so they all brake, correct and turn in the same way.

private const val GAIN = 0.8
private const val BRAKING_MPS2 = 1.0
private const val CORRECTION_MPS = 0.5
private const val TURN_DEG_PER_SEC = 45.0
private const val SIDE_STEP_MPS = 1.5

/** How fast to climb and descend at most. */
internal const val CLIMB_MPS = 2.5

/** From -180 to 180, positive clockwise. */
internal fun turnBetween(fromDeg: Double, toDeg: Double): Double = (toDeg - fromDeg + 180.0).mod(360.0) - 180.0

/** The speed that still allows slowing down to [endMps] in [toGoM]. Slightly negative after going too far. */
internal fun approachSpeed(toGoM: Double, topMps: Double, endMps: Double = 0.0): Double {
    val canStillBrake = sqrt(endMps * endMps + 2 * BRAKING_MPS2 * toGoM.coerceAtLeast(0.0))
    return (toGoM * GAIN + endMps).coerceIn(-CORRECTION_MPS, min(topMps, canStillBrake))
}

/** A gentle speed to make up for being [missingM] short of where the drone should be. */
internal fun correction(missingM: Double): Double = (missingM * GAIN).coerceIn(-CORRECTION_MPS, CORRECTION_MPS)

/** A fast drone that turns sharply leaves its path. */
internal fun speedWhileTurning(turnDeg: Double) = SIDE_STEP_MPS / sin(Math.toRadians(abs(turnDeg).coerceAtMost(90.0)))

/** Flies towards [courseDeg] with the nose towards [headingDeg], wherever the nose points now. */
internal fun steer(
    state: DroneState,
    courseDeg: Double,
    headingDeg: Double,
    aheadMps: Double,
    rightMps: Double,
    upMps: Double,
): MoveCommand {
    val angle = Math.toRadians(courseDeg - state.headingDeg)
    val turn = turnBetween(state.headingDeg, headingDeg)
    return MoveCommand(
        forwardMps = aheadMps * cos(angle) - rightMps * sin(angle),
        rightMps = aheadMps * sin(angle) + rightMps * cos(angle),
        upMps = upMps,
        yawRateDegPerSec = when {
            // Half a turn is as short one way as the other, so pick one and stay with it.
            abs(turn) > 170.0 -> TURN_DEG_PER_SEC
            else -> (turn * GAIN).coerceIn(-TURN_DEG_PER_SEC, TURN_DEG_PER_SEC)
        },
    )
}

/** Tells when something has been true for a moment, not just in passing. */
internal class Settled {
    private var sinceMs: Long? = null

    fun check(isTrue: Boolean, timeMs: Long): Boolean {
        if (!isTrue) {
            sinceMs = null
            return false
        }
        val since = sinceMs ?: timeMs.also { sinceMs = it }
        return timeMs - since >= SETTLE_MS
    }

    private companion object {
        const val SETTLE_MS = 500L
    }
}
