package com.nob.flymacro.core.drone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DroneLimitsTest {
    private val limits = DroneLimits(maxHorizontalMps = 5.0, maxVerticalMps = 2.0, maxYawRateDegPerSec = 30.0)

    @Test
    fun `command inside the limits is unchanged`() {
        val command = MoveCommand(forwardMps = 3.0, rightMps = -1.0, upMps = 1.5, yawRateDegPerSec = -20.0)
        assertEquals(command, limits.clamp(command))
    }

    @Test
    fun `diagonal speed is limited as a whole and keeps its direction`() {
        val clamped = limits.clamp(MoveCommand(forwardMps = 6.0, rightMps = -8.0))
        assertEquals(3.0, clamped.forwardMps, 1e-9)
        assertEquals(-4.0, clamped.rightMps, 1e-9)
    }

    @Test
    fun `vertical speed and turn rate are limited both ways`() {
        val up = limits.clamp(MoveCommand(upMps = 9.0, yawRateDegPerSec = 90.0))
        val down = limits.clamp(MoveCommand(upMps = -9.0, yawRateDegPerSec = -90.0))
        assertEquals(MoveCommand(upMps = 2.0, yawRateDegPerSec = 30.0), up)
        assertEquals(MoveCommand(upMps = -2.0, yawRateDegPerSec = -30.0), down)
    }

    @Test
    fun `broken numbers become a hover`() {
        assertEquals(MoveCommand.HOVER, limits.clamp(MoveCommand(forwardMps = Double.NaN, upMps = 1.0)))
        assertEquals(MoveCommand.HOVER, limits.clamp(MoveCommand(yawRateDegPerSec = Double.POSITIVE_INFINITY)))
    }

    @Test
    fun `limits must be positive numbers`() {
        assertThrows(IllegalArgumentException::class.java) { DroneLimits(0.0, 2.0, 30.0) }
        assertThrows(IllegalArgumentException::class.java) { DroneLimits(5.0, Double.NaN, 30.0) }
    }
}
