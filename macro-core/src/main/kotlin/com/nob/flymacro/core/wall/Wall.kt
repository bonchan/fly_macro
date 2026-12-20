package com.nob.flymacro.core.wall

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min

/**
 * One end or corner of the pilot's wall.
 *
 * @property name its letter: the first point is always A, the next one B, and so on
 * @property heightM above the take-off point, on the first pass
 * @property isOn whether the wall goes through it
 */
data class WallPoint(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val heightM: Double,
    val isOn: Boolean = true,
) {
    val position get() = GeoPoint(latitude, longitude, heightM)

    /** Up or down to the next whole metre. Not into the ground, unless it was lower already. */
    fun raised(up: Boolean) = copy(heightM = nextStep(heightM, if (up) 1.0 else -1.0).coerceAtLeast(min(heightM, LOWEST_M)))

    private companion object {
        const val LOWEST_M = 1.0
    }
}

/** The first multiple of [by] after [value], or before it if [by] is negative. */
private fun nextStep(value: Double, by: Double) = (floor(value / by + 1e-6) + 1) * by

/**
 * How far a flight along the wall got, to go on from there later.
 *
 * @property pass the first one is 1
 * @property raisedM how much higher than its points this pass is
 * @property isForth from A to the last point, not back
 * @property next the point where the drone was going
 */
data class WallPlace(val pass: Int, val raisedM: Double, val isForth: Boolean, val next: String)

private const val MOST_POINTS = 26

private fun letter(index: Int) = ('A' + index).toString()

/** The points with their letters, after something changed their order. */
private fun List<WallPoint>.lettered() = mapIndexed { index, point -> point.copy(name = letter(index)) }

/** How much longer the way from [before] to [after] gets by going through [place]. Seen from above. */
private fun detourM(before: LocalPoint?, place: LocalPoint, after: LocalPoint?): Double {
    fun awayM(from: LocalPoint, to: LocalPoint) = hypot(to.northM - from.northM, to.eastM - from.eastM)
    return (before?.let { awayM(it, place) } ?: 0.0) + (after?.let { awayM(place, it) } ?: 0.0) -
        (if (before != null && after != null) awayM(before, after) else 0.0)
}

/**
 * The wall of air that the pilot wants to scan: its points, and where the wind comes from.
 *
 * The points are one path, and their letters follow it: a new point next to A becomes A if it is outside the path, or B if
 * it is between A and the next one. The others then get new letters.
 *
 * @property windFromDeg 0 is north and 90 is east. Null until the pilot sets it.
 * @property selectedName the point the pilot is changing, or wants to fly to
 * @property place where the last flight stopped. Null if it finished, or there was none.
 */
