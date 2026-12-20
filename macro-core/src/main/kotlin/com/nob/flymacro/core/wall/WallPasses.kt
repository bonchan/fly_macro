package com.nob.flymacro.core.wall

/** A point of the wall on one pass. [raisedM] is how much higher than the point it is. */
internal data class WallStop(val pass: Int, val raisedM: Double, val isForth: Boolean, val point: WallPoint) {
    val heightM get() = point.heightM + raisedM
    val asPlace get() = WallPlace(pass, raisedM, isForth, point.name)
}

/**
 * The order in which the drone flies through the points: A, B, C, then higher C, B, A, and so on.
 *
 * Going down is the same, but it ends with a pass at the heights of the points: it never goes lower than them.
 *
 * @param points those that are on, at least one
 * @param riseM from one pass to the next. Negative to go down, and zero for a single pass.
 * @param highestM the drone must not go higher than this
 */
internal class WallPasses(private val points: List<WallPoint>, private val riseM: Double, val highestM: Double) {
    val top = points.maxBy { it.heightM }
    val lowestM = points.minOf { it.heightM }

    /** How much the points can rise. */
    val roomM = highestM - top.heightM

    fun fits(raisedM: Double) = raisedM <= roomM + TINY_M

    fun first(raisedM: Double, isForth: Boolean) =
        WallStop(pass = 1, raisedM, isForth, if (isForth) points.first() else points.last())

    /** Where to go after [stop], or null when the wall is done. */
    fun after(stop: WallStop): WallStop? {
        neighbour(stop, if (stop.isForth) 1 else -1)?.let { return stop.copy(point = it) }
        val raisedM = raisedAfter(stop.raisedM) ?: return null
        return WallStop(stop.pass + 1, raisedM, !stop.isForth, stop.point)
    }

    /** Where the drone comes from, or null for the first point of a pass. */
    fun before(stop: WallStop): WallStop? =
        neighbour(stop, if (stop.isForth) -1 else 1)?.let { stop.copy(point = it) }

    private fun neighbour(stop: WallStop, by: Int) = points.getOrNull(points.indexOfFirst { it.name == stop.point.name } + by)

    /** [place] in the points of now, because the pilot may have changed them. Null when nothing is left. */
    fun find(place: WallPlace): WallStop? {
        val next = if (place.isForth) points.find { it.name >= place.next } else points.findLast { it.name <= place.next }
        if (next != null) return WallStop(place.pass, place.raisedM, place.isForth, next)
        // The rest of that pass is off.
        return after(WallStop(place.pass, place.raisedM, place.isForth, if (place.isForth) points.last() else points.first()))
    }

    /** How much higher than the points each pass is, from one that is [raisedM]. Without end if nothing limits it. */
    fun raises(raisedM: Double): Sequence<Double> = generateSequence(raisedM, ::raisedAfter)

    val hasEnd get() = riseM <= 0 || highestM.isFinite()

    private fun raisedAfter(raisedM: Double): Double? = when {
        riseM > 0 -> (raisedM + riseM).takeIf(::fits)
        riseM < 0 && raisedM > TINY_M -> (raisedM + riseM).coerceAtLeast(0.0)
        else -> null
    }

    private companion object {
        /** So that rounding does not add or lose a pass. */
        const val TINY_M = 0.01
    }
}
