package com.nob.flymacro.standalone.wall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.mapbox.geojson.Feature
import com.mapbox.geojson.Point
import com.mapbox.mapboxsdk.maps.Style
import com.mapbox.mapboxsdk.style.expressions.Expression.get
import com.mapbox.mapboxsdk.style.layers.Layer
import com.mapbox.mapboxsdk.style.layers.LineLayer
import com.mapbox.mapboxsdk.style.layers.Property
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.iconAllowOverlap
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.iconIgnorePlacement
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.iconImage
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.iconRotate
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.iconRotationAlignment
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineCap
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineColor
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineJoin
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.lineWidth
import com.mapbox.mapboxsdk.style.layers.PropertyFactory.symbolZOrder
import com.mapbox.mapboxsdk.style.layers.SymbolLayer
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.wall.Wall
import com.nob.flymacro.core.wall.WallPoint
import com.nob.flymacro.standalone.flight.OnMap
import dji.v5.ux.map.MapWidget

/**
 * Draws the wall: its points with their letters, grey if they are off and yellow if selected, the line between those that
 * are on, and arrows that show how the wind blows through it. Use it from the main thread.
 *
 * @param onTapPlace the pilot tapped the map: latitude, longitude, and how many metres a finger covers
 */
class WallOnMap(widget: MapWidget, private val onTapPlace: (Double, Double, Double) -> Unit) :
    OnMap(widget, listOf(LINE, WIND, POINTS)) {
    private var wall = Wall()

    fun show(wall: Wall) {
        this.wall = wall
        redraw()
    }

    fun goToWall() = goTo(wall.points.map { it.position })

    override fun onTap(latitude: Double, longitude: Double, withinM: Double) = onTapPlace(latitude, longitude, withinM)

    override fun layers(style: Style): List<Layer> {
        style.addImage(WIND, windArrow())
        return listOf(
            LineLayer(LINE, LINE).withProperties(
                lineColor(BLUE), lineWidth(4f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
            ),
            SymbolLayer(WIND, WIND).withProperties(
                iconImage(WIND), iconRotate(get(BLOWS_TO)), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                iconAllowOverlap(true), iconIgnorePlacement(true),
            ),
            SymbolLayer(POINTS, POINTS).withProperties(
                iconImage(get(IMAGE)), iconAllowOverlap(true), iconIgnorePlacement(true),
                symbolZOrder(Property.SYMBOL_Z_ORDER_SOURCE),
            ),
        )
    }

    override fun drawAll(style: Style) {
        val places = wall.pointsOn.map { it.position }
        draw(style, LINE, listOf(places).filter { it.size > 1 }, ::lineThrough)

        val arrows = wall.windFromDeg?.let { from -> middles(places).map { it to (from + 180.0).mod(360.0) } }.orEmpty()
        draw(style, WIND, arrows) { (place, blowsTo) ->
            featureAt(place.latitude, place.longitude).apply { addNumberProperty(BLOWS_TO, blowsTo) }
        }

        val selected = wall.selected
        // The selected one is last, so it is on top.
        draw(style, POINTS, (wall.points.filter { it != selected } + listOfNotNull(selected)).map { it to (it == selected) }) {
            (point, isSelected) ->
            val image = "flymacro-point-${point.name}-${point.isOn}-$isSelected"
            if (style.getImage(image) == null) style.addImage(image, letter(point, isSelected))
            featureAt(point.latitude, point.longitude).apply { addStringProperty(IMAGE, image) }
        }
    }

    /** Between each two points, or the only one. */
    private fun middles(places: List<GeoPoint>) = if (places.size < 2) places else places.zipWithNext { a, b ->
        GeoPoint((a.latitude + b.latitude) / 2, (a.longitude + b.longitude) / 2, 0.0)
    }

    private fun featureAt(latitude: Double, longitude: Double) = Feature.fromGeometry(Point.fromLngLat(longitude, latitude))

    /** Drawn here, because the map needs internet to write text. */
    private fun letter(point: WallPoint, isSelected: Boolean): Bitmap = draw(POINT_DP) { size ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = if (isSelected) YELLOW else Color.WHITE
        drawCircle(size / 2, size / 2, size / 2, paint)
        paint.color = if (point.isOn) BLUE else GREY
        drawCircle(size / 2, size / 2, size * 0.4f, paint)
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size * 0.5f
        paint.typeface = Typeface.DEFAULT_BOLD
        drawText(point.name, size / 2, size / 2 - (paint.ascent() + paint.descent()) / 2, paint)
    }

    /** It points up: the map then turns it to where the wind blows. */
    private fun windArrow(): Bitmap = draw(WIND_DP) { size ->
        val shape = Path().apply {
            moveTo(0.5f * size, 0.05f * size)
            lineTo(0.75f * size, 0.4f * size)
            lineTo(0.57f * size, 0.4f * size)
            lineTo(0.57f * size, 0.95f * size)
            lineTo(0.43f * size, 0.95f * size)
            lineTo(0.43f * size, 0.4f * size)
            lineTo(0.25f * size, 0.4f * size)
            close()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.05f * size }
        drawPath(shape, paint.apply { color = WIND_COLOUR; style = Paint.Style.FILL })
        drawPath(shape, paint.apply { color = Color.BLACK; style = Paint.Style.STROKE })
    }

    private fun draw(sizeDp: Float, picture: Canvas.(Float) -> Unit): Bitmap {
        val size = pixels(sizeDp)
        return Bitmap.createBitmap(size.toInt(), size.toInt(), Bitmap.Config.ARGB_8888).also { Canvas(it).picture(size) }
    }

    companion object {
        /** Each is the name of a layer and of its source. */
        private const val LINE = "flymacro-wall"
        private const val WIND = "flymacro-wind"
        private const val POINTS = "flymacro-points"

        private const val BLOWS_TO = "blows-to"
        private const val IMAGE = "image"

        private val BLUE = Color.rgb(21, 101, 192)
        private val GREY = Color.rgb(120, 120, 120)
        private val YELLOW = Color.rgb(255, 214, 0)

        /** Also in [WindCompass]. */
        val WIND_COLOUR = Color.rgb(64, 224, 255)

        private const val POINT_DP = 28f
        private const val WIND_DP = 44f
    }
}
