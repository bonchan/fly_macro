package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.wall.WallPasses
import com.nob.flymacro.core.wall.WallPlace
import com.nob.flymacro.core.wall.WallStop
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Flies from one point of a wall to the next in straight lines, with the nose into the wind. It is what [FlyWall],
 * [ContinueWall] and [GoToPoint] do, each along its own [route].
 */
class WallFlight internal constructor(
    override val type: MacroType,
    start: DroneState,
    windFromDeg: Double,
    private val speedMps: Double,
    private val route: WallRoute,
) : Macro {
    /** Where the nose points. The pilot can change it on the way, from any thread. */
    @Volatile
    var windFromDeg = windFromDeg

    /** Where to continue if the flight stops now. Null before it gets to the wall, and at the end. Any thread can ask. */
    @Volatile
    var place: WallPlace? = null
        private set

    /** It did the whole wall, or as much as the drone can climb. So there is nothing to continue. */
    @Volatile
    var isOver = false
        private set

    private val targets = route.targets.iterator()
    private var target = targets.next()
    private var afterThat = nextTarget()
    private var flight = flightFrom(route.from, start.timeMs)

    init {
        if (route.isOnTheWay) place = target.stop?.asPlace
    }

    override val doing: String
        get() {
            if (flight.isTurning) return "Turning the nose into the wind"
            val what = place?.let { "Pass ${it.pass} to ${it.next}" } ?: "Going to ${route.firstName}"
            return "$what, ${flight.toGoM.roundToInt().coerceAtLeast(0)} m to ${flight.way}"
        }

    override fun next(state: DroneState): MacroStep {
        val here = route.frame.toLocal(state.position)
        while (true) {
            val step = flight.next(state, here, windFromDeg)
            if (step is MacroStep.Abort && flight.cannotClimb && place != null) finish()
            if (step != MacroStep.Done || !advance(state.timeMs)) return step
        }
    }

    /** Goes on to the next place. Returns false if that was the last one. */
    private fun advance(timeMs: Long): Boolean {
        val reached = target
        val next = afterThat
        if (next == null) {
            if (reached.stop != null) finish()
            return false
        }
        target = next
        afterThat = nextTarget()
        flight = flightFrom(reached.place, timeMs)
        if (reached.stop != null) place = next.stop?.asPlace
        return true
    }

    private fun finish() {
        place = null
        isOver = true
    }

    private fun nextTarget() = if (targets.hasNext()) targets.next() else null

    private fun flightFrom(from: LocalPoint, timeMs: Long) =
        StraightFlight(Straight(from, target.place), afterThat?.let { Straight(target.place, it.place) }, speedMps, timeMs)
}

/** A place to fly to. [stop] is null for those that are not part of the wall. */
internal class WallTarget(val place: LocalPoint, val stop: WallStop?)

/**
 * The places of a flight, in order.
 *
 * @property from where its first line starts
 * @property targets may have no end
 * @property firstName the point it goes to before the wall starts
 * @property isOnTheWay the drone is already on the wall, between [from] and the first target
 */
internal class WallRoute private constructor(
    val frame: LocalFrame,
    val from: LocalPoint,
    val targets: Sequence<WallTarget>,
    val firstName: String,
    val isOnTheWay: Boolean,
) {
    companion object {
        private const val SAME_PLACE_M = 0.5

        /** From the drone to [first], and then all of the wall from there. */
        fun along(passes: WallPasses, first: WallStop, drone: DroneState): WallRoute {
            val frame = LocalFrame(drone.latitude, drone.longitude)
            val here = frame.toLocal(drone.position)
            val wayThere = cornersTo(here, frame.placeOf(first)).map { WallTarget(it, null) }
            return WallRoute(frame, here, wayThere.asSequence() + passes.from(first, frame), first.point.name, isOnTheWay = false)
        }

        /** The drone is already between [before] and [next]. */
        fun onTheWay(passes: WallPasses, before: WallStop, next: WallStop, drone: DroneState): WallRoute {
            val frame = LocalFrame(drone.latitude, drone.longitude)
            return WallRoute(frame, frame.placeOf(before), passes.from(next, frame), next.point.name, isOnTheWay = true)
        }

        /** Only to [goal], at its own height. */
        fun to(goal: WallStop, drone: DroneState): WallRoute {
            val frame = LocalFrame(drone.latitude, drone.longitude)
            val here = frame.toLocal(drone.position)
            val place = frame.placeOf(goal)
            val targets = (cornersTo(here, place) + place).map { WallTarget(it, null) }
            return WallRoute(frame, here, targets.asSequence(), goal.point.name, isOnTheWay = false)
        }

        private fun WallPasses.from(first: WallStop, frame: LocalFrame) =
            generateSequence(first, ::after).map { WallTarget(frame.placeOf(it), it) }

        /** Climbs before it moves, and moves before it descends, because most obstacles are below. */
        private fun cornersTo(here: LocalPoint, goal: LocalPoint): List<LocalPoint> {
            val overM = max(here.upM, goal.upM)
            val corners = mutableListOf<LocalPoint>()
            for (corner in listOf(here.copy(upM = overM), goal.copy(upM = overM))) {
                val last = corners.lastOrNull() ?: here
                if (corner.distanceTo(last) > SAME_PLACE_M && corner.distanceTo(goal) > SAME_PLACE_M) corners += corner
            }
            return corners
        }
    }
}

internal fun LocalFrame.placeOf(stop: WallStop) = toLocal(stop.point.position.copy(heightM = stop.heightM))

/** As seen from above. */
internal fun DroneState.metresTo(stop: WallStop): Double =
    LocalFrame(latitude, longitude).placeOf(stop).let { hypot(it.northM, it.eastM) }
