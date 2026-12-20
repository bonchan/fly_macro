package com.nob.flymacro.core.lines

import kotlin.math.abs

/** A way along a line: in the order of its points, or the other way. */
enum class Direction { FORTH, BACK }

/**
 * The way the pilot goes along a line, learned from where the photos are taken.
 *
 * @property direction null until the photos tell
 */
data class Travel(val direction: Direction? = null, private val farthestM: Double? = null) {

    /** [alongM] is from the first point of the line. */
    fun withPhotoAt(alongM: Double): Travel {
        val movedM = alongM - (farthestM ?: return Travel(farthestM = alongM))
        val way = if (movedM > 0) Direction.FORTH else Direction.BACK
        val neededM = when (direction) {
            null -> START_M
            way -> 0.0
            else -> TURN_BACK_M
        }
        return if (abs(movedM) < neededM) this else Travel(way, alongM)
    }

    private companion object {
        const val START_M = 5.0

        /** Going back a little, to repeat a photo, does not change the direction. */
        const val TURN_BACK_M = 20.0
    }
}
