package com.nob.flymacro.core.drone

/** Where a camera of a [SimulatedDrone] points, as in [CameraState]. It turns together with the drone. */
class SimulatedCamera {
    var yawDeg = 0.0
        private set
    var pitchDeg = -10.0
        private set

    fun turn(yawDegPerSec: Double, pitchDegPerSec: Double, elapsedMs: Long) {
        yawDeg = (yawDeg + yawDegPerSec * elapsedMs / 1000).coerceIn(-MAX_YAW_DEG, MAX_YAW_DEG)
        pitchDeg = (pitchDeg + pitchDegPerSec * elapsedMs / 1000).coerceIn(MIN_PITCH_DEG, MAX_PITCH_DEG)
    }

    /** Tilts towards [goalDeg], a bit more every time it is called. Returns whether it is there. */
    fun tiltTo(goalDeg: Double, elapsedMs: Long): Boolean {
        val goal = goalDeg.coerceIn(MIN_PITCH_DEG, MAX_PITCH_DEG)
        pitchDeg = closer(pitchDeg, goal, elapsedMs)
        return pitchDeg == goal
    }

    /** The same to the sides. With 0 it ends in line with the nose. */
    fun turnTo(goalDeg: Double, elapsedMs: Long): Boolean {
        val goal = goalDeg.coerceIn(-MAX_YAW_DEG, MAX_YAW_DEG)
        yawDeg = closer(yawDeg, goal, elapsedMs)
        return yawDeg == goal
    }

    private fun closer(fromDeg: Double, goalDeg: Double, elapsedMs: Long): Double {
        val step = DEG_PER_SEC * elapsedMs / 1000
        return goalDeg.coerceIn(fromDeg - step, fromDeg + step)
    }

    private companion object {
        const val MAX_YAW_DEG = 170.0
        const val MIN_PITCH_DEG = -90.0
        const val MAX_PITCH_DEG = 30.0
        const val DEG_PER_SEC = 60.0
    }
}
