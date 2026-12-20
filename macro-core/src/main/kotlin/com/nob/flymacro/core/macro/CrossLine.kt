package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.LocalFrame
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Crosses over a power line and turns round, to see it from the other side.
 *
 * The laser distance and the camera's tilt give a triangle. Its level side is the distance to the line, so
 * flying twice that at the same height ends just as far away on the other side:
 *
 *     drone ----- level side ----- * ----- same again ----- drone
 *           \                      |
 *             laser                | height above the line
 *                 \                |
 *                   ------------- line
 *
 * It first turns the drone to where the camera looks, because that is the way to cross.
 *
 * @property courseDeg the way to cross
 * @property aboveM height over whatever the laser hit
 */
class CrossLine private constructor(
    private val start: DroneState,
    private val courseDeg: Double,
    val forwardM: Double,
    val aboveM: Double,
    private val speedMps: Double,
) : Macro {
    private enum class Phase { LINING_UP, CROSSING, TURNING }

    override val type = Companion
    override var doing = LINING_UP
        private set

    private val frame = LocalFrame(start.latitude, start.longitude)
    private var phase = Phase.LINING_UP
    private var phaseStartMs = start.timeMs
    private var settled = Settled()

    /** Sideways from the starting point. Stopping and turning can move the drone a little before it crosses. */
    private var pathM = 0.0

    override fun next(state: DroneState): MacroStep {
        val course = Math.toRadians(courseDeg)
        val here = frame.toLocal(state.position)
        val toGoM = forwardM - here.northM * cos(course) - here.eastM * sin(course)
        val sidewaysM = here.eastM * cos(course) - here.northM * sin(course)
        val lostHeightM = start.heightM - state.heightM

        val onTarget = when (phase) {
            Phase.LINING_UP -> abs(turnLeft(state)) < TURN_OK_DEG && abs(state.camera.yawDeg) < TURN_OK_DEG
            Phase.CROSSING -> abs(toGoM) < DISTANCE_OK_M
            Phase.TURNING -> abs(turnLeft(state)) < TURN_OK_DEG
        }
        if (settled.check(onTarget, state.timeMs)) {
            when (phase) {
                Phase.LINING_UP -> {
                    pathM = sidewaysM
                    begin(Phase.CROSSING, state.timeMs)
                }
                Phase.CROSSING -> begin(Phase.TURNING, state.timeMs)
                Phase.TURNING -> return MacroStep.Done
            }
        }

        val offPathM = if (phase == Phase.LINING_UP) 0.0 else sidewaysM - pathM
        problem(state, lostHeightM, offPathM)?.let { return MacroStep.Abort(it) }

        doing = when (phase) {
            Phase.LINING_UP -> LINING_UP
            Phase.CROSSING -> "Crossing, ${toGoM.roundToInt()} m to go"
            Phase.TURNING -> "Turning 180°"
        }
        val command = steer(
            state,
            courseDeg = courseDeg,
            headingDeg = wantedHeadingDeg,
            // While lining up, the drone just stops.
            aheadMps = if (phase == Phase.LINING_UP) 0.0 else approachSpeed(toGoM, speedMps),
            rightMps = correction(-offPathM),
            upMps = correction(lostHeightM),
        )
        return MacroStep.Move(command, centreCamera = phase == Phase.LINING_UP)
    }

    private val wantedHeadingDeg get() = if (phase == Phase.TURNING) courseDeg + 180.0 else courseDeg

    private fun turnLeft(state: DroneState) = turnBetween(state.headingDeg, wantedHeadingDeg)

    private fun begin(next: Phase, timeMs: Long) {
        phase = next
        phaseStartMs = timeMs
        settled = Settled()
    }

    private fun problem(state: DroneState, lostHeightM: Double, offPathM: Double): String? {
        val limitMs = when (phase) {
            Phase.LINING_UP, Phase.TURNING -> PHASE_LIMIT_MS
            Phase.CROSSING -> PHASE_LIMIT_MS + (2000 * forwardM / speedMps).toLong()
        }
        return when {
            lostHeightM > MAX_LOST_HEIGHT_M -> "the drone lost height"
            abs(offPathM) > MAX_OFF_PATH_M -> "the drone drifted off its path"
            state.timeMs - phaseStartMs > limitMs -> "it took too long"
            else -> null
        }
    }

    companion object : MacroType {
        override val id = "cross-line"
        override val name = "Cross + 180"
        override val description = "Crosses over the line at the same height and turns round, to end just as far away on " +
            "the other side. Aim the laser at the line first: it crosses where the camera looks."

        val SPEED = Setting("speed", "Speed", "m/s", default = 4.0, min = 1.0, max = 10.0, step = 0.5)
        val MIN_ABOVE = Setting("min-above", "Lowest height over the line", "m", default = 5.0, min = 3.0, max = 30.0, step = 1.0)
        val MAX_FORWARD = Setting("max-forward", "Longest crossing", "m", default = 100.0, min = 20.0, max = 300.0, step = 10.0)
        override val settings = listOf(SPEED, MIN_ABOVE, MAX_FORWARD)

        private const val LINING_UP = "Lining up with the camera"
        private const val TURN_OK_DEG = 1.5
        private const val DISTANCE_OK_M = 0.3
        private const val PHASE_LIMIT_MS = 20_000L
        private const val MAX_LOST_HEIGHT_M = 1.5
        private const val MAX_OFF_PATH_M = 3.0
        private const val MIN_FORWARD_M = 2.0

        override fun plan(situation: Situation, values: SettingValues): MacroPlan {
            val state = situation.drone
            if (!state.acceptsCommands) return MacroPlan.NotReady("Take off first")
            val laserM = state.camera.laserM?.takeIf { it.isFinite() }
                ?: return MacroPlan.NotReady("Turn the laser on and aim at the line")

            val down = Math.toRadians(-state.camera.pitchDeg)
            val aboveM = laserM * sin(down)
            val forwardM = 2 * laserM * cos(down)
            val reason = when {
                aboveM <= 0.0 -> "Look down at the line"
                aboveM < values[MIN_ABOVE] -> "Only ${aboveM.toInt()} m above, needs ${values[MIN_ABOVE].toInt()}"
                forwardM < MIN_FORWARD_M -> "Already over it"
                forwardM > values[MAX_FORWARD] ->
                    "Too far: ${ceil(forwardM).toInt()} m, limit ${values[MAX_FORWARD].toInt()}"
                else -> null
            }
            if (reason != null) return MacroPlan.NotReady(reason)

            val courseDeg = (state.headingDeg + state.camera.yawDeg).mod(360.0)
            return MacroPlan.Ready(
                CrossLine(state, courseDeg, forwardM, aboveM, values[SPEED]),
                summary = "${forwardM.roundToInt()} m, ${aboveM.roundToInt()} m above",
            )
        }
    }
}
