package com.nob.flymacro.standalone.flight

import android.graphics.Color
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.mapboxsdk.camera.CameraUpdateFactory
import com.mapbox.mapboxsdk.geometry.LatLng
import com.mapbox.mapboxsdk.geometry.LatLngBounds
import com.mapbox.mapboxsdk.maps.MapboxMap
import com.mapbox.mapboxsdk.maps.Style
import com.mapbox.mapboxsdk.style.expressions.Expression.interpolate
import com.mapbox.mapboxsdk.style.expressions.Expression.linear
import com.mapbox.mapboxsdk.style.expressions.Expression.stop
import com.mapbox.mapboxsdk.style.expressions.Expression.zoom
import com.mapbox.mapboxsdk.style.layers.CircleLayer
import com.mapbox.mapboxsdk.style.layers.LineLayer
import com.mapbox.mapboxsdk.style.layers.Property
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.circleColor
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.circleRadius
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.circleStrokeColor
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.circleStrokeWidth
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineCap
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineColor
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineDasharray
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineJoin
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineWidth
import com.mapbox.mapboxsdk.style.sources.GeoJsonSource
import com.nob.flymacro.core.lines.LineMap
import com.nob.flymacro.core.lines.PowerLine
import dji.v5.ux.map.MapWidget
import dji.v5.ux.mapkit.core.maps.DJIMap
import dji.v5.ux.mapkit.core.models.DJILatLng

/**
 * Draws the lines and towers: the selected line solid and the others dashed. It uses the map under DJI's, because there
 * can be thousands of them. Use it from the main thread.
 *
 * @param onTap the pilot tapped a line
 */
class LinesOnMap(private val widget: MapWidget, private val onTap: (PowerLine) -> Unit) {
    private var wanted = LineMap()
    private var drawn: LineMap? = null
    private var listeningTo: DJIMap? = null

    private val map get() = widget.map?.map as? MapboxMap

    fun show(lines: LineMap) {
        wanted = lines
        refresh()
    }

    /** Call it often: the map takes a while to load, and forgets everything when DJI changes its style. */
    fun refresh() {
        val djiMap = widget.map ?: return
        if (listeningTo !== djiMap) {
            listeningTo = djiMap
            djiMap.setOnMapClickListener(::tap)
        }
        val style = map?.style ?: return
        if (style.getSource(OTHERS) == null) {
            addLayers(style)
            drawn = null
        }
        if (drawn === wanted) return
        val selected = wanted.selected
        draw(style, OTHERS, wanted.lines.filter { it !== selected }.map(::featureOf))
        draw(style, SELECTED, listOfNotNull(selected).map(::featureOf))
        draw(style, TOWERS, wanted.towers.map { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) })
        drawn = wanted
    }

    /** Moves the map to the selected line, or to all of them without one. */
    fun goToLines() {
        val points = (wanted.selected?.let(::listOf) ?: wanted.lines).flatMap { it.points }
        if (points.isEmpty()) return
        val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.latitude, it.longitude) }).build()
        map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, pixels(MARGIN_DP).toInt()))
    }

    private fun tap(place: DJILatLng) {
        val projection = map?.projection ?: return
        val here = LatLng(place.latitude, place.longitude)
        val beside = projection.toScreenLocation(here).apply { x += pixels(FINGER_DP) }
        val withinM = here.distanceTo(projection.fromScreenLocation(beside))
        wanted.nearest(place.latitude, place.longitude, withinM)?.let(onTap)
    }

    private fun addLayers(style: Style) {
        for (id in listOf(OTHERS, SELECTED, TOWERS)) style.addSource(GeoJsonSource(id))
        val layers = listOf(
            LineLayer(OTHERS, OTHERS).withProperties(
                lineColor(BLUE), lineWidth(3f), lineDasharray(arrayOf(2.5f, 1.5f)),
            ),
            LineLayer(SELECTED, SELECTED).withProperties(
                lineColor(RED), lineWidth(5f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
            ),
            CircleLayer(TOWERS, TOWERS).withProperties(
                circleColor(BLUE), circleStrokeColor(Color.WHITE),
                circleRadius(interpolate(linear(), zoom(), stop(10, 1f), stop(16, 5f))),
                circleStrokeWidth(interpolate(linear(), zoom(), stop(12, 0f), stop(16, 1.5f))),
            ),
        )
        // Below DJI's own, so the drone and home are always on top.
        val djiIsReady = style.getLayer(DJI_LOWEST_LAYER) != null
        for (layer in layers) {
            if (djiIsReady) style.addLayerBelow(layer, DJI_LOWEST_LAYER) else style.addLayer(layer)
        }
    }

    private fun draw(style: Style, id: String, features: List<Feature>) {
        style.getSourceAs<GeoJsonSource>(id)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    private fun featureOf(line: PowerLine) =
        Feature.fromGeometry(LineString.fromLngLats(line.points.map { Point.fromLngLat(it.longitude, it.latitude) }))

    private fun pixels(dp: Float) = dp * widget.resources.displayMetrics.density

    private companion object {
        /** Each is the name of a layer and of its source. */
        const val OTHERS = "flymacro-lines"
        const val SELECTED = "flymacro-selected-line"
        const val TOWERS = "flymacro-towers"

        /** From DJI's MaplibreMapDelegate. */
        const val DJI_LOWEST_LAYER = "head-layer-id"

        val BLUE = Color.rgb(21, 101, 192)
        val RED = Color.rgb(229, 28, 35)

        /** How far from a line a finger may tap. */
        const val FINGER_DP = 24f
        const val MARGIN_DP = 72f
    }
}
