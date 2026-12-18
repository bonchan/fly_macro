package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.MoveCommand
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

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
 */
class CrossLine(private val plan: Plan.Ready, private val settings: Settings = Settings()) : Macro {

    /**
     * @property minAboveM refuses to cross closer than this above whatever the laser hit
     * @property maxForwardM refuses to fly further than this, in case the laser missed the line
     */
    data class Settings(
        val speedMps: Double = 4.0,
        val minAboveM: Double = 5.0,
        val maxForwardM: Double = 100.0,
    )

    sealed interface Plan {
        /** Fly [forwardM] towards [headingDeg], passing [aboveM] over whatever the laser hit. */
        data class Ready(
            val start: DroneState,
            val headingDeg: Double,
            val forwardM: Double,
            val aboveM: Double,
        ) : Plan

        data class NotReady(val reason: String) : Plan
    }

    private enum class Phase { LINING_UP, CROSSING, TURNING }

    override val name = NAME
    override var doing = "Lining up with the camera"
        private set

    private var phase = Phase.LINING_UP
    private var phaseStartMs = plan.start.timeMs
    private var onTargetSinceMs: Long? = null

    /** Sideways from the starting point. Stopping and turning can move the drone a little before it crosses. */
    private var pathM = 0.0

    override fun next(state: DroneState): MacroStep {
        val heading = Math.toRadians(plan.headingDeg)
        val northM = (state.latitude - plan.start.latitude) * METRES_PER_DEGREE
        val eastM = (state.longitude - plan.start.longitude) * METRES_PER_DEGREE *
            cos(Math.toRadians(plan.start.latitude))
        val toGoM = plan.forwardM - northM * cos(heading) - eastM * sin(heading)
        val sidewaysM = eastM * cos(heading) - northM * sin(heading)
        val lostHeightM = plan.start.heightM - state.heightM

        val onTarget = when (phase) {
            Phase.LINING_UP -> abs(turnLeft(state)) < TURN_OK_DEG && abs(state.camera.yawDeg) < TURN_OK_DEG
            Phase.CROSSING -> abs(toGoM) < DISTANCE_OK_M
            Phase.TURNING -> abs(turnLeft(state)) < TURN_OK_DEG
        }
        if (hasSettled(onTarget, state.timeMs)) {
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
            Phase.LINING_UP -> "Lining up with the camera"
            Phase.CROSSING -> "Crossing, ${toGoM.roundToInt()} m to go"
            Phase.TURNING -> "Turning 180°"
        }
        return MacroStep.Move(command(state, toGoM, offPathM, lostHeightM), centreCamera = phase == Phase.LINING_UP)
    }

    private fun begin(next: Phase, timeMs: Long) {
        phase = next
        phaseStartMs = timeMs
        onTargetSinceMs = null
    }

    /** On target for a moment, not just passing through it. */
    private fun hasSettled(onTarget: Boolean, timeMs: Long): Boolean {
        if (!onTarget) {
            onTargetSinceMs = null
            return false
        }
        val since = onTargetSinceMs ?: timeMs.also { onTargetSinceMs = it }
        return timeMs - since >= SETTLE_MS
    }

    private fun problem(state: DroneState, lostHeightM: Double, offPathM: Double): String? {
        val limitMs = when (phase) {
            Phase.LINING_UP, Phase.TURNING -> PHASE_LIMIT_MS
            Phase.CROSSING -> PHASE_LIMIT_MS + (2000 * plan.forwardM / settings.speedMps).toLong()
        }
        return when {
            lostHeightM > MAX_LOST_HEIGHT_M -> "the drone lost height"
            abs(offPathM) > MAX_OFF_PATH_M -> "the drone drifted off its path"
            state.timeMs - phaseStartMs > limitMs -> "it took too long"
            else -> null
        }
    }

    /** From -180 to 180, positive clockwise. */
    private fun turnLeft(state: DroneState): Double {
        val wanted = if (phase == Phase.TURNING) plan.headingDeg + 180.0 else plan.headingDeg
        return (wanted - state.headingDeg + 180.0).mod(360.0) - 180.0
    }

    private fun command(state: DroneState, toGoM: Double, offPathM: Double, lostHeightM: Double): MoveCommand {
        // Speeds along the path and to its right. While lining up, the drone just stops.
        var ahead = 0.0
        var aside = 0.0
        if (phase != Phase.LINING_UP) {
            val canStillBrake = sqrt(2 * BRAKING_MPS2 * toGoM.coerceAtLeast(0.0))
            ahead = (toGoM * GAIN).coerceIn(-CORRECTION_MPS, min(settings.speedMps, canStillBrake))
            aside = (-offPathM * GAIN).coerceIn(-CORRECTION_MPS, CORRECTION_MPS)
        }

        // The same speeds as seen from the nose, which points elsewhere while turning.
        val angle = Math.toRadians(plan.headingDeg - state.headingDeg)
        val turn = turnLeft(state)
        return MoveCommand(
            forwardMps = ahead * cos(angle) - aside * sin(angle),
            rightMps = ahead * sin(angle) + aside * cos(angle),
            upMps = (lostHeightM * GAIN).coerceIn(-CORRECTION_MPS, CORRECTION_MPS),
            yawRateDegPerSec = when {
                // Half a turn is as short one way as the other, so pick one and stay with it.
                abs(turn) > 170.0 -> TURN_DEG_PER_SEC
                else -> (turn * GAIN).coerceIn(-TURN_DEG_PER_SEC, TURN_DEG_PER_SEC)
            },
        )
    }

    companion object {
        const val NAME = "Cross + 180"

        private const val METRES_PER_DEGREE = 111_320.0
        private const val GAIN = 0.8
        private const val BRAKING_MPS2 = 1.0
        private const val CORRECTION_MPS = 0.5
        private const val TURN_DEG_PER_SEC = 45.0
        private const val TURN_OK_DEG = 1.5
        private const val DISTANCE_OK_M = 0.3
        private const val SETTLE_MS = 500L
        private const val PHASE_LIMIT_MS = 20_000L
        private const val MAX_LOST_HEIGHT_M = 1.5
        private const val MAX_OFF_PATH_M = 3.0
        private const val MIN_FORWARD_M = 2.0

        /** What the macro would do from here. Show it to the pilot before they start it. */
        fun plan(state: DroneState, settings: Settings = Settings()): Plan {
            if (!state.acceptsCommands) return Plan.NotReady("Take off first")
            val laserM = state.camera.laserM ?: return Plan.NotReady("No laser distance")

            val down = Math.toRadians(-state.camera.pitchDeg)
            val aboveM = laserM * sin(down)
            val forwardM = 2 * laserM * cos(down)
            return when {
                !aboveM.isFinite() || !forwardM.isFinite() -> Plan.NotReady("No laser distance")
                aboveM <= 0.0 -> Plan.NotReady("Look down at the line")
                aboveM < settings.minAboveM ->
                    Plan.NotReady("Only ${aboveM.roundToInt()} m above, needs ${settings.minAboveM.roundToInt()}")
                forwardM < MIN_FORWARD_M -> Plan.NotReady("Already over it")
                forwardM > settings.maxForwardM ->
                    Plan.NotReady("Too far: ${forwardM.roundToInt()} m, limit ${settings.maxForwardM.roundToInt()}")
                else -> Plan.Ready(state, (state.headingDeg + state.camera.yawDeg).mod(360.0), forwardM, aboveM)
            }
        }
    }
}
