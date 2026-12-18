package com.nob.flymacro.core.drone

import kotlin.math.hypot

/** Top speeds a macro may ask for. Each app supplies its own, because the drones differ. */
data class DroneLimits(
    val maxHorizontalMps: Double,
    val maxVerticalMps: Double,
    val maxYawRateDegPerSec: Double,
) {
    init {
        val all = listOf(maxHorizontalMps, maxVerticalMps, maxYawRateDegPerSec)
        require(all.all { it.isFinite() && it > 0.0 }) { "Limits must be positive numbers: $this" }
    }

    /**
     * Slows [command] down to these limits, keeping its horizontal direction.
     * A command containing NaN or infinity becomes a hover.
     */
    fun clamp(command: MoveCommand): MoveCommand {
        val values = with(command) { listOf(forwardMps, rightMps, upMps, yawRateDegPerSec) }
        if (values.any { !it.isFinite() }) return MoveCommand.HOVER

        val horizontal = hypot(command.forwardMps, command.rightMps)
        val scale = if (horizontal > maxHorizontalMps) maxHorizontalMps / horizontal else 1.0
        return MoveCommand(
            forwardMps = command.forwardMps * scale,
            rightMps = command.rightMps * scale,
            upMps = command.upMps.coerceIn(-maxVerticalMps, maxVerticalMps),
            yawRateDegPerSec = command.yawRateDegPerSec.coerceIn(-maxYawRateDegPerSec, maxYawRateDegPerSec),
        )
    }
}
