package com.nob.flymacro.standalone.demo

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DemoLandscapeTest {
    /** South of the line and halfway between two towers, where the wires hang at 24 m. */
    private val eye = Point(northM = 25.0, eastM = 60.0, upM = 40.0)

    private fun pitchTo(northM: Double, upM: Double) = -Math.toDegrees(atan2(eye.upM - upM, northM - eye.northM))

    @Test
    fun `measures the wire it points at`() {
        for (northM in listOf(56.0, 60.0, 64.0)) {
            val expected = hypot(northM - 25.0, 40.0 - 24.0)
            val measured = DemoLandscape.laserDistance(eye, 0.0, pitchTo(northM, 24.0))!!
            assertEquals("wire at $northM", expected, measured, 0.4)
        }
    }

    @Test
    fun `measures the ground when it misses the wires`() {
        assertEquals(80.0, DemoLandscape.laserDistance(eye, 180.0, -30.0)!!, 0.01)
        val underTheWires = pitchTo(56.0, 18.0)
        val ground = 40.0 / -sin(Math.toRadians(underTheWires))
        assertEquals(ground, DemoLandscape.laserDistance(eye, 0.0, underTheWires)!!, 0.01)
    }

    @Test
    fun `measures a tower`() {
        val inFront = Point(northM = 30.0, eastM = 0.0, upM = 32.0)
        assertEquals(30.0, DemoLandscape.laserDistance(inFront, 0.0, 0.0)!!, 0.1)
    }

    @Test
    fun `measures nothing in the sky or too close`() {
        assertNull(DemoLandscape.laserDistance(eye, 0.0, 10.0))
        assertNull(DemoLandscape.laserDistance(eye, 180.0, 0.0))
        assertNull(DemoLandscape.laserDistance(eye.copy(upM = 1.5), 180.0, -90.0))
    }
}
