package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.wall.WallPasses
import com.nob.flymacro.core.wall.WallStop
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Scans a wall of air: flies through the pilot's points, A, B, C, changes its height, flies back, C, B, A, and so on. The
 * nose always faces the wind, so it measures what comes with it.
 *
 * Going down starts at the height of the drone, because the pilot is usually high up by then, and at the closest end. It
 * ends with a pass at the heights of the points, never lower.
 */
object FlyWall : MacroType {
    override val id = "fly-wall"
    override val name = "Fly wall"
    override val description = "Flies through the points that are on, A, B, C, then changes height by the rise and flies " +
        "back, C, B, A, and so on, with the nose into the wind. With a negative rise it starts at the height of the drone " +
        "and goes down to the heights of the points, never lower. Going to the first point, it climbs first if needed, and " +
        "then flies straight there. It does not avoid obstacles."

    val SPEED = Setting.speed(default = 3.0, min = 0.5)
    val RISE = Setting(
        "rise", "Rise after each pass", "m", default = 5.0, min = -30.0, max = 30.0, step = 0.5, zeroMeans = "One pass",
    )
    val HIGHEST = Setting(
        "highest", "Do not go higher than", "m", default = 0.0, min = 0.0, max = 500.0, step = 5.0, zeroMeans = "No limit",
    )
    override val settings = listOf(SPEED, RISE, HIGHEST)

    /** With less to go down, a negative rise is probably a mistake. */
    private const val MIN_DESCENT_M = 1.0

    /** Close to its limit, a drone climbs slower and may not get there. */
    private const val LIMIT_MARGIN_M = 1.0
    private const val TOO_FAR_M = 1000.0
    private const val CLOSE_M = 5.0
    private const val MAX_START_MPS = 1.0

    override fun plan(situation: Situation, values: SettingValues): MacroPlan {
        whyNotYet(situation)?.let { return MacroPlan.NotReady(it) }
        val drone = situation.drone
        val passes = passesOf(situation, values)
        val fromA = passes.first(raisedM = 0.0, isForth = true)
        whyTooHigh(fromA, passes)?.let { return MacroPlan.NotReady(it) }

        val first = if (values[RISE] >= 0) fromA else {
            val fromEnd = passes.first(raisedM = 0.0, isForth = false)
            val closest = if (drone.metresTo(fromEnd) < drone.metresTo(fromA)) fromEnd else fromA
            closest.copy(raisedM = min(drone.heightM - closest.heightM, passes.roomM))
        }
        if (values[RISE] < 0 && first.raisedM < MIN_DESCENT_M) {
            return MacroPlan.NotReady("Climb first: with a negative rise it goes down to the points")
        }
        whyTooFar(first, drone)?.let { return MacroPlan.NotReady(it) }

        val from = "from ${first.point.name}${away(first, drone)}"
        val summary = if (passes.hasEnd) {
            val raises = passes.raises(first.raisedM).toList()
            val lastM = (if (values[RISE] < 0) passes.lowestM else passes.top.heightM + raises.last()).roundToInt()
            when {
                raises.size == 1 -> "1 pass $from"
                values[RISE] < 0 -> "${raises.size} passes $from, down to $lastM m"
                else -> "${raises.size} passes $from, up to $lastM m"
            }
        } else {
            "$from, ${RISE.describe(values[RISE])} higher each pass, with no end"
        }
        val route = WallRoute.along(passes, first, drone)
        return MacroPlan.Ready(flight(this, situation, values, route), summary)
    }

    /** Null if a flight along the wall could start. */
    internal fun whyNotYet(situation: Situation): String? = when {
        !situation.drone.acceptsCommands -> "Take off first"
        situation.wall.pointsOn.size < 2 -> "Set at least 2 points first"
        situation.wall.windFromDeg == null -> "Set the wind first"
        situation.drone.speedMps > MAX_START_MPS -> "Stop the drone first"
        else -> null
    }

