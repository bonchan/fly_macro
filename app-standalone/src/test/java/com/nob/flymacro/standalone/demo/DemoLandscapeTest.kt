package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.lines.PowerLine
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DemoLandscapeTest {
    private val landscape = DemoLandscape.madeUp(-38.95, -68.06)

    /** South of the line and halfway between two towers, where the wires hang at 24 m. */
    private val eye = Point(northM = 25.0, eastM = 60.0, upM = 40.0)

    private fun pitchTo(northM: Double, upM: Double) = -Math.toDegrees(atan2(eye.upM - upM, northM - eye.northM))

    @Test
    fun `measures the wire it points at`() {
        for (northM in listOf(56.0, 60.0, 64.0)) {
            val expected = hypot(northM - 25.0, 40.0 - 24.0)
            val measured = landscape.laserDistance(eye, 0.0, pitchTo(northM, 24.0))!!
            assertEquals("wire at $northM", expected, measured, 0.4)
        }
    }

    @Test
    fun `measures the ground when it misses the wires`() {
        assertEquals(80.0, landscape.laserDistance(eye, 180.0, -30.0)!!, 0.01)
        val underTheWires = pitchTo(56.0, 18.0)
        val ground = 40.0 / -sin(Math.toRadians(underTheWires))
        assertEquals(ground, landscape.laserDistance(eye, 0.0, underTheWires)!!, 0.01)
    }

    @Test
    fun `measures a tower`() {
        val inFront = Point(northM = 30.0, eastM = 0.0, upM = 32.0)
        assertEquals(30.0, landscape.laserDistance(inFront, 0.0, 0.0)!!, 0.1)
    }

    @Test
    fun `measures nothing in the sky or too close`() {
        assertNull(landscape.laserDistance(eye, 0.0, 10.0))
        assertNull(landscape.laserDistance(eye, 180.0, 0.0))
        assertNull(landscape.laserDistance(eye.copy(upM = 1.5), 180.0, -90.0))
    }

    @Test
    fun `puts home next to the pilot's own line`() {
        // Runs north for 1000 m and climbs 20 m, so home is to the east of it.
        val points = listOf(GeoPoint(-38.0, -68.0, 400.0), GeoPoint(-38.0, -68.0, 400.0), GeoPoint(-37.991017, -68.0, 420.0))
        val own = DemoLandscape.nextTo(PowerLine("id", "name", null, points, hasHeights = true))
        val start = LocalFrame(own.home.latitude, own.home.longitude).toLocal(points.first())
        assertEquals(0.0, start.northM, 0.1)
        assertEquals(-60.0, start.eastM, 0.1)

        // The long span got towers in between.
        val tops = own.beams.filter { !it.isWire && it.from.upM == 0.0 }.map { it.to }.distinct()
        assertEquals(listOf(0.0, 333.3, 666.7, 1000.0), tops.map { (it.northM * 10).roundToInt() / 10.0 })
        assertEquals(listOf(32.0, 38.7, 45.3, 52.0), tops.map { (it.upM * 10).roundToInt() / 10.0 })
        assertEquals("sees the tower", 60.0, own.laserDistance(Point(0.0, 0.0, 32.0), 270.0, 0.0)!!, 0.1)
        assertNull(own.madeUpFile)
        assertEquals(9, landscape.madeUpFile!!.towers.size)
    }
}
