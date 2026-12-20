package com.nob.flymacro.core.drone

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/** [heightM] is above the take-off point. */
data class GeoPoint(val latitude: Double, val longitude: Double, val heightM: Double)

/** A place in metres from the origin of a [LocalFrame]. [upM] is above the take-off point, like all heights. */
data class LocalPoint(val northM: Double, val eastM: Double, val upM: Double)

/** Turns coordinates into metres around one place, which is exact enough for a few kilometres. */
class LocalFrame(private val latitude: Double, private val longitude: Double) {
    private val metresPerDegreeEast = METRES_PER_DEGREE * cos(Math.toRadians(latitude))

    fun toLocal(point: GeoPoint) = LocalPoint(
        northM = (point.latitude - latitude) * METRES_PER_DEGREE,
        eastM = (point.longitude - longitude) * metresPerDegreeEast,
        upM = point.heightM,
    )

    fun toGeo(point: LocalPoint) = GeoPoint(
        latitude = latitude + point.northM / METRES_PER_DEGREE,
        longitude = longitude + point.eastM / metresPerDegreeEast,
        heightM = point.upM,
    )

    private companion object {
        const val METRES_PER_DEGREE = 111_320.0
    }
}

/** A straight piece of a line or a route. Lengths and sides are as seen from above. */
internal class Leg(val from: LocalPoint, val to: LocalPoint) {
    val lengthM = hypot(to.northM - from.northM, to.eastM - from.eastM)
    val northShare = (to.northM - from.northM) / lengthM
    val eastShare = (to.eastM - from.eastM) / lengthM
    val courseDeg = Math.toDegrees(atan2(eastShare, northShare)).mod(360.0)

    /** Metres up for every metre ahead. */
    val slope = (to.upM - from.upM) / lengthM

    /** How far along this leg [point] is. Negative before the start, more than [lengthM] after the end. */
    fun alongM(point: LocalPoint) =
        (point.northM - from.northM) * northShare + (point.eastM - from.eastM) * eastShare

    /** How far to the right of this leg [point] is. Negative on the left. */
    fun rightM(point: LocalPoint) =
        (point.eastM - from.eastM) * northShare - (point.northM - from.northM) * eastShare

    fun at(alongM: Double) =
        LocalPoint(from.northM + northShare * alongM, from.eastM + eastShare * alongM, heightAt(alongM))

    fun heightAt(alongM: Double) = from.upM + slope * alongM.coerceIn(0.0, lengthM)
}
