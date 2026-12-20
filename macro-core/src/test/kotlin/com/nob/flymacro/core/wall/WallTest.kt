package com.nob.flymacro.core.wall

import com.nob.flymacro.core.drone.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WallTest {
    private val place = GeoPoint(-38.95, -68.06, 15.0)
    private val wall = Wall().add(place).add(place.copy(longitude = -68.059)).add(place.copy(longitude = -68.058))
    private fun Wall.names() = points.joinToString("") { it.name }

    @Test
    fun `letters stay with their points`() {
        assertEquals("ABC", wall.names())
        assertEquals("the new one is selected", "C", wall.selected?.name)
        val without = wall.remove("B")
        assertEquals("AC", without.names())
        assertEquals("ACD", without.add(place).names())
        assertEquals("the last letter is free again", "ABC", wall.remove("C").add(place).names())

        var full = Wall()
        repeat(30) { full = full.add(place) }
        assertEquals(26, full.points.size)
        assertNull(full.nextName)
    }

    @Test
    fun `changes one point and leaves the others`() {
        val changed = wall.change("B") { it.copy(isOn = false, heightM = 20.0) }
        assertEquals(listOf(15.0, 20.0, 15.0), changed.points.map { it.heightM })
        assertEquals("AC", changed.pointsOn.joinToString("") { it.name })
    }

    @Test
    fun `forgets what belongs to a removed point`() {
        val stopped = wall.copy(place = WallPlace(3, 10.0, true, "B"))
        assertNull(stopped.remove("C").selected)
        assertEquals(stopped.place, stopped.remove("C").place)
        assertNull(stopped.remove("A").remove("B").remove("C").place)
        assertEquals(Wall(windFromDeg = 90.0), stopped.withWindFrom(90.0).removeAll())
    }

    @Test
    fun `raises to whole metres, and not into the ground`() {
        val point = wall.points.first().copy(heightM = 14.3)
        assertEquals(15.0, point.raised(up = true).heightM, 0.0)
        assertEquals(14.0, point.raised(up = false).heightM, 0.0)
        assertEquals(1.0, point.copy(heightM = 1.0).raised(up = false).heightM, 0.0)
        assertEquals("set by a drone below where it took off", -5.0, point.copy(heightM = -5.0).raised(up = false).heightM, 0.0)
        assertEquals(-4.0, point.copy(heightM = -5.0).raised(up = true).heightM, 0.0)
    }

    @Test
    fun `turns the wind in steps`() {
        assertEquals(315.0, wall.withWindFrom(313.0).withWindTurned(5.0, null).windFromDeg!!, 1e-9)
        assertEquals(310.0, wall.withWindFrom(313.0).withWindTurned(-5.0, null).windFromDeg!!, 1e-9)
        assertEquals(0.0, wall.withWindFrom(355.0).withWindTurned(5.0, null).windFromDeg!!, 1e-9)
        assertEquals(355.0, wall.withWindFrom(0.0).withWindTurned(-5.0, null).windFromDeg!!, 1e-9)
        assertEquals("starts at the nose", 95.0, wall.withWindTurned(5.0, 92.0).windFromDeg!!, 1e-9)
    }

    @Test
    fun `finds the point that was tapped`() {
        assertEquals("B", wall.nearest(-38.95, -68.05903, withinM = 10.0)?.name)
        assertNull(wall.nearest(-38.95, -68.0595, withinM = 10.0))
    }

    @Test
    fun `is the same after the app closes`() {
        val full = wall.change("B") { it.copy(isOn = false, heightM = -2.25) }.withWindFrom(-45.0)
            .copy(selectedName = "B", place = WallPlace(4, 17.5, isForth = false, next = "A"))
        assertEquals(315.0, full.windFromDeg!!, 0.0)
        assertEquals(full, Wall.of(full.toText()))
        assertEquals(Wall(), Wall.of(Wall().toText()))
    }

    @Test
    fun `reads what it can of a damaged text`() {
        val text = wall.toText().replace("point B", "point ?") + "\nwind NaN\nplace 3 x true B\nsomething new"
        assertEquals("AC", Wall.of(text).names())
        assertNull(Wall.of(text).windFromDeg)
        assertNull(Wall.of(text).place)
    }
}
