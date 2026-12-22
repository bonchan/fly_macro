package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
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

    /** South of the line and halfway between two towers, where the wires hang at 11 m. */
    private val eye = Point(northM = 25.0, eastM = 60.0, upM = 40.0)

    private fun pitchTo(northM: Double, upM: Double) = -Math.toDegrees(atan2(eye.upM - upM, northM - eye.northM))

    @Test
    fun `measures the wire it points at`() {
        for (northM in listOf(56.0, 60.0, 64.0)) {
            val expected = hypot(northM - 25.0, 40.0 - 11.0)
            val measured = landscape.laserDistance(eye, 0.0, pitchTo(northM, 11.0))!!
            assertEquals("wire at $northM", expected, measured, 0.4)
        }
    }

    @Test
    fun `measures the ground when it misses the wires`() {
        assertEquals(80.0, landscape.laserDistance(eye, 180.0, -30.0)!!, 0.01)
        val underTheWires = pitchTo(56.0, 5.0)
        val ground = 40.0 / -sin(Math.toRadians(underTheWires))
        assertEquals(ground, landscape.laserDistance(eye, 0.0, underTheWires)!!, 0.01)
    }

    @Test
    fun `measures a tower`() {
        val inFront = Point(northM = 30.0, eastM = 0.0, upM = 19.0)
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
        val own = DemoLandscape.nextTo(PowerLine("id", "name", null, points, hasHeights = true), emptyList())
        val start = LocalFrame(own.home.latitude, own.home.longitude).toLocal(points.first())
        assertEquals(0.0, start.northM, 0.1)
        assertEquals(-60.0, start.eastM, 0.1)

        // The long span got towers in between. From halfway, they are all within 1 km.
        own.droneAt(Point(500.0, 0.0, 0.0))
        val tops = own.beams.filter { !it.isWire && it.from.upM == 0.0 }.map { it.to }.distinct()
        assertEquals(listOf(0.0, 250.0, 500.0, 750.0, 1000.0), tops.map { (it.northM * 10).roundToInt() / 10.0 })
        assertEquals(listOf(19.0, 24.0, 29.0, 34.0, 39.0), tops.map { (it.upM * 10).roundToInt() / 10.0 })
        assertEquals("sees the tower", 60.0, own.laserDistance(Point(0.0, 0.0, 19.0), 270.0, 0.0)!!, 0.1)
        assertNull(own.madeUpFile)
        assertEquals(9, landscape.madeUpFile!!.towers.size)
    }

    private val home = GeoPoint(-38.0, -68.0, 0.0)
    private val frame = LocalFrame(home.latitude, home.longitude)
    private fun line(id: String, vararg places: Pair<Double, Double>, heights: List<Double>? = null) = PowerLine(
        id, id, null,
        places.mapIndexed { i, (northM, eastM) -> frame.toGeo(LocalPoint(northM, eastM, heights?.get(i) ?: 0.0)) },
        hasHeights = heights != null,
    )
    private fun DemoScene.from(northM: Double, eastM: Double) = apply { droneAt(Point(northM, eastM, 0.0)) }
    private fun DemoScene.tops() = beams.filter { !it.isWire && it.from.upM == 0.0 }.map { it.to }.distinct()
    private fun Double.tenths() = (this * 10).roundToInt() / 10.0

    @Test
    fun `in demo mode the other lines are where they really are`() {
        val scene = DemoLandscape.nextTo(
            line("own", 0.0 to 0.0, 0.0 to 500.0),
            listOf(line("own", 0.0 to 0.0, 0.0 to 500.0), line("near", 200.0 to -300.0, 200.0 to 300.0), line("far", 3000.0 to 0.0, 3000.0 to 200.0)),
        ).from(0.0, 0.0)
        // Home is 60 m to the right of the start of its line, which goes east.
        assertEquals(-60.0, frame.toLocal(scene.home).northM, 0.1)
        val tops = scene.tops().map { it.northM.tenths() to it.eastM.tenths() }.toSet()
        assertEquals(setOf(60.0 to 0.0, 60.0 to 250.0, 60.0 to 500.0, 260.0 to -300.0, 260.0 to 0.0, 260.0 to 300.0), tops)
    }

    @Test
    fun `in the simulator the pilot's lines are where they really are`() {
        val scene = DemoLandscape.around(
            home,
            listOf(line("a", 100.0 to -140.0, 100.0 to 140.0), line("b", -300.0 to 50.0, -580.0 to 50.0)),
        ).from(0.0, 0.0)
        assertEquals(0.0, frame.toLocal(scene.home).run { hypot(northM, eastM) }, 0.01)
        val tops = scene.tops().map { it.northM.tenths() to it.eastM.tenths() }.toSet()
        assertEquals(setOf(100.0 to -140.0, 100.0 to 140.0, -300.0 to 50.0, -580.0 to 50.0), tops)
        assertEquals("without heights", setOf(19.0), scene.tops().map { it.upM.tenths() }.toSet())
        // Halfway between its towers, its wires hang at 11 m, the closest 4 m before the line.
        assertEquals("sees line a", 96.0, scene.laserDistance(Point(0.0, 0.0, 11.0), 0.0, 0.0)!!, 0.5)
    }

    @Test
    fun `in the simulator only the towers near the drone show, with more on the long spans`() {
        val scene = DemoLandscape.around(
            home,
            listOf(line("near", 0.0 to 500.0, 0.0 to 3350.0, 0.0 to 9000.0), line("far", 5000.0 to 0.0, 9000.0 to 0.0)),
        )
        assertEquals("nothing before it knows where the drone is", emptyList<Beam>(), scene.beams)
        assertEquals(listOf(500.0, 785.0), scene.from(0.0, 0.0).tops().map { it.eastM.tenths() })
        assertEquals(
            "the corner at 3350, then towers every 297.4 m",
            listOf(2210.0, 2495.0, 2780.0, 3065.0, 3350.0, 3647.4, 3944.7),
            scene.from(0.0, 3100.0).tops().map { it.eastM.tenths() },
        )
        // A tower alone, without the wires to the next, which is too far.
        assertEquals(listOf(500.0), scene.from(0.0, -300.0).tops().map { it.eastM.tenths() })
        assertEquals(emptyList<Beam>(), scene.beams.filter { it.isWire })
    }

    @Test
    fun `in the simulator the heights count from the corner closest to home`() {
        val scene = DemoLandscape.around(
            home,
            listOf(line("climbs", 0.0 to -100.0, 0.0 to 300.0, heights = listOf(400.0, 410.0))),
        ).from(0.0, 0.0)
        assertEquals(listOf(19.0, 24.0, 29.0), scene.tops().sortedBy { it.eastM }.map { it.upM.tenths() })
    }

    @Test
    fun `in the simulator without lines nearby there is only the ground`() {
        assertEquals(emptyList<Beam>(), DemoLandscape.around(home, emptyList()).from(0.0, 0.0).beams)
    }
}
