package com.nob.flymacro.core.drone

import kotlin.math.abs

/** Which stick does what. Pilots choose this on the controller. */
enum class StickMode { MODE_1, MODE_2, MODE_3 }

/** Stick positions from -1 to 1. Up and right are positive. */
data class Sticks(
    val leftHorizontal: Double = 0.0,
    val leftVertical: Double = 0.0,
    val rightHorizontal: Double = 0.0,
    val rightVertical: Double = 0.0,
) {
    /** The pilot is touching them: more than the little noise they have at rest. */
    val areMoved: Boolean
        get() = listOf(leftHorizontal, leftVertical, rightHorizontal, rightVertical).any { abs(it) > 0.1 }

    /** What the pilot is asking the drone to do. */
    fun toCommand(mode: StickMode, limits: DroneLimits): MoveCommand {
        val command = when (mode) {
            StickMode.MODE_1 -> command(leftVertical, rightHorizontal, rightVertical, leftHorizontal, limits)
            StickMode.MODE_2 -> command(rightVertical, rightHorizontal, leftVertical, leftHorizontal, limits)
            StickMode.MODE_3 -> command(leftVertical, leftHorizontal, rightVertical, rightHorizontal, limits)
        }
        return limits.clamp(command)
    }

    private fun command(forward: Double, right: Double, up: Double, turn: Double, limits: DroneLimits) = MoveCommand(
        forwardMps = forward * limits.maxHorizontalMps,
        rightMps = right * limits.maxHorizontalMps,
        upMps = up * limits.maxVerticalMps,
        yawRateDegPerSec = turn * limits.maxYawRateDegPerSec,
    )
}
