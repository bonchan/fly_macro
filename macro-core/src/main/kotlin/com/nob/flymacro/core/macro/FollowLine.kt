package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.Leg
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.lines.Direction
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/**
 * Flies along a power line, as far to its side as the drone is at the start. First it turns the nose to where the pilot
 * wants it, and then the nose keeps that angle to the line.
 *
 * It only compares the heights of the line with each other, to climb and descend with it. How high the drone is above
 * the wires is up to the pilot: the file counts from sea level and the drone from where it took off.
 */
class FollowLine private constructor(
    private val start: DroneState,
    private val frame: LocalFrame,
    private val legs: List<Leg>,
    private val speedMps: Double,
    private val nose: Nose,
    private val noseDeg: Double,
    val endsAtLimit: Boolean,
) : Macro {
    /** Where the drone looks while it flies. The order is that of the options in the manager. */
    private enum class Nose(val option: String) {
        AS_IT_IS("As it is"),
        AHEAD("Ahead"),
        AT_THE_LINE("At the line"),
        SAME_ANGLE("Same angle"),
    }

    override val type = Companion
    override val doing
        get() = if (isTurning) "Turning the nose" else "Following the line, ${toGoM.roundToInt()} m to go"

    val lengthM = legs.sumOf { it.lengthM }

    private var current = 0
    private var toGoM = lengthM
    private var settled = Settled()
    private var isTurning = nose != Nose.AS_IT_IS
    private var phaseStartMs = start.timeMs

    /** How far along its route a place is. Right for the last place it flew to, and around it. */
    internal fun flownM(place: GeoPoint): Double =
        legs.take(current).sumOf { it.lengthM } + legs[current].alongM(frame.toLocal(place))

    /** How far to the side of its route a place is. */
    internal fun offPathM(place: GeoPoint): Double = legs[current].rightM(frame.toLocal(place))

    override fun next(state: DroneState): MacroStep {
        val here = frame.toLocal(state.position)
        if (isTurning) {
            turn(state, here)?.let { return it }
            isTurning = false
            settled = Settled()
            phaseStartMs = state.timeMs
        }
        if (current < legs.lastIndex && legs[current].lengthM - legs[current].alongM(here) < CORNER_M) current++

        val leg = legs[current]
        val alongM = leg.alongM(here)
        val legToGoM = leg.lengthM - alongM
        toGoM = legToGoM + legs.drop(current + 1).sumOf { it.lengthM }
        val isOver = current == legs.lastIndex && abs(legToGoM) < DISTANCE_OK_M
        if (settled.check(isOver, state.timeMs)) return MacroStep.Done

        val offPathM = leg.rightM(here)
        val lowM = leg.heightAt(alongM) - state.heightM
        val limitMs = legs.sumOf { LEG_LIMIT_MS + (2000 * it.lengthM / topSpeed(it)).toLong() }
        when {
            abs(offPathM) > MAX_OFF_PATH_M -> return MacroStep.Abort("the drone drifted off its path")
            abs(lowM) > MAX_OFF_PATH_M -> return MacroStep.Abort("the drone could not keep its height")
            state.timeMs - phaseStartMs > limitMs -> return MacroStep.Abort("it took too long")
        }

        val headingDeg = leg.courseDeg + noseDeg
        // After a corner, it only speeds up as the nose comes round.
        val topMps = min(topSpeed(leg), speedWhileTurning(turnBetween(state.headingDeg, headingDeg)))
        val aheadMps = approachSpeed(legToGoM, topMps, endMps = min(topMps, cornerSpeed()))
        return MacroStep.Move(
            steer(
                state,
                courseDeg = leg.courseDeg,
                headingDeg = headingDeg,
                aheadMps = aheadMps,
                rightMps = correction(-offPathM),
                upMps = aheadMps * leg.slope + correction(lowM),
            ),
        )
    }

    /** Stays in its place while the nose turns. Null when it is done. */
    private fun turn(state: DroneState, here: LocalPoint): MacroStep? {
        val leg = legs.first()
        val headingDeg = leg.courseDeg + noseDeg
        val isThere = abs(turnBetween(state.headingDeg, headingDeg)) < TURN_OK_DEG
        if (settled.check(isThere, state.timeMs)) return null
        if (state.timeMs - phaseStartMs > TURN_LIMIT_MS) return MacroStep.Abort("it took too long to turn")
        return MacroStep.Move(
            steer(
                state,
                courseDeg = leg.courseDeg,
                headingDeg = headingDeg,
                aheadMps = correction(-leg.alongM(here)),
                rightMps = correction(-leg.rightM(here)),
                upMps = correction(start.heightM - state.heightM),
            ),
        )
    }

    /** Slower where it is steep, because drones climb and descend slowly. */
    private fun topSpeed(leg: Leg) = min(speedMps, CLIMB_MPS / abs(leg.slope))

    /** A fast drone that turns sharply leaves its path. */
    private fun speedWhileTurning(turnDeg: Double) = SIDE_STEP_MPS / sin(Math.toRadians(abs(turnDeg).coerceAtMost(90.0)))

    /** Slower for sharper corners, so the drone does not cut or miss them, and zero at the end. */
    private fun cornerSpeed(): Double {
        val next = legs.getOrNull(current + 1) ?: return 0.0
        val turnDeg = abs(turnBetween(legs[current].courseDeg, next.courseDeg))
        val gentleMps = min(speedMps * (1 - turnDeg / 45.0), speedWhileTurning(turnDeg))
        return min(gentleMps, topSpeed(next)).coerceAtLeast(MIN_CORNER_MPS)
    }

    companion object : MacroType {
        override val id = "follow-line"
        override val name = "Follow line"
        override val description = "Flies along the line you selected on the map, as far to its side as the drone is " +
            "when it starts. It goes the way you take the photos, or to the side the nose leans to at first. With the nose " +
            "at “Same angle”, it looks at the line as much from the side as you do now, but always ahead, to reach the " +
            "next tower like this one. If the file has the heights of the line, the drone climbs and descends with it. If " +
            "not, it stays level: watch the ground."

        val SPEED = Setting.speed(default = 3.0, min = 0.5)
        val MIN_AWAY = Setting("min-away", "Do not start closer than", "m", default = 5.0, min = 0.0, max = 50.0, step = 1.0)
        val MAX_LENGTH = Setting("max-length", "Longest flight", "m", default = 500.0, min = 50.0, max = 3000.0, step = 50.0)
        val NOSE = Setting.choice("nose", "Nose", Nose.entries.map { it.option }, default = Nose.SAME_ANGLE.ordinal)
        val LAST_FLIGHTS = Setting.choice(
            "last-flights", "Stop where your last flights did",
            listOf("0 (no)", "1 flight") + (2..LastFlights.MOST).map { "$it flights" }, default = LastFlights.MOST,
        )
        override val settings = listOf(NOSE, SPEED, MIN_AWAY, MAX_LENGTH, LAST_FLIGHTS)

        /** Fewer flights do not tell what is usual, unless the pilot chose fewer. */
        private const val ENOUGH_FLIGHTS = 3

        private const val DISTANCE_OK_M = 0.3
        private const val CORNER_M = 0.5
        private const val MIN_CORNER_MPS = 0.5
        private const val SIDE_STEP_MPS = 1.5
        private const val CLIMB_MPS = 2.5
        private const val LEG_LIMIT_MS = 20_000L
        private const val TURN_LIMIT_MS = 20_000L
        private const val TURN_OK_DEG = 1.5
        private const val MAX_OFF_PATH_M = 3.0
        private const val MAX_AWAY_M = 100.0
        private const val MAX_START_MPS = 1.0
        private const val MAX_SLOPE = 0.7
        private const val MIN_LENGTH_M = 5.0
        private const val MAX_CORNER_DEG = 100.0
        private val COMPASS = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")
        private const val SAME_PLACE_M = 1.0

        override fun plan(situation: Situation, values: SettingValues): MacroPlan {
            val state = situation.drone
            if (!state.acceptsCommands) return MacroPlan.NotReady("Take off first")

            val line = situation.line ?: return MacroPlan.NotReady("Select a line on the map first")
            if (state.speedMps > MAX_START_MPS) return MacroPlan.NotReady("Stop the drone first")

            val frame = LocalFrame(state.latitude, state.longitude)
            val here = frame.toLocal(state.position)
            val points = line.points.map(frame::toLocal).withoutRepeats()
                .map { if (line.hasHeights) it else it.copy(upM = here.upM) }
            if (points.size < 2) return MacroPlan.NotReady("The line is too short")

            val forth = Place(points, here)
            if (forth.distanceM > MAX_AWAY_M) {
                return MacroPlan.NotReady("Too far from the line: ${ceil(forth.distanceM).toInt()} m")
            }
            val direction = situation.direction ?: Direction.leaning(forth.courseDeg, state.headingDeg)
                ?: return MacroPlan.NotReady("Take photos along the line, or turn the nose a bit to the side you want to go")
            val place = if (direction == Direction.FORTH) forth else Place(points.asReversed(), here)

            val sideM = abs(place.rightM)
            val minM = values[MIN_AWAY]
            if (place.toGoM < MIN_LENGTH_M) {
                val how = if (situation.direction == null) "Turn the nose" else "Select it again"
                return MacroPlan.NotReady("The line ends here. $how to go back")
            }
            if (sideM < minM) {
                return MacroPlan.NotReady("Only ${sideM.toInt()} m to the side of the line, needs ${minM.toInt()}")
            }
            val usualM = usualOf(situation.lastFlightsM, values[LAST_FLIGHTS].toInt())?.takeIf { it < values[MAX_LENGTH] }
            val maxM = usualM ?: values[MAX_LENGTH]
            val legs = place.route(maxM).zipWithNext(::Leg)
            val nose = Nose.entries[values[NOSE].toInt()]
            val noseDeg = when (nose) {
                Nose.AS_IT_IS -> turnBetween(legs.first().courseDeg, state.headingDeg)
                Nose.SAME_ANGLE -> lookingAhead(legs.first().courseDeg, state)
                Nose.AHEAD -> 0.0
                Nose.AT_THE_LINE -> if (place.rightM > 0) -90.0 else 90.0
            }
            val endsAtLimit = legs.sumOf { it.lengthM } > maxM - SAME_PLACE_M
            val macro = FollowLine(state, frame, legs, values[SPEED], nose, noseDeg, endsAtLimit)
            return when {
                macro.lengthM < MIN_LENGTH_M -> MacroPlan.NotReady("The line turns too sharply to follow from here")
                legs.any { abs(it.slope) > MAX_SLOPE } -> MacroPlan.NotReady("The line is too steep")
                else -> {
                    val way = COMPASS[(legs.first().courseDeg / 45).roundToInt() % COMPASS.size]
                    val level = if (line.hasHeights) "" else ", level"
                    val usual = if (endsAtLimit && usualM != null) " as usual" else ""
                    MacroPlan.Ready(macro, "${macro.lengthM.roundToInt()} m $way$usual, ${sideM.roundToInt()} m from its side$level")
                }
            }
        }

        /** The one in the middle of the last [count], so one odd flight does not change it. Null if there are too few. */
        private fun usualOf(lengthsM: List<Double>, count: Int): Double? {
            val sorted = lengthsM.takeLast(count).sorted()
            if (sorted.isEmpty() || sorted.size < min(count, ENOUGH_FLIGHTS)) return null
            return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
        }

        /**
         * Where to point the nose, from the course, to see the line at the same angle as now but ahead. After crossing it,
         * the camera looks back at the last tower, and this is the mirror image of that.
         */
        private fun lookingAhead(courseDeg: Double, state: DroneState): Double {
            val lookDeg = turnBetween(courseDeg, state.headingDeg + state.camera.yawDeg)
            val aheadDeg = if (abs(lookDeg) > 90) lookDeg.sign * 180 - lookDeg else lookDeg
            return turnBetween(0.0, aheadDeg - state.camera.yawDeg)
        }

        private fun List<LocalPoint>.withoutRepeats(): List<LocalPoint> {
            val kept = mutableListOf<LocalPoint>()
            for (point in this) if (kept.isEmpty() || kept.last().distanceTo(point) >= SAME_PLACE_M) kept += point
            return kept
        }

        private fun LocalPoint.distanceTo(other: LocalPoint) = hypot(northM - other.northM, eastM - other.eastM)

        /** Where the drone is, seen from the line. */
        private class Place(private val line: List<LocalPoint>, private val here: LocalPoint) {
            private val legs = line.zipWithNext(::Leg)
            private val index: Int

            init {
                val nearest = legs.indices.minBy { distanceTo(legs[it]) }
                val isPast = legs[nearest].alongM(here) > legs[nearest].lengthM - SAME_PLACE_M
                index = if (isPast && nearest < legs.lastIndex) nearest + 1 else nearest
            }

            private val leg = legs[index]
            private val alongM = leg.alongM(here)

            val courseDeg = leg.courseDeg
            val rightM = leg.rightM(here)
            val distanceM = distanceTo(leg)
            private val aboveM = here.upM - leg.heightAt(alongM)
            val toGoM = leg.lengthM - alongM + legs.drop(index + 1).sumOf { it.lengthM }

            private fun distanceTo(leg: Leg): Double {
                val alongM = leg.alongM(here)
                return hypot(leg.rightM(here), alongM - alongM.coerceIn(0.0, leg.lengthM))
            }

            /**
             * The line moved to where the drone is, from the drone to the end or until it is [maxM] long. It ends early
             * at a corner that does not fit, so it may have no more than the place of the drone.
             */
            fun route(maxM: Double): List<LocalPoint> {
                val route = mutableListOf(here)
                var leftM = maxM

                /** Returns whether the route goes on after this point. */
                fun add(point: LocalPoint): Boolean {
                    val next = Leg(route.last(), point)
                    route += if (next.lengthM > leftM) next.at(leftM) else point
                    leftM -= next.lengthM
                    return leftM > 0
                }

                if (alongM < -SAME_PLACE_M && !add(corner(leg.from, leg, leg))) return route
                for (i in index + 1..line.lastIndex) {
                    val before = legs[i - 1]
                    val after = legs.getOrElse(i) { before }
                    val isSharp = abs(turnBetween(before.courseDeg, after.courseDeg)) > MAX_CORNER_DEG
                    val isLast = isSharp || i == line.lastIndex
                    val next = corner(line[i], before, if (isSharp) before else after)
                    val progressM = before.alongM(next) - before.alongM(route.last())
                    if (progressM <= 0) break
                    if ((progressM > SAME_PLACE_M || isLast) && !add(next)) break
                    if (isLast) break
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
