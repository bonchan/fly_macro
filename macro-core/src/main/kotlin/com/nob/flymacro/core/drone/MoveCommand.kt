package com.nob.flymacro.core.drone

/**
 * A speed request relative to the drone's nose. Negative values mean back, left, down
 * and counterclockwise.
 *
 * DJI's own roll/pitch naming is easy to mix up, so only the app's DJI code should deal with it.
 */
data class MoveCommand(
    val forwardMps: Double = 0.0,
    val rightMps: Double = 0.0,
    val upMps: Double = 0.0,
    val yawRateDegPerSec: Double = 0.0,
) {
    companion object {
        val HOVER = MoveCommand()
    }
}
