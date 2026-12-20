package com.nob.flymacro.standalone.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaserKeeperTest {
    private val keeper = LaserKeeper()

    @Test
    fun `never asks a camera without a laser`() {
        assertEquals(0, asksBetween(0, 60_000))
    }

    @Test
    fun `asks as soon as the camera is there, and not again once the laser is on`() {
        keeper.isPresent = true
        assertTrue(keeper.shouldAsk(1000))
        keeper.isOn = true
        assertEquals(0, asksBetween(1200, 60_000))
    }

    @Test
    fun `keeps asking at a calm pace while the laser stays off`() {
        keeper.isPresent = true
        assertEquals(12, asksBetween(0, 59_800))
    }

    @Test
    fun `asks at once when the camera turns the laser off`() {
        turnOn()
        keeper.isOn = false
        assertTrue(keeper.shouldAsk(20_000))
    }

    @Test
    fun `stays calm with a camera that turns the laser off every time`() {
        keeper.isPresent = true
        var asks = 0
        for (timeMs in 0L..59_800L step 200) {
            keeper.isOn = keeper.shouldAsk(timeMs)
            if (keeper.isOn) asks++
        }
        assertEquals(12, asks)
    }

    @Test
    fun `asks when the camera comes back, even if it still says the laser is on`() {
        turnOn()
        keeper.isPresent = false
        assertFalse(keeper.shouldAsk(20_000))
        keeper.isPresent = true
        assertTrue(keeper.shouldAsk(30_000))
        assertEquals(0, asksBetween(30_200, 60_000))
    }

    private fun turnOn() {
        keeper.isPresent = true
        assertTrue(keeper.shouldAsk(0))
        keeper.isOn = true
    }

    /** At the rate of the flight screen. */
    private fun asksBetween(fromMs: Long, toMs: Long): Int = (fromMs..toMs step 200).count { keeper.shouldAsk(it) }
}
