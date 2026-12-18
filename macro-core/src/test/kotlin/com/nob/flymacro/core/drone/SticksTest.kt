package com.nob.flymacro.core.drone

import org.junit.Assert.assertEquals
import org.junit.Test

class SticksTest {
    private val limits = DroneLimits(maxHorizontalMps = 10.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0)

    @Test
    fun `centred sticks mean hover`() {
        StickMode.entries.forEach { assertEquals(MoveCommand.HOVER, Sticks().toCommand(it, limits)) }
    }

    @Test
    fun `mode 2 flies with the right stick and climbs with the left`() {
        assertEquals(MoveCommand(forwardMps = 10.0), Sticks(rightVertical = 1.0).toCommand(StickMode.MODE_2, limits))
        assertEquals(MoveCommand(rightMps = -5.0), Sticks(rightHorizontal = -0.5).toCommand(StickMode.MODE_2, limits))
        assertEquals(MoveCommand(upMps = 4.0), Sticks(leftVertical = 1.0).toCommand(StickMode.MODE_2, limits))
        assertEquals(MoveCommand(yawRateDegPerSec = 60.0), Sticks(leftHorizontal = 1.0).toCommand(StickMode.MODE_2, limits))
    }

    @Test
    fun `mode 1 swaps forward and climb`() {
        assertEquals(MoveCommand(forwardMps = 10.0), Sticks(leftVertical = 1.0).toCommand(StickMode.MODE_1, limits))
        assertEquals(MoveCommand(upMps = 4.0), Sticks(rightVertical = 1.0).toCommand(StickMode.MODE_1, limits))
    }

    @Test
    fun `mode 3 moves with the left stick`() {
        assertEquals(MoveCommand(rightMps = 10.0), Sticks(leftHorizontal = 1.0).toCommand(StickMode.MODE_3, limits))
        assertEquals(MoveCommand(yawRateDegPerSec = 60.0), Sticks(rightHorizontal = 1.0).toCommand(StickMode.MODE_3, limits))
    }
}
