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
}
