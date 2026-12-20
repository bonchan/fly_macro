package com.nob.flymacro.core.drone

import org.junit.Assert.assertEquals
import org.junit.Test

class CompassTest {
    @Test
    fun `names the closest direction`() {
        assertEquals("north", compassName(350.0))
        assertEquals("north-east", compassName(45.0))
        assertEquals("west", compassName(-90.0))
        assertEquals("south", compassName(540.0))
    }

    @Test
    fun `measures the angle across the north`() {
        assertEquals(20.0, degreesApart(350.0, 10.0), 1e-9)
        assertEquals(20.0, degreesApart(10.0, 350.0), 1e-9)
        assertEquals(180.0, degreesApart(0.0, 180.0), 1e-9)
    }
}
