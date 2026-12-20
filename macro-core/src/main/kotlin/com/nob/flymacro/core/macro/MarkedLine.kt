package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The points of a power line that the pilot marks with the laser, in order. */
class MarkedLine {
    @Volatile
    var points: List<GeoPoint> = emptyList()
        private set

    /** Adds what the laser hits. Returns why it could not, or null. */
    fun mark(drone: DroneState): String? {
        val point = drone.laserPoint ?: return "Turn the laser on and aim at the line"
        val last = points.lastOrNull()
        if (last != null) {
            val fromLast = LocalFrame(last.latitude, last.longitude).toLocal(point)
            if (hypot(fromLast.northM, fromLast.eastM) < MIN_GAP_M) return "Too close to the last point"
        }
        points = points + point
        return null
    }

    /**
     * Describes the last point, for example "Point 2: 120 m from the last one, 3 m lower". A point that is much lower
     * tells the pilot that the laser missed the wire and hit the ground behind it.
     */
    val summary: String
        get() {
            val points = points
            val name = "Point ${points.size}"
            if (points.size < 2) return name
            val (from, to) = points.takeLast(2)
            val gap = LocalFrame(from.latitude, from.longitude).toLocal(to)
            val climbM = (to.heightM - from.heightM).roundToInt()
            val height = if (climbM < 0) "${-climbM} m lower" else "$climbM m higher"
            return "$name: ${hypot(gap.northM, gap.eastM).roundToInt()} m from the last one, $height"
        }

    fun clear() {
        points = emptyList()
    }

    private companion object {
        const val MIN_GAP_M = 5.0
    }
}
