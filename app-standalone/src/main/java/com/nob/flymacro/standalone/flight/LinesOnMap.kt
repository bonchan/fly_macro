package com.nob.flymacro.standalone.flight

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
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
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.iconAllowOverlap
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.iconIgnorePlacement
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.iconImage
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineCap
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineColor
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineDasharray
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineJoin
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineWidth
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.symbolPlacement
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.symbolSpacing
import com.mapbox.mapboxsdk.style.layers.SymbolLayer
import com.mapbox.mapboxsdk.style.sources.GeoJsonSource
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.inspection.Inspection
import com.nob.flymacro.core.lines.Direction
import com.nob.flymacro.core.lines.LineMap
import com.nob.flymacro.core.lines.PowerLine
import dji.v5.ux.map.MapWidget
import dji.v5.ux.mapkit.core.maps.DJIMap
import dji.v5.ux.mapkit.core.models.DJILatLng

/**
 * Draws the lines and towers: the selected line solid and the others dashed, with arrows to where the pilot goes, and in
 * green what is inspected. It uses the map under DJI's, because there can be thousands of lines. Use it from the main
 * thread.
 *
 * @param onTap the pilot tapped a line
 */
class LinesOnMap(private val widget: MapWidget, private val onTap: (PowerLine) -> Unit) {
    private var lines = LineMap()
    private var inspection: Inspection? = null
    private var isDrawn = false
    private var listeningTo: DJIMap? = null

    /** What each source has now. Sending thousands of lines again takes a while, so only those that change. */
    private val drawn = mutableMapOf<String, List<Any>>()

    private val map get() = widget.map?.map as? MapboxMap

    fun show(lines: LineMap) {
        this.lines = lines
        isDrawn = false
        refresh()
    }

    /** Also shows what is done of this one, or of none. */
    fun show(inspection: Inspection?) {
        this.inspection = inspection
        isDrawn = false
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
            drawn.clear()
            isDrawn = false
        }
        if (isDrawn) return
        isDrawn = true

        val selected = lines.selected
        draw(style, OTHERS, lines.lines.filter { it !== selected }) { featureOf(it.points) }
        draw(style, SELECTED, listOfNotNull(selected)) { featureOf(it.points) }
        draw(style, WAY, listOfNotNull(selected?.let { line -> lines.travel.direction?.let { line to it } })) { (line, direction) ->
            featureOf(if (direction == Direction.FORTH) line.points else line.points.asReversed())
        }
        val inspected = inspection?.progress.orEmpty().filter { lines.showLines && it.line.id !in lines.hidden }
        draw(style, DONE, inspected.flatMap { progress -> progress.done.map { progress.line to it } }) { (line, stretch) ->
            featureOf(line.piece(stretch.fromM, stretch.toM))
        }
        draw(style, TOWERS, lines.towers) { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) }
    }

    /** Moves the map to the selected line, or to all of them without one. */
    fun goToLines() {
        val points = (lines.selected?.let(::listOf) ?: lines.lines).flatMap { it.points }
        if (points.isEmpty()) return
        val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.latitude, it.longitude) }).build()
        map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, pixels(MARGIN_DP).toInt()))
    }

    private fun tap(place: DJILatLng) {
        val projection = map?.projection ?: return
        val here = LatLng(place.latitude, place.longitude)
        val beside = projection.toScreenLocation(here).apply { x += pixels(FINGER_DP) }
        val withinM = here.distanceTo(projection.fromScreenLocation(beside))
        lines.nearest(place.latitude, place.longitude, withinM)?.let(onTap)
    }

    private fun addLayers(style: Style) {
        for (id in listOf(OTHERS, SELECTED, DONE, WAY, TOWERS)) style.addSource(GeoJsonSource(id))
        style.addImage(ARROW, arrow())
        val layers = listOf(
            LineLayer(OTHERS, OTHERS).withProperties(
                lineColor(BLUE), lineWidth(3f), lineDasharray(arrayOf(2.5f, 1.5f)),
            ),
            LineLayer(SELECTED, SELECTED).withProperties(
                lineColor(RED), lineWidth(5f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
            ),
            LineLayer(DONE, DONE).withProperties(
                lineColor(GREEN), lineWidth(5f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
            ),
            SymbolLayer(WAY, WAY).withProperties(
                symbolPlacement(Property.SYMBOL_PLACEMENT_LINE), symbolSpacing(70f),
                iconImage(ARROW), iconAllowOverlap(true), iconIgnorePlacement(true),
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

    private fun <T : Any> draw(style: Style, id: String, items: List<T>, toFeature: (T) -> Feature) {
        if (drawn[id] == items) return
        style.getSourceAs<GeoJsonSource>(id)?.setGeoJson(FeatureCollection.fromFeatures(items.map(toFeature)))
        drawn[id] = items
    }

    private fun featureOf(points: List<GeoPoint>) =
        Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.longitude, it.latitude) }))

    /** It points to the right: the map then turns it along the line. */
    private fun arrow(): Bitmap {
        val size = pixels(ARROW_DP)
        val shape = Path().apply {
            moveTo(0.2f * size, 0.12f * size)
            lineTo(0.88f * size, 0.5f * size)
            lineTo(0.2f * size, 0.88f * size)
            close()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.1f * size }
        return Bitmap.createBitmap(size.toInt(), size.toInt(), Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            canvas.drawPath(shape, paint.apply { color = Color.WHITE; style = Paint.Style.FILL })
            canvas.drawPath(shape, paint.apply { color = Color.BLACK; style = Paint.Style.STROKE })
        }
    }

    private fun pixels(dp: Float) = dp * widget.resources.displayMetrics.density

    private companion object {
        /** Each is the name of a layer and of its source. */
        const val OTHERS = "flymacro-lines"
        const val SELECTED = "flymacro-selected-line"
        const val TOWERS = "flymacro-towers"
        const val DONE = "flymacro-done"
        const val WAY = "flymacro-way"
        const val ARROW = "flymacro-arrow"

        /** From DJI's MaplibreMapDelegate. */
        const val DJI_LOWEST_LAYER = "head-layer-id"

        val BLUE = Color.rgb(21, 101, 192)
        val RED = Color.rgb(229, 28, 35)
        val GREEN = Color.rgb(46, 160, 60)

        /** How far from a line a finger may tap. */
        const val FINGER_DP = 24f
        const val MARGIN_DP = 72f
        const val ARROW_DP = 18f
    }
}
