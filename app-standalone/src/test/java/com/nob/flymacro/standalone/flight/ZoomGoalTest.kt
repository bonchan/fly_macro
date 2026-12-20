package com.nob.flymacro.standalone.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomGoalTest {
    private val gears = listOf(2.0, 5.0, 10.0, 20.0, 40.0, 80.0, 160.0, 200.0)
    private val zoom = ZoomGoal()

    @Test
    fun `does nothing until the camera tells its zoom`() {
        assertNull(zoom.step(zoomIn = true, gears, 0))
        assertNull(zoom.ratio)
        assertFalse(zoom.isMoving)
    }

    @Test
    fun `shows what was asked, and moves until the camera gets there`() {
        zoom.onZoom(5.0, 0)
        assertFalse(zoom.isMoving)

        assertEquals(10.0, zoom.step(zoomIn = true, gears, 100)!!, 1e-9)
        zoom.onZoom(7.3, 200)
        assertEquals(10.0, zoom.ratio!!, 1e-9)
        assertTrue(zoom.isMoving)

        zoom.onZoom(10.0, 300)
        assertEquals(10.0, zoom.ratio!!, 1e-9)
        assertFalse(zoom.isMoving)
    }

    @Test
    fun `pressing again goes on from what was asked`() {
        zoom.onZoom(5.0, 0)
        assertEquals(listOf(10.0, 20.0, 40.0), List(3) { zoom.step(zoomIn = true, gears, 0) })
        assertEquals(listOf(20.0, 10.0), List(2) { zoom.step(zoomIn = false, gears, 0) })
    }

    @Test
    fun `stops at the ends`() {
        zoom.onZoom(200.0, 0)
        assertNull(zoom.step(zoomIn = true, gears, 0))
        zoom.onZoom(2.0, 0)
        assertNull(zoom.step(zoomIn = false, gears, 0))
    }

    @Test
    fun `goes to the closest jump from a zoom in between`() {
        zoom.onZoom(7.3, 0)
        assertEquals(10.0, zoom.step(zoomIn = true, gears, 0)!!, 0.0)
        zoom.onZoom(10.0, 0)
        zoom.onZoom(7.3, 0)
        assertEquals(5.0, zoom.step(zoomIn = false, gears, 0)!!, 0.0)
    }

    @Test
    fun `follows the zoom when something else changes it`() {
        zoom.onZoom(5.0, 0)
        zoom.onZoom(8.0, 100)
        assertEquals(8.0, zoom.ratio!!, 0.0)
        assertFalse(zoom.isMoving)
    }

    @Test
    fun `shows the real zoom when the camera stops somewhere else`() {
        zoom.onZoom(5.0, 0)
        zoom.step(zoomIn = true, gears, 0)
        zoom.onZoom(5.2, 2000)
        zoom.settle(4000)
        assertTrue(zoom.isMoving)
        zoom.settle(5500)
        assertFalse(zoom.isMoving)
        assertEquals(5.2, zoom.ratio!!, 0.0)
    }
}
