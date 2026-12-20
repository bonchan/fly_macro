package com.nob.flymacro.core.lines

import com.nob.flymacro.core.drone.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LineMapTest {
    /** Runs east for about 870 m. */
    private fun line(id: String, latitude: Double) =
        PowerLine(id, id, null, listOf(GeoPoint(latitude, -68.06, 0.0), GeoPoint(latitude, -68.05, 0.0)), false)

    private val north = line("north", -38.949)
    private val south = line("south", -38.950)
    private val other = line("other", -38.960)
    private val first = LineFile("first.kml", listOf(north, south), listOf(Tower("T", -38.949, -68.06)))
    private val second = LineFile("second.kml", listOf(other), listOf(Tower("U", -38.96, -68.06)))
    private val map = LineMap(listOf(first, second))

    @Test
    fun `hides by type, by file and one by one`() {
        assertEquals(listOf(north, south, other), map.lines)
        assertEquals(2, map.towers.size)

        assertEquals(listOf(south, other), map.show("north", false).lines)
        assertEquals(listOf("U"), map.show(first.towersId, false).towers.map { it.name })
        assertTrue(map.copy(showLines = false).run { lines.isEmpty() && towers.size == 2 })
        assertTrue(map.copy(showTowers = false).run { towers.isEmpty() && lines.size == 3 })

        val hidden = map.showFile("first.kml", false)
        assertEquals(listOf(other), hidden.lines)
        assertEquals(listOf("U"), hidden.towers.map { it.name })
        assertFalse(hidden.isAllShown(first))
        assertTrue(hidden.isAllShown(second))
        assertFalse(hidden.show("north", true).isAllShown(first))
        assertEquals(map, hidden.showFile("first.kml", true))
    }

    @Test
    fun `selects one line, and none while it is hidden`() {
        assertNull(map.selected)
        val chosen = map.toggle(north)
        assertEquals(north, chosen.selected)
        assertEquals(south, chosen.toggle(south).selected)
        assertNull("again", chosen.toggle(north).selected)

        assertNull(chosen.show("north", false).selected)
        assertEquals(north, chosen.show("north", false).show("north", true).selected)
        assertNull(chosen.copy(showLines = false).selected)
        assertNull("deleted", chosen.copy(files = listOf(second)).selected)
    }

    @Test
    fun `finds the line under a tap`() {
        // 30 m south of one and 81 m north of the other.
        assertEquals(north, map.nearest(-38.94927, -68.055, withinM = 50.0))
        assertNull(map.nearest(-38.94927, -68.055, withinM = 20.0))
        assertEquals("hidden ones do not count", south, map.show("north", false).nearest(-38.94927, -68.055, withinM = 100.0))
        assertNull("past the end", map.nearest(-38.949, -68.048, withinM = 100.0))
    }

    @Test
    fun `shows only the lines of an inspection`() {
        val only = map.show(first.towersId, false).show("south", false).copy(showLines = false).showOnly(setOf("south", "gone"))
        assertEquals(listOf(south), only.lines)
        assertEquals("towers stay as they were", listOf("U"), only.towers.map { it.name })
    }

    /** Takes photos 30 m to the south of the line, at these distances from its start. */
    private fun LineMap.withPhotos(vararg eastM: Int) = eastM.fold(this) { map, m ->
        map.withPhotoAt(-38.94927, -68.06 + m / 86_580.0)
    }

    @Test
    fun `learns from the photos which way the pilot goes`() {
        val chosen = map.toggle(north)
        fun directionAfter(vararg eastM: Int) = chosen.withPhotos(*eastM).travel.direction
        assertNull(directionAfter())
        assertNull("one photo tells nothing", directionAfter(100))
        assertNull("several of the same tower neither", directionAfter(100, 103, 98))
        assertEquals(Direction.FORTH, directionAfter(100, 103, 106))
        assertEquals(Direction.BACK, directionAfter(100, 90))
        assertEquals("a step back to repeat one", Direction.FORTH, directionAfter(100, 200, 185, 190))
        assertEquals("really going back", Direction.BACK, directionAfter(100, 200, 185, 175))
        assertEquals("and forth again", Direction.FORTH, directionAfter(200, 100, 50, 60, 71))
    }

    @Test
    fun `selecting a line forgets the direction`() {
        val chosenAgain = map.toggle(north)
        val going = chosenAgain.withPhotos(100, 200)
        assertEquals(Direction.FORTH, going.travel.direction)
        assertEquals("hiding another line does not", Direction.FORTH, going.show("other", false).travel.direction)
        assertNull(going.toggle(south).travel.direction)
        assertNull("the same one again", going.toggle(north).toggle(north).travel.direction)

        assertNull("no line selected", map.withPhotos(100, 200).travel.direction)

        val start = chosenAgain.withMacroFrom(-38.94927, -68.06, headingDeg = 45.0)
        assertEquals("the nose leans east", Direction.FORTH, start.travel.direction)
        assertEquals("crossed", Direction.FORTH, start.withMacroFrom(-38.94927, -68.06, headingDeg = 225.0).travel.direction)
        assertEquals("a photo alone", Direction.FORTH, start.withPhotos(100).travel.direction)
        assertEquals("photos the other way", Direction.BACK, start.withPhotos(100, 60).travel.direction)
        assertNull("straight at it", chosenAgain.withMacroFrom(-38.94927, -68.06, headingDeg = 1.0).travel.direction)
        val far = map.toggle(other).withPhotos(100, 200)
        assertNull("photos of another line", far.travel.direction)
    }
}
