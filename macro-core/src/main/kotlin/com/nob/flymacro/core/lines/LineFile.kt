package com.nob.flymacro.core.lines

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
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
    val lengthM: Double by lazy {
        points.zipWithNext { from, to ->
            LocalFrame(from.latitude, from.longitude).toLocal(to).run { hypot(northM, eastM) }
        }.sum()
    }
}

class Tower(val name: String, val latitude: Double, val longitude: Double)
