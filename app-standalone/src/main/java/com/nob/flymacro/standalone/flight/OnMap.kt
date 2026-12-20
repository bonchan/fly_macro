package com.nob.flymacro.standalone.flight

import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.mapboxsdk.camera.CameraUpdateFactory
import com.mapbox.mapboxsdk.geometry.LatLng
import com.mapbox.mapboxsdk.geometry.LatLngBounds
import com.mapbox.mapboxsdk.maps.MapboxMap
import com.mapbox.mapboxsdk.maps.Style
import com.mapbox.mapboxsdk.style.layers.Layer
import com.mapbox.mapboxsdk.style.sources.GeoJsonSource
import com.nob.flymacro.core.drone.GeoPoint
import dji.v5.ux.map.MapWidget
import dji.v5.ux.mapkit.core.maps.DJIMap
import dji.v5.ux.mapkit.core.models.DJILatLng

/**
 * What a type of flight draws on the map. It uses the map under DJI's, which is faster. Use it from the main thread.
 *
 * @param sources the name of each thing to draw. The first one also tells whether the layers are there.
 */
abstract class OnMap(private val widget: MapWidget, private val sources: List<String>) {
    private var isDrawn = false
    private var listeningTo: DJIMap? = null

    /** What each source has now. Sending thousands of lines again takes a while, so only those that change. */
    private val drawn = mutableMapOf<String, List<Any>>()

    private val map get() = widget.map?.map as? MapboxMap

    /** The layers for [sources], the lowest first. The style may need images for them too. */
    protected abstract fun layers(style: Style): List<Layer>

    /** Calls [draw] for each source. */
    protected abstract fun drawAll(style: Style)

    /** The pilot tapped the map. A finger is as wide as [withinM] there. */
    protected abstract fun onTap(latitude: Double, longitude: Double, withinM: Double)

    /** Something changed. */
    protected fun redraw() {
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
        if (style.getSource(sources.first()) == null) {
            addLayers(style)
            drawn.clear()
            isDrawn = false
        }
        if (isDrawn) return
        isDrawn = true
        drawAll(style)
    }

    private fun tap(place: DJILatLng) {
        val projection = map?.projection ?: return
        val here = LatLng(place.latitude, place.longitude)
        val beside = projection.toScreenLocation(here).apply { x += pixels(FINGER_DP) }
        onTap(place.latitude, place.longitude, here.distanceTo(projection.fromScreenLocation(beside)))
    }

    private fun addLayers(style: Style) {
        for (id in sources) style.addSource(GeoJsonSource(id))
        // Below DJI's own, so the drone and home are always on top.
        val djiIsReady = style.getLayer(DJI_LOWEST_LAYER) != null
        for (layer in layers(style)) {
            if (djiIsReady) style.addLayerBelow(layer, DJI_LOWEST_LAYER) else style.addLayer(layer)
        }
    }

    protected fun <T : Any> draw(style: Style, id: String, items: List<T>, toFeature: (T) -> Feature) {
        if (drawn[id] == items) return
        style.getSourceAs<GeoJsonSource>(id)?.setGeoJson(FeatureCollection.fromFeatures(items.map(toFeature)))
        drawn[id] = items
    }

    protected fun lineThrough(points: List<GeoPoint>): Feature =
        Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.longitude, it.latitude) }))

    /** Moves the map to show all of [points]. */
    protected fun goTo(points: List<GeoPoint>) {
        val places = points.map { LatLng(it.latitude, it.longitude) }.distinct()
        if (places.isEmpty()) return
        val move = if (places.size == 1) {
            CameraUpdateFactory.newLatLngZoom(places.single(), CLOSE_ZOOM)
        } else {
            CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(places).build(), pixels(MARGIN_DP).toInt())
        }
        map?.animateCamera(move)
    }

    protected fun pixels(dp: Float) = dp * widget.resources.displayMetrics.density

    private companion object {
        /** From DJI's MaplibreMapDelegate. */
        const val DJI_LOWEST_LAYER = "head-layer-id"

        /** How far from something a finger may tap. */
        const val FINGER_DP = 24f
        const val MARGIN_DP = 72f
        const val CLOSE_ZOOM = 17.0
    }
}
