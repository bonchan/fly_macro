package com.nob.flymacro.standalone.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerspectiveTest {
    private val eye = Point(0.0, 0.0, 10.0)
    private val up = Point(0.0, 0.0, 1.0)

    /** Looks north and 45 degrees down, with a picture of 200 by 100 that covers 90 degrees to the sides. */
    private val picture = Perspective(eye, headingDeg = 0.0, pitchDeg = -45.0, focal = 100.0, width = 200.0, height = 100.0)

    private fun ground(fromNorthM: Double, toNorthM: Double, sideM: Double) = Face(
        listOf(Point(fromNorthM, -sideM, 0.0), Point(fromNorthM, sideM, 0.0), Point(toNorthM, sideM, 0.0), Point(toNorthM, -sideM, 0.0)),
        up, 0,
    )

    @Test
    fun `what it points at is in the centre`() {
        val (a, b) = picture.line(Point(10.0, 0.0, 0.0), Point(10.0, 1.0, 0.0))!!
        assertEquals(100f, a.x, 0.01f)
        assertEquals(50f, a.y, 0.01f)
        assertEquals("east is to the right", 107.07f, b.x, 0.01f)
        assertNull("behind", picture.line(Point(-20.0, 0.0, 10.0), Point(-30.0, 0.0, 10.0)))
    }

    @Test
    fun `cuts what does not fit in the picture`() {
        val whole = picture.outline(ground(9.0, 11.0, 1.0))
        assertEquals(4, whole.size)
        // It goes under the drone, behind it, and far to both sides.
        val cut = picture.outline(ground(-500.0, 500.0, 500.0))
        assertTrue(cut.size >= 4)
        assertTrue(cut.all { it.x in -0.01f..200.01f && it.y in -0.01f..100.01f })
        assertEquals(setOf(0, 200), cut.map { Math.round(it.x) }.toSet())
        assertEquals("fills the picture", setOf(0, 100), cut.map { Math.round(it.y) }.toSet())
    }

    @Test
    fun `does not draw what is outside or looks away`() {
        assertEquals(0, picture.outline(ground(-30.0, -20.0, 5.0)).size)
        assertEquals(0, picture.outline(ground(9.0, 11.0, 1.0).copy(outwards = Point(0.0, 0.0, -1.0))).size)
    }

    @Test
    fun `draws the ground first, as it comes, and then from far to near`() {
        fun wall(northM: Double) = Face(
            listOf(Point(northM, 0.0, 0.0), Point(northM, 1.0, 0.0), Point(northM, 1.0, 1.0)), Point(-1.0, 0.0, 0.0), 0,
        )
        val road = ground(0.0, 20.0, 5.0)
        val paint = ground(18.0, 19.0, 0.1)
        assertEquals(
            listOf(road, paint, wall(30.0), wall(20.0), wall(5.0)),
            listOf(wall(20.0), road, wall(5.0), paint, wall(30.0)).farthestFirst(eye),
        )
    }
}
