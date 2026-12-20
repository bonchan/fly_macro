package com.nob.flymacro.standalone.lines

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.mapbox.geojson.Feature
import com.mapbox.geojson.Point
import com.mapbox.mapboxsdk.maps.Style
import com.mapbox.mapboxsdk.style.expressions.Expression.interpolate
import com.mapbox.mapboxsdk.style.expressions.Expression.linear
import com.mapbox.mapboxsdk.style.expressions.Expression.stop
import com.mapbox.mapboxsdk.style.expressions.Expression.zoom
import com.mapbox.mapboxsdk.style.layers.CircleLayer
import com.mapbox.mapboxsdk.style.layers.Layer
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
import com.nob.flymacro.core.inspection.Inspection
import com.nob.flymacro.core.lines.Direction
import com.nob.flymacro.core.lines.LineMap
import com.nob.flymacro.core.lines.PowerLine
import com.nob.flymacro.standalone.flight.OnMap
import dji.v5.ux.map.MapWidget

/**
 * Draws the lines and towers: the selected line solid and the others dashed, with arrows to where the pilot goes, and in
 * green what is inspected. Use it from the main thread.
 *
 * @param onTapLine the pilot tapped a line
 */
class LinesOnMap(widget: MapWidget, private val onTapLine: (PowerLine) -> Unit) :
    OnMap(widget, listOf(OTHERS, SELECTED, DONE, WAY, TOWERS)) {
    private var lines = LineMap()
    private var inspection: Inspection? = null

    fun show(lines: LineMap) {
        this.lines = lines
        redraw()
    }

    /** Also shows what is done of this one, or of none. */
    fun show(inspection: Inspection?) {
        this.inspection = inspection
        redraw()
    }

    override fun drawAll(style: Style) {
        val selected = lines.selected
        draw(style, OTHERS, lines.lines.filter { it !== selected }) { lineThrough(it.points) }
        draw(style, SELECTED, listOfNotNull(selected)) { lineThrough(it.points) }
        draw(style, WAY, listOfNotNull(selected?.let { line -> lines.travel.direction?.let { line to it } })) { (line, direction) ->
            lineThrough(if (direction == Direction.FORTH) line.points else line.points.asReversed())
        }
        val inspected = inspection?.progress.orEmpty().filter { lines.showLines && it.line.id !in lines.hidden }
        draw(style, DONE, inspected.flatMap { progress -> progress.done.map { progress.line to it } }) { (line, stretch) ->
            lineThrough(line.piece(stretch.fromM, stretch.toM))
        }
        draw(style, TOWERS, lines.towers) { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) }
    }

    /** Moves the map to the selected line, or to all of them without one. */
    fun goToLines() = goTo((lines.selected?.let(::listOf) ?: lines.lines).flatMap { it.points })

    override fun onTap(latitude: Double, longitude: Double, withinM: Double) {
        lines.nearest(latitude, longitude, withinM)?.let(onTapLine)
    }

    override fun layers(style: Style): List<Layer> {
        style.addImage(ARROW, arrow())
        return listOf(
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
    }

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

    private companion object {
        /** Each is the name of a layer and of its source. */
        const val OTHERS = "flymacro-lines"
        const val SELECTED = "flymacro-selected-line"
        const val TOWERS = "flymacro-towers"
        const val DONE = "flymacro-done"
        const val WAY = "flymacro-way"
        const val ARROW = "flymacro-arrow"

        val BLUE = Color.rgb(21, 101, 192)
        val RED = Color.rgb(229, 28, 35)
        val GREEN = Color.rgb(46, 160, 60)

        const val ARROW_DP = 18f
    }
}
