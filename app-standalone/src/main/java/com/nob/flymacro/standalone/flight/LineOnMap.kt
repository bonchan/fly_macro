package com.nob.flymacro.standalone.flight

import android.graphics.Color
import com.nob.flymacro.core.drone.GeoPoint
import dji.v5.ux.map.MapWidget
import dji.v5.ux.mapkit.core.models.DJILatLng
import dji.v5.ux.mapkit.core.models.annotations.DJIPolyline
import dji.v5.ux.mapkit.core.models.annotations.DJIPolylineOptions

/** Draws the marked line on the map. Use it from the main thread. */
class LineOnMap(private val map: MapWidget) {
    private var points = emptyList<GeoPoint>()
    private var drawn: DJIPolyline? = null
    private var mapIsReady = false

    /** DJI's map crashes if something is drawn before this. */
    fun onMapReady() {
        mapIsReady = true
        draw()
    }

    fun show(points: List<GeoPoint>) {
        if (points == this.points) return
        this.points = points
        draw()
    }

    private fun draw() {
        if (!mapIsReady) return
        drawn?.remove()
        drawn = null
        if (points.size < 2) return
        val options = DJIPolylineOptions()
            .addAll(points.map { DJILatLng(it.latitude, it.longitude) })
            .color(LINE_COLOUR)
            .width(LINE_WIDTH)
        drawn = map.map?.addPolyline(options)
    }

    private companion object {
        /** The same red as the laser's target. */
        val LINE_COLOUR = Color.rgb(255, 64, 64)
        const val LINE_WIDTH = 20f
    }
}
