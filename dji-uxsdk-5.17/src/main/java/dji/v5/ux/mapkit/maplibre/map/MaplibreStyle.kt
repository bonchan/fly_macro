package dji.v5.ux.mapkit.maplibre.map

/**
 * @author feel.feng
 * @time 2024/07/10 17:27
 * @description: 升级9.5.x后 style 被移除
 */
object MaplibreStyle {
 // FlyMacro change: DJI used Mapbox, which needs an account. OpenFreeMap (OpenStreetMap data) does not.
 // It has no satellite images, so all three names show the same street map for now.
 private const val OPEN_FREE_MAP = "https://tiles.openfreemap.org/styles/liberty"
 const val MAPBOX_STREETS = OPEN_FREE_MAP
 const val SATELLITE_STREETS = OPEN_FREE_MAP
 const val SATELLITE = OPEN_FREE_MAP
}