    internal fun whyTooHigh(stop: WallStop, passes: WallPasses): String? {
        if (passes.fits(stop.raisedM)) return null
        val heightM = (passes.top.heightM + stop.raisedM).roundToInt()
        return "Pass ${stop.pass} goes up to $heightM m, and the limit is ${passes.highestM.roundToInt()} m"
    }

    internal fun whyTooFar(stop: WallStop, drone: DroneState): String? {
        val awayM = drone.metresTo(stop)
        return if (awayM > TOO_FAR_M) "${stop.point.name} is ${ceil(awayM).toInt()} m away. Fly closer first" else null
    }

    internal fun away(stop: WallStop, drone: DroneState): String {
        val awayM = drone.metresTo(stop)
        return if (awayM > CLOSE_M) " (${awayM.roundToInt()} m away)" else ""
    }

    internal fun passesOf(situation: Situation, values: SettingValues): WallPasses {
        val chosenM = values[HIGHEST].takeIf { it > 0 } ?: Double.POSITIVE_INFINITY
        val possibleM = situation.drone.heightLimitM?.minus(LIMIT_MARGIN_M) ?: Double.POSITIVE_INFINITY
        return WallPasses(situation.wall.pointsOn, values[RISE], min(chosenM, possibleM))
    }

    internal fun flight(type: MacroType, situation: Situation, values: SettingValues, route: WallRoute) =
        WallFlight(type, situation.drone, situation.wall.windFromDeg ?: situation.drone.headingDeg, values[SPEED], route)
}

/**
 * Goes on with the last [FlyWall] that stopped before the end, also if the app closed in between. It uses the settings of
 * now, so the pilot can stop to change the speed or to come back down.
 *
 * If the drone is still on its way between two points, it goes on from there. If not, it goes back to the last point.
 */
object ContinueWall : MacroType {
    override val id = "continue-wall"
    override val name = "Continue wall"
    override val description = "Goes on with the last wall, if something stopped it: from where the drone is, if it is " +
        "still between the two points, or else from the last point, on the same pass. It uses the settings of " +
        "“${FlyWall.name}” as they are now, so you can stop to change them, for example to come back down."
    override val settings = emptyList<Setting>()

    private const val ON_THE_WAY_M = 2.0

    override fun plan(situation: Situation, values: SettingValues): MacroPlan {
        val place = situation.wall.place ?: return MacroPlan.NotReady("There is no wall to continue")
        FlyWall.whyNotYet(situation)?.let { return MacroPlan.NotReady(it) }
        val drone = situation.drone
        val passes = FlyWall.passesOf(situation, situation.wallValues)
        val next = passes.find(place) ?: return MacroPlan.NotReady("Nothing is left of that wall")
        FlyWall.whyTooHigh(next, passes)?.let { return MacroPlan.NotReady(it) }

        val before = passes.before(next)
        val frame = LocalFrame(drone.latitude, drone.longitude)
        val isOnTheWay = before != null &&
            Straight(frame.placeOf(before), frame.placeOf(next)).distanceM(frame.toLocal(drone.position)) < ON_THE_WAY_M
        val route: WallRoute
        val summary: String
        if (before != null && isOnTheWay) {
            route = WallRoute.onTheWay(passes, before, next, drone)
            summary = "pass ${next.pass}, on to ${next.point.name} at ${next.heightM.roundToInt()} m"
        } else {
            val first = before ?: next
            FlyWall.whyTooFar(first, drone)?.let { return MacroPlan.NotReady(it) }
            route = WallRoute.along(passes, first, drone)
            val from = "from ${first.point.name}${FlyWall.away(first, drone)}"
            summary = "pass ${next.pass} $from, at ${first.heightM.roundToInt()} m"
        }
        return MacroPlan.Ready(FlyWall.flight(this, situation, situation.wallValues, route), summary)
    }
}
