package com.nob.flymacro.standalone.flight

import com.nob.flymacro.standalone.flight.Camera.FPV
import com.nob.flymacro.standalone.flight.Camera.MAIN
import com.nob.flymacro.standalone.flight.Camera.RIGHT
import com.nob.flymacro.standalone.flight.Camera.VISION_ASSIST
import com.nob.flymacro.standalone.flight.Lens.THERMAL
import com.nob.flymacro.standalone.flight.Lens.WIDE
import com.nob.flymacro.standalone.flight.Lens.ZOOM
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraViewsTest {
    private val thermalCamera = listOf(WIDE, ZOOM, THERMAL)
    private val wide = CameraView(MAIN, WIDE)
    private val zoom = CameraView(MAIN, ZOOM)
    private val thermal = CameraView(MAIN, THERMAL)
    private val none = emptyList<CameraView>()

    @Test
    fun `a thermal camera offers the other two lenses`() {
        assertEquals(listOf(zoom, thermal), otherViews(wide, thermalCamera, listOf(MAIN, FPV)))
        assertEquals(listOf(wide, zoom), otherViews(thermal, thermalCamera, listOf(MAIN, FPV)))
    }

    @Test
    fun `side by side only shows the cameras that are there`() {
        val both = VideoSources(main = MAIN, small = RIGHT)
        assertEquals(both, both.among(listOf(MAIN, RIGHT, FPV)))
        assertEquals(VideoSources(main = null, small = RIGHT), both.among(listOf(RIGHT, FPV)))
        assertEquals(VideoSources(main = null, small = null), both.among(listOf(FPV)))
    }

    @Test
    fun `a camera with one lens offers nothing`() {
        assertEquals(none, otherViews(CameraView(MAIN), emptyList(), listOf(MAIN, FPV)))
        assertEquals(none, otherViews(wide, listOf(WIDE), listOf(MAIN, FPV)))
    }

    @Test
    fun `a second camera comes after the lenses`() {
        val offered = otherViews(wide, thermalCamera, listOf(MAIN, RIGHT, FPV))
        assertEquals(listOf(zoom, thermal, CameraView(RIGHT)), offered)
    }

    @Test
    fun `the FPV offers the way back`() {
        val offered = otherViews(CameraView(FPV), emptyList(), listOf(MAIN, FPV))
        assertEquals(listOf(CameraView(MAIN)), offered)
    }

    @Test
    fun `pressing the same button twice goes there and back`() {
        val atWide = otherViews(wide, thermalCamera, emptyList())
        val atThermal = otherViews(thermal, thermalCamera, emptyList()).keepPlaces(atWide)
        assertEquals(listOf(zoom, wide), atThermal)
        assertEquals(atWide, otherViews(wide, thermalCamera, emptyList()).keepPlaces(atThermal))
    }

    @Test
    fun `places follow when there are more or fewer buttons`() {
        assertEquals(listOf(zoom, thermal), listOf(zoom, thermal).keepPlaces(none))
        assertEquals(listOf(thermal), listOf(thermal).keepPlaces(listOf(zoom, thermal)))
        assertEquals(none, none.keepPlaces(listOf(zoom, thermal)))
    }

    private val nothing = VideoSources(null, null)

    @Test
    fun `starts with the camera in the main video and the FPV in the small one`() {
        assertEquals(VideoSources(MAIN, FPV), chooseSources(listOf(FPV, MAIN), nothing))
        val all = listOf(MAIN, RIGHT, VISION_ASSIST, FPV)
        assertEquals(VideoSources(MAIN, FPV), chooseSources(all, nothing))
    }

    @Test
    fun `works with one camera or none`() {
        assertEquals(VideoSources(FPV, null), chooseSources(listOf(FPV), nothing))
        assertEquals(VideoSources(FPV, null), chooseSources(listOf(FPV), VideoSources(MAIN, FPV)))
        assertEquals(nothing, chooseSources(emptyList(), VideoSources(MAIN, FPV)))
    }

    @Test
    fun `keeps what the pilot chose while it is there`() {
        val chosen = VideoSources(FPV, MAIN)
        assertEquals(chosen, chooseSources(listOf(MAIN, RIGHT, FPV), chosen))
    }

    @Test
    fun `the main camera takes the main video when it appears later`() {
        val onlyFpv = chooseSources(listOf(FPV), nothing)
        assertEquals(VideoSources(MAIN, FPV), chooseSources(listOf(MAIN, FPV), onlyFpv))
    }
}
