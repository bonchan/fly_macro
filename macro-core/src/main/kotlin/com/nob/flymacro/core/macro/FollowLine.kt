package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.Leg
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Flies along a power line, as far from it as the drone is at the start: to the side and in height.
 * The nose keeps its angle to the line, so the camera keeps looking at it.
 *
 * It only knows the points of the line it was given. The wires hang lower between them.
 */
class FollowLine private constructor(
    private val start: DroneState,
    private val frame: LocalFrame,
    private val legs: List<Leg>,
    private val speedMps: Double,
) : Macro {
    override val type = Companion
    override val doing get() = "Following the line, ${toGoM.roundToInt()} m to go"

    val lengthM = legs.sumOf { it.lengthM }

    private var current = 0
    private var toGoM = lengthM
    private val settled = Settled()

    override fun next(state: DroneState): MacroStep {
        val here = frame.toLocal(state.position)
        if (current < legs.lastIndex && legs[current].lengthM - legs[current].alongM(here) < CORNER_M) current++

        val leg = legs[current]
        val alongM = leg.alongM(here)
        val legToGoM = leg.lengthM - alongM
        toGoM = legToGoM + legs.drop(current + 1).sumOf { it.lengthM }
        val isOver = current == legs.lastIndex && abs(legToGoM) < DISTANCE_OK_M
        if (settled.check(isOver, state.timeMs)) return MacroStep.Done

        val offPathM = leg.rightM(here)
        val lowM = leg.heightAt(alongM) - state.heightM
        val limitMs = legs.size * LEG_LIMIT_MS + (2000 * lengthM / speedMps).toLong()
        when {
            abs(offPathM) > MAX_OFF_PATH_M -> return MacroStep.Abort("the drone drifted off its path")
            abs(lowM) > MAX_OFF_PATH_M -> return MacroStep.Abort("the drone could not keep its height")
            state.timeMs - start.timeMs > limitMs -> return MacroStep.Abort("it took too long")
        }

        val aheadMps = approachSpeed(legToGoM, speedMps, endMps = cornerSpeed())
        return MacroStep.Move(
            steer(
                state,
                courseDeg = leg.courseDeg,
                headingDeg = start.headingDeg + turnBetween(legs.first().courseDeg, leg.courseDeg),
                aheadMps = aheadMps,
                rightMps = correction(-offPathM),
                upMps = aheadMps * leg.slope + correction(lowM),
            ),
        )
    }

    /** Slower for sharper corners, and zero at the end. */
    private fun cornerSpeed(): Double {
        val next = legs.getOrNull(current + 1) ?: return 0.0
        val turnDeg = abs(turnBetween(legs[current].courseDeg, next.courseDeg))
        return (speedMps * (1 - turnDeg / 45.0)).coerceAtLeast(MIN_CORNER_MPS)
    }

    companion object : MacroType {
        override val id = "follow-line"
        override val name = "Follow line"
        override val description = "Flies along the line at the distance and height the drone has when it starts, and " +
            "keeps looking the same way. Mark at least two points of the line with the laser first, such as the tops of " +
            "two towers. It flies towards the last point, or back from there."

        val SPEED = Setting("speed", "Speed", "m/s", default = 3.0, min = 0.5, max = 10.0, step = 0.5)
        val MIN_AWAY = Setting("min-away", "Closest to the line", "m", default = 5.0, min = 3.0, max = 50.0, step = 1.0)
        val MAX_LENGTH = Setting("max-length", "Longest flight", "m", default = 500.0, min = 50.0, max = 3000.0, step = 50.0)
        override val settings = listOf(SPEED, MIN_AWAY, MAX_LENGTH)

        private const val DISTANCE_OK_M = 0.3
        private const val CORNER_M = 0.5
        private const val MIN_CORNER_MPS = 0.5
        private const val LEG_LIMIT_MS = 20_000L
        private const val MAX_OFF_PATH_M = 3.0
        private const val MAX_AWAY_M = 100.0
        private const val MAX_START_MPS = 1.0
        private const val MAX_SLOPE = 0.7
        private const val MIN_LENGTH_M = 5.0
        private const val SAME_PLACE_M = 1.0

        override fun plan(situation: Situation, values: SettingValues): MacroPlan {
            val state = situation.drone
            if (!state.acceptsCommands) return MacroPlan.NotReady("Take off first")

            val frame = LocalFrame(state.latitude, state.longitude)
            val here = frame.toLocal(state.position)
            val points = situation.line.map(frame::toLocal).withoutRepeats()
            if (points.size < 2) return MacroPlan.NotReady("Mark at least two points of the line")
            if (state.speedMps > MAX_START_MPS) return MacroPlan.NotReady("Stop the drone first")

            val place = Place(points, here).takeIf { it.toGoM >= MIN_LENGTH_M } ?: Place(points.reversed(), here)
            val awayM = hypot(place.rightM, place.aboveM)
            val minM = values[MIN_AWAY]
            val reason = when {
                place.toGoM < MIN_LENGTH_M -> "The line is too short"
                place.aboveM < 0 && abs(place.rightM) < minM -> "The drone is under the line"
                awayM < minM -> "Only ${awayM.toInt()} m from the line, needs ${minM.toInt()}"
                awayM > MAX_AWAY_M -> "Too far from the line: ${ceil(awayM).toInt()} m"
                else -> null
            }
            if (reason != null) return MacroPlan.NotReady(reason)

            val legs = place.route()?.zipWithNext(::Leg)
                ?: return MacroPlan.NotReady("The line turns too sharply to follow from here")
            val macro = FollowLine(state, frame, legs, values[SPEED])
            return when {
                macro.lengthM > values[MAX_LENGTH] ->
                    MacroPlan.NotReady("Too long: ${ceil(macro.lengthM).toInt()} m, limit ${values[MAX_LENGTH].toInt()}")
                legs.any { abs(it.slope) > MAX_SLOPE } -> MacroPlan.NotReady("The line is too steep")
                else -> MacroPlan.Ready(macro, "${macro.lengthM.roundToInt()} m, ${awayM.roundToInt()} m from it")
            }
        }

        private fun List<LocalPoint>.withoutRepeats() = fold(emptyList<LocalPoint>()) { kept, point ->
            if (kept.isNotEmpty() && kept.last().distanceTo(point) < SAME_PLACE_M) kept else kept + point
        }

        private fun LocalPoint.distanceTo(other: LocalPoint) = hypot(northM - other.northM, eastM - other.eastM)

        /** Where the drone is, seen from the line. */
        private class Place(private val line: List<LocalPoint>, private val here: LocalPoint) {
            private val legs = line.zipWithNext(::Leg)
            private val index: Int

            init {
                val nearest = legs.indices.minBy { i ->
                    val leg = legs[i]
                    // The ends of the line go on for ever, its corners do not.
                    val from = if (i == 0) Double.NEGATIVE_INFINITY else 0.0
                    val to = if (i == legs.lastIndex) Double.POSITIVE_INFINITY else leg.lengthM
                    val alongM = leg.alongM(here)
                    hypot(leg.rightM(here), alongM - alongM.coerceIn(from, to))
                }
                val isPast = legs[nearest].alongM(here) > legs[nearest].lengthM - SAME_PLACE_M
                index = if (isPast && nearest < legs.lastIndex) nearest + 1 else nearest
            }

            private val leg = legs[index]
            private val alongM = leg.alongM(here)

            val rightM = leg.rightM(here)
            val aboveM = here.upM - leg.heightAt(alongM)
            val toGoM = leg.lengthM - alongM + legs.drop(index + 1).sumOf { it.lengthM }

            /** The line moved to where the drone is, from the drone to the end. Null if a corner does not fit. */
            fun route(): List<LocalPoint>? {
                val route = mutableListOf(here)
                if (alongM < -SAME_PLACE_M) route += corner(leg.from, leg, leg)
                for (i in index + 1..line.lastIndex) {
                    val before = legs[i - 1]
                    val after = legs.getOrElse(i) { before }
                    if (abs(turnBetween(before.courseDeg, after.courseDeg)) > 100.0) return null

                    val next = corner(line[i], before, after)
                    val progressM = before.alongM(next) - before.alongM(route.last())
                    if (progressM <= 0) return null
                    if (progressM > SAME_PLACE_M || i == line.lastIndex) route += next
                }
                return route
            }

            /** Where the sides next to two legs meet, as far from both as the drone is. */
            private fun corner(point: LocalPoint, before: Leg, after: Leg): LocalPoint {
                val share = rightM / (1 + before.northShare * after.northShare + before.eastShare * after.eastShare)
                return LocalPoint(
                    northM = point.northM - (before.eastShare + after.eastShare) * share,
                    eastM = point.eastM + (before.northShare + after.northShare) * share,
                    upM = point.upM + aboveM,
                )
            }
        }
    }
}
