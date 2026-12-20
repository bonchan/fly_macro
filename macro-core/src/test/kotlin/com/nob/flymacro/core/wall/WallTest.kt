package com.nob.flymacro.core.wall

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallTest {
    private val place = GeoPoint(-38.95, -68.06, 15.0)
    private val wall = Wall().add(place).add(place.copy(longitude = -68.059)).add(place.copy(longitude = -68.058))
    private fun Wall.names() = points.joinToString("") { it.name }

    private val frame = LocalFrame(place.latitude, place.longitude)
    private fun at(northM: Int, eastM: Int = 0, heightM: Double = 15.0) =
        frame.toGeo(LocalPoint(northM.toDouble(), eastM.toDouble(), heightM))

    private fun wallThrough(vararg places: GeoPoint) = places.fold(Wall(), Wall::add)

    /** Where the points are, in order: metres to the north and to the east. */
    private fun Wall.path() = points.map { point ->
        frame.toLocal(point.position).let { it.northM.roundToInt() to it.eastM.roundToInt() }
    }

    private fun norths(vararg northM: Int) = northM.map { it to 0 }

    @Test
    fun `the letters have no gaps, also after removing a point`() {
        assertEquals("ABC", wall.names())
        assertEquals("the new one is selected", "C", wall.selected?.name)
        val line = wallThrough(at(0), at(100), at(200), at(300))
        val without = line.remove("B")
        assertEquals("ABC", without.names())
        assertEquals(norths(0, 200, 300), without.path())
        assertEquals("still the same point", "C", without.selected?.name)
        assertEquals(line.selected?.position, without.selected?.position)
        assertNull(line.remove("D").selected)
        assertEquals(line, line.remove("X"))

        var full = Wall()
        repeat(30) { full = full.add(place) }
        assertEquals("ABCDEFGHIJKLMNOPQRSTUVWXYZ", full.names())
        assertTrue(full.isFull)
    }

    @Test
    fun `a new point joins the path where it is`() {
        val line = wallThrough(at(0), at(100), at(200))
        fun check(new: GeoPoint, name: String, vararg northM: Int) {
            val added = line.add(new)
            assertEquals(name, added.selected?.name)
            assertEquals("ABCD", added.names())
            assertEquals(northM.toList(), added.path().map { it.first })
        }
        check(at(-30), "A", -30, 0, 100, 200)
        check(at(30), "B", 0, 30, 100, 200)
        check(at(10, 5), "B", 0, 10, 100, 200)
        check(at(-10, 8), "A", -10, 0, 100, 200)
        check(at(130), "C", 0, 100, 130, 200)
        check(at(195, -3), "C", 0, 100, 195, 200)
        check(at(230), "D", 0, 100, 200, 230)
        assertEquals("only one point: there is no path yet", norths(0, -30), wallThrough(at(0), at(-30)).path())
    }

    @Test
    fun `points set in order can still make corners`() {
        for (places in listOf(
            listOf(at(0), at(50, 100), at(100)),
            listOf(at(0), at(0, 100), at(100, 100), at(90)),
            listOf(at(0), at(100), at(100, 100), at(200, 100)),
        )) {
            assertEquals(places, wallThrough(*places.toTypedArray()).points.map { it.position })
        }
    }

    @Test
    fun `points that are off do not make the path`() {
        val line = wallThrough(at(0), at(50, 60), at(100)).change("B") { it.copy(isOn = false) }
        val added = line.add(at(20))
        assertEquals(listOf(0 to 0, 20 to 0, 50 to 60, 100 to 0), added.path())
        assertEquals("B", added.selectedName)
        assertEquals("ABD", added.pointsOn.joinToString("") { it.name })
    }

    @Test
    fun `a moved point keeps its letter until it passes another`() {
        val line = wallThrough(at(0), at(100), at(200)).copy(selectedName = "B")
        val near = line.move("B", at(120, 30, heightM = 20.0))
        assertEquals(listOf(0 to 0, 120 to 30, 200 to 0), near.path())
        assertEquals(20.0, near.points[1].heightM, 1e-9)
        assertEquals("B", near.selectedName)

        val beyond = line.change("B") { it.copy(isOn = false) }.move("B", at(250))
        assertEquals(norths(0, 200, 250), beyond.path())
        assertEquals("ABC", beyond.names())
        assertEquals("C", beyond.selectedName)
        assertEquals(listOf(true, true, false), beyond.points.map { it.isOn })
        val passed = line.move("A", at(250))
        assertEquals(norths(100, 200, 250), passed.path())
        assertEquals("still the same point", line.selected?.position, passed.selected?.position)
    }

    @Test
    fun `the flight to continue follows the letters`() {
        val line = wallThrough(at(0), at(100), at(200))
        fun next(isForth: Boolean, next: String, change: (Wall) -> Wall) =
            change(line.copy(place = WallPlace(2, 5.0, isForth, next))).place?.next

        assertEquals("the same point", "B", next(true, "C") { it.remove("A") })
        assertEquals("the same point", "A", next(false, "B") { it.remove("A") })
        assertEquals("what was C", "B", next(true, "B") { it.remove("B") })
        assertEquals("what was A", "A", next(false, "B") { it.remove("B") })
        assertEquals("the same point", "B", next(true, "B") { it.remove("C") })

        assertEquals("the same point", "C", next(true, "B") { it.add(at(-30)) })
        assertEquals("the new one is on the way", "B", next(true, "B") { it.add(at(50)) })
        assertEquals("the new one is on the way", "B", next(false, "A") { it.add(at(50)) })
        assertEquals("the same point", "A", next(false, "A") { it.add(at(150)) })
        assertEquals("moved, but still the same", "C", next(true, "C") { it.move("B", at(110)) })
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
        assertNull(stopped.remove("A").remove("A").remove("A").place)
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
        assertEquals("AB", Wall.of(text).names())
        assertNull(Wall.of(text).windFromDeg)
        assertNull(Wall.of(text).place)
    }

    @Test
    fun `closes the gaps that the first version left`() {
        val old = wall.toText().replace("point C", "point D").replace("selected C", "selected D")
        val read = Wall.of("$old\nplace 3 10.0 true D")
        assertEquals(wall.points, read.points)
        assertEquals("C", read.selectedName)
        assertEquals(WallPlace(3, 10.0, isForth = true, next = "C"), read.place)
        assertEquals("B", Wall.of("$old\nplace 3 10.0 false C").place?.next)
    }
}
