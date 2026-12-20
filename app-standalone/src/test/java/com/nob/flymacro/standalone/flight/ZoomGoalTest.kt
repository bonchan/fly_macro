package com.nob.flymacro.standalone.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomGoalTest {
    private val range = 2.0..200.0
    private val zoom = ZoomGoal()

    @Test
    fun `does nothing until the camera tells its zoom`() {
        assertNull(zoom.step(zoomIn = true, range, 0))
        assertNull(zoom.ratio)
        assertFalse(zoom.isMoving)
    }

    @Test
    fun `shows what was asked, and moves until the camera gets there`() {
        zoom.onZoom(5.0, 0)
        assertFalse(zoom.isMoving)

        assertEquals(5.4, zoom.step(zoomIn = true, range, 100)!!, 1e-9)
        zoom.onZoom(5.2, 200)
        assertEquals(5.4, zoom.ratio!!, 1e-9)
        assertTrue(zoom.isMoving)

        zoom.onZoom(5.4, 300)
        assertEquals(5.4, zoom.ratio!!, 1e-9)
        assertFalse(zoom.isMoving)
    }

    @Test
    fun `holding the button goes on from what was asked`() {
        zoom.onZoom(10.0, 0)
        repeat(10) { zoom.step(zoomIn = true, range, it * 100L) }
        assertTrue("${zoom.ratio}", zoom.ratio!! in 20.0..23.0)
    }

    @Test
    fun `stays within what the lens can do`() {
        zoom.onZoom(190.0, 0)
        assertEquals(200.0, zoom.step(zoomIn = true, range, 0)!!, 0.0)
        assertNull(zoom.step(zoomIn = true, range, 0))

        zoom.onZoom(200.0, 0)
        repeat(100) { zoom.step(zoomIn = false, range, 0) }
        assertEquals(2.0, zoom.ratio!!, 0.0)
    }

    @Test
    fun `always moves, even with little zoom`() {
        zoom.onZoom(1.0, 0)
        assertEquals(1.1, zoom.step(zoomIn = true, 1.0..10.0, 0)!!, 1e-9)
        assertEquals(1.0, zoom.step(zoomIn = false, 1.0..10.0, 0)!!, 1e-9)
        assertFalse(zoom.isMoving)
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
        zoom.step(zoomIn = true, range, 0)
        zoom.onZoom(5.2, 2000)
        zoom.settle(4000)
        assertTrue(zoom.isMoving)
        zoom.settle(5500)
        assertFalse(zoom.isMoving)
        assertEquals(5.2, zoom.ratio!!, 0.0)
    }
}
