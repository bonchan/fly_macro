package com.nob.flymacro.core.lines

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import kotlin.math.atan2
import kotlin.math.hypot

/** The power lines and towers of a KML or KMZ file. [problem] says why a stored file could not be read. */
class LineFile(
    val name: String,
    val lines: List<PowerLine>,
    val towers: List<Tower>,
    val problem: String? = null,
    val canDelete: Boolean = true,
) {
    /** Hides or shows all its towers in [LineMap]. */
    val towersId = "towers:$name"
}

/**
 * A power line.
 *
 * @property points two or more
 * @property id stays the same when the pilot uploads a new version of the file, as long as the names do.
 * @property hasHeights whether the heights of [points] are real. They are above sea level, not above the take-off point,
 * so only compare them with each other.
 */
class PowerLine(
    val id: String,
    val name: String,
    val folder: String?,
    val points: List<GeoPoint>,
    val hasHeights: Boolean,
) {
    /** How far along the line each point is. */
    private val reachM: DoubleArray by lazy {
        val reach = DoubleArray(points.size)
        for (i in 1..points.lastIndex) {
            val from = points[i - 1]
            val step = LocalFrame(from.latitude, from.longitude).toLocal(points[i])
            reach[i] = reach[i - 1] + hypot(step.northM, step.eastM)
        }
        reach
    }

    val lengthM: Double get() = reachM.last()

    /** The place of the line closest to somewhere, as seen from above. */
    fun placeNear(latitude: Double, longitude: Double): PlaceOnLine {
        val frame = LocalFrame(latitude, longitude)
        val local = points.map(frame::toLocal)
        return (1..points.lastIndex).map { i ->
            val from = local[i - 1]
            val north = local[i].northM - from.northM
            val east = local[i].eastM - from.eastM
            val length2 = north * north + east * east
            val share = if (length2 == 0.0) 0.0 else -(from.northM * north + from.eastM * east) / length2
            val part = share.coerceIn(0.0, 1.0)
            PlaceOnLine(
                alongM = reachM[i - 1] + part * (reachM[i] - reachM[i - 1]),
                distanceM = hypot(from.northM + part * north, from.eastM + part * east),
                courseDeg = Math.toDegrees(atan2(east, north)),
            )
        }.minBy { it.distanceM }
    }

    /** The piece of the line between two places of it. */
    fun piece(fromM: Double, toM: Double): List<GeoPoint> =
        listOf(at(fromM)) + points.filterIndexed { i, _ -> reachM[i] > fromM && reachM[i] < toM } + at(toM)

    private fun at(alongM: Double): GeoPoint {
        val next = (1 until points.lastIndex).firstOrNull { reachM[it] >= alongM } ?: points.lastIndex
        val from = points[next - 1]
        val to = points[next]
        val length = reachM[next] - reachM[next - 1]
        val share = if (length == 0.0) 0.0 else ((alongM - reachM[next - 1]) / length).coerceIn(0.0, 1.0)
        return GeoPoint(
            latitude = from.latitude + share * (to.latitude - from.latitude),
            longitude = from.longitude + share * (to.longitude - from.longitude),
            heightM = from.heightM + share * (to.heightM - from.heightM),
        )
    }
}

/**
 * A place on a [PowerLine].
 *
 * @property alongM from its first point
 * @property distanceM from what was asked about
 * @property courseDeg where the line goes there, in the order of its points
 */
data class PlaceOnLine(val alongM: Double, val distanceM: Double, val courseDeg: Double)

class Tower(val name: String, val latitude: Double, val longitude: Double)
