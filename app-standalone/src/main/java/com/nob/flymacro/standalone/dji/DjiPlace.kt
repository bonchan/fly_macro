package com.nob.flymacro.standalone.dji

import com.nob.flymacro.core.drone.GeoPoint
import dji.sdk.keyvalue.value.common.LocationCoordinate3D

/** Null without satellites: DJI then says zero or nothing. */
fun LocationCoordinate3D.toGeoPoint(): GeoPoint? {
    if (!isReal(latitude) || !isReal(longitude)) return null
    return GeoPoint(latitude, longitude, altitude ?: 0.0)
}

private fun isReal(degrees: Double?) = degrees != null && degrees.isFinite() && degrees != 0.0
