package com.nob.flymacro.core.wall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WallPassesTest {
    private fun point(name: String, heightM: Double = 10.0) = WallPoint(name, 0.0, 0.0, heightM)
    private val points = listOf(point("A"), point("B", 14.0), point("C"))
    private val noLimit = Double.POSITIVE_INFINITY

    private fun WallPasses.all(first: WallStop) =
        generateSequence(first, ::after).take(20).joinToString(" ") { "${it.pass}${it.point.name}${it.heightM.toInt()}" }

    @Test
    fun `goes forth and back, higher each time`() {
        val passes = WallPasses(points, riseM = 5.0, highestM = 26.0)
        assertEquals("1A10 1B14 1C10 2C15 2B19 2A15 3A20 3B24 3C20", passes.all(passes.first(0.0, isForth = true)))
        assertEquals(listOf(0.0, 5.0, 10.0), passes.raises(0.0).toList())
    }

    @Test
    fun `the highest point may just touch the limit`() {
        assertEquals(3, WallPasses(points, 0.1, highestM = 14.2).raises(0.0).count())
    }

    @Test
    fun `goes down to the points and no lower`() {
        val passes = WallPasses(points, riseM = -5.0, noLimit)
        assertEquals("1C22 1B26 1A22 2A17 2B21 2C17 3C12 3B16 3A12 4A10 4B14 4C10", passes.all(passes.first(12.0, isForth = false)))
        assertEquals(listOf(10.0, 5.0, 0.0), passes.raises(10.0).toList())
    }

    @Test
    fun `without a rise there is one pass`() {
        val passes = WallPasses(points, riseM = 0.0, noLimit)
        assertEquals("1A10 1B14 1C10", passes.all(passes.first(0.0, isForth = true)))
    }

    @Test
    fun `finds its place again, also if the points changed`() {
        val passes = WallPasses(points, riseM = 5.0, noLimit)
        fun WallPasses.nameAt(isForth: Boolean, next: String) = find(WallPlace(3, 10.0, isForth, next))?.run { "$pass${point.name}" }
        assertEquals("3B", passes.nameAt(true, "B"))
        val withoutB = WallPasses(points - points[1], riseM = 5.0, noLimit)
        assertEquals("3C", withoutB.nameAt(true, "B"))
        assertEquals("3A", withoutB.nameAt(false, "B"))
        val withoutC = WallPasses(points.take(2), riseM = 5.0, noLimit)
        assertEquals("the rest of that pass is off", "4B", withoutC.nameAt(true, "C"))
        assertNull(WallPasses(points.take(2), riseM = 5.0, highestM = 25.0).nameAt(true, "C"))
    }

    @Test
    fun `knows where the drone comes from`() {
        val passes = WallPasses(points, riseM = 5.0, noLimit)
        assertEquals("B", passes.before(WallStop(1, 0.0, isForth = true, points[2]))?.point?.name)
        assertEquals("B", passes.before(WallStop(2, 5.0, isForth = false, points[0]))?.point?.name)
        assertNull(passes.before(WallStop(2, 5.0, isForth = false, points[2])))
    }
}
