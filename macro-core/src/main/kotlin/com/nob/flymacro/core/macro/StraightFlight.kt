package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.LocalPoint
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A straight line between two places, in any direction: also straight up or down. */
internal class Straight(val from: LocalPoint, val to: LocalPoint) {
    val lengthM = from.distanceTo(to)
    private val shares = LocalPoint(
        northM = (to.northM - from.northM) / max(lengthM, TINY_M),
        eastM = (to.eastM - from.eastM) / max(lengthM, TINY_M),
        upM = (to.upM - from.upM) / max(lengthM, TINY_M),
    )
    val northShare get() = shares.northM
    val eastShare get() = shares.eastM

    /** 1 is straight up, and -1 straight down. */
    val upShare get() = shares.upM

    /** How far along this line [place] is. Negative before the start. */
    fun alongM(place: LocalPoint) = (place.northM - from.northM) * northShare + (place.eastM - from.eastM) * eastShare +
        (place.upM - from.upM) * upShare

    private fun at(alongM: Double) = LocalPoint(
        from.northM + northShare * alongM, from.eastM + eastShare * alongM, from.upM + upShare * alongM,
    )

    /** Where [place] should be instead, if it went straight back to this line. */
    fun nearest(place: LocalPoint) = at(alongM(place))

    /** From [place] to the closest part of this line, its ends included. */
    fun distanceM(place: LocalPoint) = at(alongM(place).coerceIn(0.0, lengthM)).distanceTo(place)

    /** How much the drone must change direction to take [next] after this one. */
    fun cornerDeg(next: Straight): Double {
        if (lengthM < TINY_M || next.lengthM < TINY_M) return 180.0
        val cosine = northShare * next.northShare + eastShare * next.eastShare + upShare * next.upShare
        return Math.toDegrees(acos(cosine.coerceIn(-1.0, 1.0)))
    }

    private companion object {
        const val TINY_M = 1e-6
    }
}

internal fun LocalPoint.distanceTo(other: LocalPoint): Double {
    val north = northM - other.northM
    val east = eastM - other.eastM
    val up = upM - other.upM
    return sqrt(north * north + east * east + up * up)
}

/**
 * Flies one [line] with the nose wherever it must look. If the nose is far from there, the drone stops and turns first.
 *
 * @param next the line after this one. The drone only stops in between if the corner is sharp.
 */
internal class StraightFlight(private val line: Straight, next: Straight?, speedMps: Double, startMs: Long) {
    private val topMps = topSpeed(line, speedMps)
    private val endMps = if (next == null) 0.0 else min(topMps, min(topSpeed(next, speedMps), cornerSpeed(line.cornerDeg(next))))

    private val settled = Settled()
    private var turningSinceMs: Long? = null
    private var closestM = Double.POSITIVE_INFINITY
    private var closerSinceMs = startMs

    var toGoM = line.lengthM
        private set
    val isTurning get() = turningSinceMs != null

    /** What the drone does to get there, for the pilot: "12 m to climb". */
    val way = when {
        line.upShare > MOSTLY_UP -> "climb"
        line.upShare < -MOSTLY_UP -> "descend"
        else -> "go"
    }

    /** The drone should climb now, and does not. It has probably reached its height limit. */
    var cannotClimb = false
        private set

    /** [MacroStep.Done] when the drone is at the end of the line. */
    fun next(state: DroneState, here: LocalPoint, headingDeg: Double): MacroStep {
        val turnDeg = turnBetween(state.headingDeg, headingDeg)
        watchNose(abs(turnDeg), state.timeMs)
        turningSinceMs?.let { if (state.timeMs - it > TURN_LIMIT_MS) return MacroStep.Abort("it took too long to turn") }

        toGoM = line.lengthM - line.alongM(here)
        val leftM = here.distanceTo(line.to)
        if (!isTurning) {
            val isThere = if (endMps > 0) toGoM < PASSING_M else settled.check(leftM < ARRIVED_M, state.timeMs)
            if (isThere) return MacroStep.Done
        }
        val goal = line.nearest(here)
        problem(leftM, here, goal, state.timeMs)?.let { return MacroStep.Abort(it) }

        val aheadMps = if (isTurning) 0.0 else approachSpeed(toGoM, min(topMps, speedWhileTurning(turnDeg)), endMps)
        // Turning while it still brakes would take it off the line.
        val isBraking = isTurning && state.speedMps > TURNING_MPS
        return MacroStep.Move(
            steer(
                state,
                courseDeg = 0.0,
                headingDeg = if (isBraking) state.headingDeg else headingDeg,
                aheadMps = aheadMps * line.northShare + correction(goal.northM - here.northM),
                rightMps = aheadMps * line.eastShare + correction(goal.eastM - here.eastM),
                upMps = aheadMps * line.upShare + correction(goal.upM - here.upM),
            ),
        )
    }

    private fun watchNose(offDeg: Double, timeMs: Long) {
        if (offDeg > TURN_FIRST_DEG && !isTurning) turningSinceMs = timeMs
        if (offDeg < TURN_OK_DEG) turningSinceMs = null
        // Meanwhile it does not get any closer.
        if (isTurning) closerSinceMs = timeMs
    }

    private fun problem(leftM: Double, here: LocalPoint, goal: LocalPoint, timeMs: Long): String? {
        if (leftM < closestM - CLOSER_M) {
            closestM = leftM
            closerSinceMs = timeMs
        }
        val isStuck = timeMs - closerSinceMs > STUCK_MS
        cannotClimb = isStuck && line.upShare > MOSTLY_UP && line.to.upM > here.upM
        return when {
            cannotClimb -> "the drone cannot climb any more"
            isStuck -> "the drone does not get any closer"
            abs(goal.upM - here.upM) > MAX_OFF_PATH_M -> "the drone could not keep its height"
            goal.distanceTo(here) > MAX_OFF_PATH_M -> "the drone drifted off its path"
            else -> null
        }
    }

    private companion object {
        const val ARRIVED_M = 0.5
        const val PASSING_M = 0.5
        const val MAX_OFF_PATH_M = 3.0
        const val TURN_FIRST_DEG = 20.0
        const val TURN_OK_DEG = 3.0
        const val TURN_LIMIT_MS = 20_000L
        const val TURNING_MPS = 1.5
        const val CLOSER_M = 0.4
        const val STUCK_MS = 6_000L
        const val MOSTLY_UP = 0.7
        const val MAX_CORNER_DEG = 80.0

        /** Slower where it is steep, because drones climb and descend slowly. */
        fun topSpeed(line: Straight, speedMps: Double) = min(speedMps, CLIMB_MPS / max(1e-6, abs(line.upShare)))

        fun cornerSpeed(cornerDeg: Double) = if (cornerDeg > MAX_CORNER_DEG) 0.0 else speedWhileTurning(cornerDeg)
    }
}
