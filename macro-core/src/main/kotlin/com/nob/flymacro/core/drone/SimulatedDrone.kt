package com.nob.flymacro.core.drone

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * A simple pretend drone for demo mode and for testing macros without hardware.
 *
 * It follows speed commands with a short lag, like a real drone, but has no wind, battery or obstacles.
 * It says nothing about how a real drone behaves near wires.
 */
class SimulatedDrone(homeLatitude: Double, homeLongitude: Double, private val limits: DroneLimits) {
    enum class Phase { ON_GROUND, TAKING_OFF, FLYING, RETURNING_HOME, LANDING }

    private val home = LocalFrame(homeLatitude, homeLongitude)

    var phase = Phase.ON_GROUND
        private set

    /** Metres from home. */
    var northM = 0.0
        private set
    var eastM = 0.0
        private set
    var heightM = 0.0
        private set
    var headingDeg = 0.0
        private set

    /** Where the camera points, as in [CameraState]. It turns together with the drone. */
    var cameraYawDeg = 0.0
        private set
    var cameraPitchDeg = -10.0
        private set

    /** Current speeds relative to the nose. */
    var velocity = MoveCommand.HOVER
        private set

    private var timeMs = 0L

    /** The height to climb to before flying home. */
    var returnHeightM = 30.0

    /** It does not climb higher than this. Null for no limit. */
    var heightLimitM: Double? = null

    val distanceHomeM: Double get() = hypot(northM, eastM)

    val state: DroneState
        get() {
            val position = home.toGeo(LocalPoint(northM, eastM, heightM))
            return DroneState(
                timeMs = timeMs,
                latitude = position.latitude,
                longitude = position.longitude,
                heightM = heightM,
                headingDeg = headingDeg,
                speedMps = hypot(hypot(velocity.forwardMps, velocity.rightMps), velocity.upMps),
                acceptsCommands = phase == Phase.FLYING,
                camera = CameraState(yawDeg = cameraYawDeg, pitchDeg = cameraPitchDeg),
                heightLimitM = heightLimitM,
            )
        }

    fun takeOff() {
        if (phase == Phase.ON_GROUND) phase = Phase.TAKING_OFF
    }

    fun land() {
        if (phase != Phase.ON_GROUND) phase = Phase.LANDING
    }

    fun returnHome() {
        if (phase != Phase.ON_GROUND) phase = Phase.RETURNING_HOME
    }

    /** Stops landing or returning home, and hovers. */
    fun cancel() {
        if (phase == Phase.LANDING || phase == Phase.RETURNING_HOME) phase = Phase.FLYING
    }

    fun turnCamera(yawDegPerSec: Double, pitchDegPerSec: Double, elapsedMs: Long) {
        cameraYawDeg = (cameraYawDeg + yawDegPerSec * elapsedMs / 1000).coerceIn(-MAX_CAMERA_YAW_DEG, MAX_CAMERA_YAW_DEG)
        cameraPitchDeg = (cameraPitchDeg + pitchDegPerSec * elapsedMs / 1000)
            .coerceIn(MIN_CAMERA_PITCH_DEG, MAX_CAMERA_PITCH_DEG)
    }

    /** Turns the camera back in line with the nose, a bit more every time it is called. */
    fun centreCamera(elapsedMs: Long) {
        val step = CENTRE_CAMERA_DEG_PER_SEC * elapsedMs / 1000
        cameraYawDeg -= cameraYawDeg.coerceIn(-step, step)
    }

    /** Tilts the camera towards [pitchDeg], a bit more every time it is called. Returns whether it is there. */
    fun tiltCamera(pitchDeg: Double, elapsedMs: Long): Boolean {
        val goal = pitchDeg.coerceIn(MIN_CAMERA_PITCH_DEG, MAX_CAMERA_PITCH_DEG)
        val step = TILT_CAMERA_DEG_PER_SEC * elapsedMs / 1000
        cameraPitchDeg = goal.coerceIn(cameraPitchDeg - step, cameraPitchDeg + step)
        return cameraPitchDeg == goal
    }

