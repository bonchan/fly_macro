package com.nob.flymacro.core.wall

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min

/**
 * One end or corner of the pilot's wall.
 *
 * @property name a letter. The drone goes through the points in the order of the alphabet.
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

/**
 * The wall of air that the pilot wants to scan: its points, and where the wind comes from.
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

    /** The name of the next new point, or null if there are no letters left. Letters never change, not even after [remove]. */
    val nextName: String?
        get() {
            val last = points.lastOrNull()?.name?.single() ?: return "A"
            return if (last < 'Z') (last + 1).toString() else null
        }

    /** Adds a point at the end of the wall, and selects it. */
    fun add(place: GeoPoint): Wall {
        val name = nextName ?: return this
        return copy(points = points + WallPoint(name, place.latitude, place.longitude, place.heightM), selectedName = name)
    }

    fun change(name: String, change: (WallPoint) -> WallPoint): Wall =
        copy(points = points.map { if (it.name == name) change(it).copy(name = name) else it })

    /** Without points, there is no flight to continue either. */
    fun remove(name: String): Wall {
        val left = points.filter { it.name != name }
        return copy(points = left, selectedName = selectedName.takeIf { it != name }, place = place.takeIf { left.isNotEmpty() })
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
        // The app saves these, so never change them.
        private const val POINT = "point"
        private const val WIND = "wind"
        private const val SELECTED = "selected"
        private const val PLACE = "place"

        /** Reads what [toText] wrote. Rows it cannot read do not count. */
        fun of(text: String): Wall = text.lines().fold(Wall()) { wall, row ->
            val fields = row.split(' ')
            try {
                when (fields.first()) {
                    POINT -> wall.copy(points = wall.points + pointOf(fields))
                    WIND -> wall.withWindFrom(number(fields[1]))
                    SELECTED -> wall.copy(selectedName = fields[1])
                    PLACE -> wall.copy(
                        place = WallPlace(fields[1].toInt(), number(fields[2]), fields[3].toBooleanStrict(), fields[4]),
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
