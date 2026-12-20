package com.nob.flymacro.core.odometer

import com.nob.flymacro.core.drone.CameraState

/**
 * How the two cameras of the odometer have to look at the road: their angles, and what their lasers measure then.
 * The app keeps only one. A camera without a laser distance was saved without one.
 */
data class OdometerConfig(val left: CameraState, val right: CameraState) {

    /** For the app to save. [of] reads it, so never change the order. */
    fun toText(): String = listOf(left, right).joinToString(";") { "${it.pitchDeg} ${it.yawDeg} ${it.laserM ?: NO_LASER}" }

    companion object {
        private const val NO_LASER = "-"

        /** Until the pilot saves one. The left camera sees the cars from the side, and the right one from behind. */
        val DEFAULT = OdometerConfig(
            left = CameraState(pitchDeg = -45.0, yawDeg = 0.0, laserM = 60.0),
            right = CameraState(pitchDeg = -45.0, yawDeg = 40.0, laserM = 90.0),
        )

        /** What was saved, or [DEFAULT] if there is nothing or it is not readable. */
        fun of(text: String?): OdometerConfig {
            val cameras = text.orEmpty().split(';').map(::cameraOf)
            return OdometerConfig(
                left = cameras.getOrNull(0) ?: return DEFAULT,
                right = cameras.getOrNull(1) ?: return DEFAULT,
            )
        }

        private fun cameraOf(text: String): CameraState? {
            val parts = text.split(' ')
            if (parts.size != 3) return null
            val pitchDeg = parts[0].toNumber() ?: return null
            val yawDeg = parts[1].toNumber() ?: return null
            val laserM = if (parts[2] == NO_LASER) null else parts[2].toNumber() ?: return null
            return CameraState(yawDeg, pitchDeg, laserM)
        }

        private fun String.toNumber() = toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}
