package com.nob.flymacro.core.drone

/**
 * What a macro knows about the drone at one moment. Each app fills this in from its own DJI SDK.
 *
 * @property timeMs monotonic clock in milliseconds, so macros never read the clock themselves
 * @property heightM metres above the take-off point
 * @property headingDeg where the nose points: 0 is north, 90 is east
 * @property speedMps in any direction
 * @property acceptsCommands in the air, and not taking off, landing or returning home
 * @property heightLimitM the drone does not climb higher than this. Null if it does not tell.
 */
data class DroneState(
    val timeMs: Long,
    val latitude: Double,
    val longitude: Double,
    val heightM: Double,
    val headingDeg: Double,
    val speedMps: Double,
    val acceptsCommands: Boolean,
    val camera: CameraState = CameraState(),
    val heightLimitM: Double? = null,
) {
    val position get() = GeoPoint(latitude, longitude, heightM)
}

/**
 * Where the camera points.
 *
 * @property yawDeg from the drone's nose, positive to the right
 * @property pitchDeg 0 is level, -90 is straight down
 * @property laserM distance the laser measures, or null when it is off or measures nothing
 */
data class CameraState(
    val yawDeg: Double = 0.0,
    val pitchDeg: Double = 0.0,
    val laserM: Double? = null,
)