    /** Moves time forward by [elapsedMs]. [command] only counts while the pilot or a macro is in control. */
    fun step(command: MoveCommand, elapsedMs: Long): DroneState {
        require(elapsedMs >= 0) { "Time cannot go backwards: $elapsedMs" }
        timeMs += elapsedMs
        val seconds = elapsedMs / 1000.0

        val wanted = when (phase) {
            Phase.ON_GROUND -> MoveCommand.HOVER
            Phase.TAKING_OFF -> MoveCommand(upMps = AUTO_VERTICAL_MPS)
            Phase.FLYING -> command
            Phase.RETURNING_HOME -> towardsHome()
            Phase.LANDING -> MoveCommand(upMps = -AUTO_VERTICAL_MPS)
        }
        move(limits.clamp(wanted), seconds)

        when {
            phase == Phase.TAKING_OFF && heightM >= TAKE_OFF_HEIGHT_M -> phase = Phase.FLYING
            phase == Phase.RETURNING_HOME && distanceHomeM < ARRIVED_M -> phase = Phase.LANDING
            phase == Phase.LANDING && heightM <= 0.0 -> {
                phase = Phase.ON_GROUND
                velocity = MoveCommand.HOVER
            }
        }
        return state
    }

    private fun move(target: MoveCommand, seconds: Double) {
        val share = min(1.0, seconds / LAG_SECONDS)
        fun ease(from: Double, to: Double) = from + (to - from) * share
        velocity = MoveCommand(
            forwardMps = ease(velocity.forwardMps, target.forwardMps),
            rightMps = ease(velocity.rightMps, target.rightMps),
            upMps = ease(velocity.upMps, target.upMps),
            yawRateDegPerSec = ease(velocity.yawRateDegPerSec, target.yawRateDegPerSec),
        )

        headingDeg = (headingDeg + velocity.yawRateDegPerSec * seconds).mod(360.0)
        val heading = Math.toRadians(headingDeg)
        northM += (velocity.forwardMps * cos(heading) - velocity.rightMps * sin(heading)) * seconds
        eastM += (velocity.forwardMps * sin(heading) + velocity.rightMps * cos(heading)) * seconds
        val limitM = heightLimitM?.coerceAtLeast(heightM) ?: Double.POSITIVE_INFINITY
        heightM = (heightM + velocity.upMps * seconds).coerceAtLeast(0.0)
        if (heightM > limitM) {
            heightM = limitM
            velocity = velocity.copy(upMps = 0.0)
        }
    }

    /** Climb first, then turn towards home, then fly there. */
    private fun towardsHome(): MoveCommand {
        if (distanceHomeM >= ARRIVED_M && heightM < returnHeightM - 0.5) return MoveCommand(upMps = AUTO_VERTICAL_MPS)

        val homeHeading = Math.toDegrees(atan2(-eastM, -northM))
        val turn = (homeHeading - headingDeg + 180.0).mod(360.0) - 180.0
        return MoveCommand(
            forwardMps = if (abs(turn) < 5.0) min(limits.maxHorizontalMps, distanceHomeM / 2) else 0.0,
            yawRateDegPerSec = turn,
        )
    }

    private companion object {
        const val LAG_SECONDS = 0.6
        const val AUTO_VERTICAL_MPS = 1.5
        const val TAKE_OFF_HEIGHT_M = 1.2
        const val ARRIVED_M = 0.5
        const val MAX_CAMERA_YAW_DEG = 170.0
        const val MIN_CAMERA_PITCH_DEG = -90.0
        const val MAX_CAMERA_PITCH_DEG = 30.0
        const val CENTRE_CAMERA_DEG_PER_SEC = 60.0
        const val TILT_CAMERA_DEG_PER_SEC = 60.0
    }
}