data class Wall(
    val points: List<WallPoint> = emptyList(),
    val windFromDeg: Double? = null,
    val selectedName: String? = null,
    val place: WallPlace? = null,
) {
    /** Those the drone flies through, in order. */
    val pointsOn: List<WallPoint> get() = points.filter { it.isOn }
    val selected: WallPoint? get() = points.find { it.name == selectedName }

    /** There are no letters left. */
    val isFull get() = points.size >= MOST_POINTS

    /** Adds a point where it fits best in the path, usually at the end, and selects it. */
    fun add(place: GeoPoint): Wall {
        if (isFull) return this
        val point = WallPoint("", place.latitude, place.longitude, place.heightM)
        val index = indexFor(point, usual = points.size)
        return insert(index, point).copy(selectedName = letter(index))
    }

    /** Changes the height of a point, or turns it on or off. See [move] for the rest. */
    fun change(name: String, change: (WallPoint) -> WallPoint): Wall =
        copy(points = points.map { if (it.name == name) change(it).copy(name = name) else it })

    /** The point only gets another letter if it is now in another part of the path. */
    fun move(name: String, place: GeoPoint): Wall {
        val from = points.indexOfFirst { it.name == name }
        if (from < 0) return this
        val moved = points[from].copy(latitude = place.latitude, longitude = place.longitude, heightM = place.heightM)
        val others = remove(name)
        val to = others.indexFor(moved, usual = from)
        if (to == from) return change(name) { moved }
        val wall = others.insert(to, moved)
        return if (name == selectedName) wall.copy(selectedName = letter(to)) else wall
    }

    /** Without points, there is no flight to continue either. */
    fun remove(name: String): Wall {
        val index = points.indexOfFirst { it.name == name }
        if (index < 0) return this
        val left = points.filter { it.name != name }.lettered()
        return copy(
            points = left,
            selectedName = selectedName.takeIf { it != name }?.let { letter(if (it.index > index) it.index - 1 else it.index) },
            place = place?.takeIf { left.isNotEmpty() }?.run {
                // Without the point where it was going, the flight goes on to the one after that.
                val isLater = if (isForth) next.index > index else next.index >= index
                if (isLater) copy(next = letter((next.index - 1).coerceAtLeast(0))) else this
            },
        )
    }

    private fun insert(index: Int, point: WallPoint) = copy(
        points = (points.take(index) + point + points.drop(index)).lettered(),
        selectedName = selectedName?.let { letter(if (it.index >= index) it.index + 1 else it.index) },
        place = place?.run {
            // If it is right where the drone was flying, it goes there first.
            val isLater = if (isForth) next.index > index else next.index >= index - 1
            if (isLater) copy(next = letter(next.index + 1)) else this
        },
    )

    /**
     * Where [point] goes in the path, so that the drone does not fly back and forth. That is [usual], unless the path is
     * clearly shorter with the point somewhere else: otherwise the pilot could not make a wall with corners.
     */
    private fun indexFor(point: WallPoint, usual: Int): Int {
        val frame = LocalFrame(point.latitude, point.longitude)
        val here = LocalPoint(0.0, 0.0, 0.0)
        fun longerM(index: Int, counts: (WallPoint) -> Boolean): Double {
            fun place(point: WallPoint?) = point?.let { frame.toLocal(it.position) }
            return detourM(place(points.take(index).lastOrNull(counts)), here, place(points.drop(index).firstOrNull(counts)))
        }
        fun longerM(index: Int) = longerM(index, WallPoint::isOn)
        // Those that are off only count to choose between places that are the same for the drone.
        val best = (points.size downTo 0).minWith(compareBy({ longerM(it) }, { longerM(it) { true } }))
        return if (longerM(best) < CLEARLY_SHORTER * longerM(usual)) best else usual
    }

    fun removeAll() = Wall(windFromDeg = windFromDeg)

    /** Selects a point, or nothing if it already was. */
    fun toggle(name: String) = copy(selectedName = name.takeIf { it != selectedName })

    fun withWindFrom(degrees: Double) = copy(windFromDeg = degrees.mod(360.0))

    /** Turns the wind to the next multiple of [byDeg], which is negative to the left. Without wind, it starts at [noseDeg]. */
    fun withWindTurned(byDeg: Double, noseDeg: Double?) = withWindFrom(nextStep(windFromDeg ?: noseDeg ?: 0.0, byDeg))

    /** The point closest to a place, if it is close enough. */
    fun nearest(latitude: Double, longitude: Double, withinM: Double): WallPoint? {
        val frame = LocalFrame(latitude, longitude)
        return points.map { point -> point to frame.toLocal(point.position).let { hypot(it.northM, it.eastM) } }
            .filter { it.second <= withinM }.minByOrNull { it.second }?.first
    }

    //region As text, to save it

    fun toText(): String = buildList {
        for (point in points) add(row(POINT, point.name, point.latitude, point.longitude, point.heightM, point.isOn))
        windFromDeg?.let { add(row(WIND, it)) }
        selectedName?.let { add(row(SELECTED, it)) }
        place?.let { add(row(PLACE, it.pass, it.raisedM, it.isForth, it.next)) }
    }.joinToString("\n")

    private fun row(vararg fields: Any) = fields.joinToString(" ")

    companion object {
        /** Going on past the end is twice as long if the point stays where it was, so this must be more than a half. */
        private const val CLEARLY_SHORTER = 2.0 / 3.0

        private val String.index get() = single() - 'A'

        // The app saves these, so never change them.
        private const val POINT = "point"
        private const val WIND = "wind"
        private const val SELECTED = "selected"
        private const val PLACE = "place"

        /** Reads what [toText] wrote. Rows it cannot read do not count. */
        fun of(text: String): Wall = read(text).withoutGaps()

        /** A damaged text can miss letters, and the first version of the app left them out when the pilot removed a point. */
        private fun Wall.withoutGaps(): Wall {
            val selected = points.indexOfFirst { it.name == selectedName }
            val next = place?.run {
                if (isForth) points.count { it.name < next } else points.indexOfLast { it.name <= next }.coerceAtLeast(0)
            }
            return copy(
                points = points.lettered(),
                selectedName = if (selected < 0) null else letter(selected),
                place = if (next == null) null else place?.copy(next = letter(next)),
            )
        }

        private fun read(text: String): Wall = text.lines().fold(Wall()) { wall, row ->
            val fields = row.split(' ')
            try {
                when (fields.first()) {
                    POINT -> wall.copy(points = wall.points + pointOf(fields))
                    WIND -> wall.withWindFrom(number(fields[1]))
                    SELECTED -> wall.copy(selectedName = fields[1])
                    PLACE -> wall.copy(
                        place = WallPlace(
                            fields[1].toInt(), number(fields[2]), fields[3].toBooleanStrict(), fields[4].single().toString(),
                        ),
                    )
                    else -> wall
                }
            } catch (_: RuntimeException) {
                wall
            }
        }

        private fun pointOf(fields: List<String>): WallPoint {
            require(fields[1].single() in 'A'..'Z')
            return WallPoint(fields[1], number(fields[2]), number(fields[3]), number(fields[4]), fields[5].toBooleanStrict())
        }

        private fun number(text: String) = text.toDouble().also { require(it.isFinite()) }
    }

    //endregion
}
