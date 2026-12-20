package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.GeoPoint
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The demo scene of the odometer: a straight road on flat ground, north of home, and boxes as cars. Both lanes go east, so
 * from home the cars go to the right, and a camera that looks to that side sees them from behind.
 *
 * It is as far as the pilot's first camera needs: 42 m up and looking 45 degrees down, its laser measures 60 m to the road.
 *
 * @param clockMs moves the cars
 */
class DemoRoad(
    latitude: Double,
    longitude: Double,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
) : DemoScene {
    override val home = GeoPoint(latitude, longitude, 0.0)
    override val beams = emptyList<Beam>()

    private val road: List<Face> = buildList {
        fun stripe(northM: Double, wideM: Double, fromM: Double, toM: Double, colour: Int) =
            add(ground(northM - wideM / 2, northM + wideM / 2, fromM, toM, colour))

        stripe(AWAY_M, 2 * (LANE_M + SHOULDER_M), -HALF_M, HALF_M, ASPHALT)
        for (side in listOf(-LANE_M, LANE_M)) stripe(AWAY_M + side, PAINT_M, -HALF_M, HALF_M, WHITE)
        var eastM = -HALF_M
        while (eastM < HALF_M) {
            stripe(AWAY_M, PAINT_M, eastM, eastM + DASH_M, WHITE)
            eastM += DASH_EVERY_M
        }
    }

    override val faces: List<Face> get() = road + cars().flatMap(Box::faces)

    /** Those of one lane all go at the same speed, so they never touch. After the end of the road they start again. */
    private fun cars(): List<Box> {
        val seconds = clockMs() / 1000.0
        return LANES.flatMap { lane ->
            lane.startsM.mapIndexed { i, startM ->
                val eastM = (startM + lane.speedMps * seconds).mod(2 * HALF_M) - HALF_M
                Box(
                    from = Point(lane.northM - CAR_WIDE_M / 2, eastM - CAR_LONG_M / 2, 0.0),
                    to = Point(lane.northM + CAR_WIDE_M / 2, eastM + CAR_LONG_M / 2, CAR_HIGH_M),
                    colour = COLOURS[i % COLOURS.size],
                )
            }
        }
    }

    /** It also hits the cars. */
    override fun laserDistance(eye: Point, headingDeg: Double, pitchDeg: Double): Double? {
        val heading = Math.toRadians(headingDeg)
        val pitch = Math.toRadians(pitchDeg)
        val ray = Point(cos(pitch) * cos(heading), cos(pitch) * sin(heading), sin(pitch))
        val car = cars().mapNotNull { it.distanceTo(eye, ray) }.minOrNull()
        return listOfNotNull(super.laserDistance(eye, headingDeg, pitchDeg), car).minOrNull()
    }

    private class Lane(val northM: Double, val speedMps: Double, val startsM: List<Double>)

    private companion object {
        /** From home to the middle of the road. The camera of a drone at 42 m is half a metre higher. */
        const val AWAY_M = 42.5
        const val HALF_M = 300.0
        const val LANE_M = 3.5
        const val SHOULDER_M = 0.6
        const val PAINT_M = 0.25
        const val DASH_M = 3.0
        const val DASH_EVERY_M = 9.0

        const val CAR_LONG_M = 4.5
        const val CAR_WIDE_M = 1.8
        const val CAR_HIGH_M = 1.5

        val LANES = listOf(
            Lane(AWAY_M - LANE_M / 2, speedMps = 14.0, startsM = listOf(0.0, 35.0, 110.0, 190.0, 260.0, 350.0, 420.0, 530.0)),
            Lane(AWAY_M + LANE_M / 2, speedMps = 20.0, startsM = listOf(20.0, 120.0, 165.0, 290.0, 380.0, 470.0)),
        )

        const val ASPHALT = 0xFF50525A.toInt()
        const val WHITE = 0xFFF0F0F0.toInt()
        val COLOURS = listOf(0xFFC62828, 0xFFF5F5F5, 0xFF1565C0, 0xFFFFC107, 0xFF26A69A).map { it.toInt() }
    }
}

private val UP = Point(0.0, 0.0, 1.0)

private fun ground(southM: Double, northM: Double, westM: Double, eastM: Double, colour: Int) = Face(
    listOf(Point(southM, westM, 0.0), Point(southM, eastM, 0.0), Point(northM, eastM, 0.0), Point(northM, westM, 0.0)),
    UP,
    colour,
)

/** A box with its sides to the north, south, east and west. [from] is its lowest corner to the south-west. */
private class Box(private val from: Point, private val to: Point, private val colour: Int) {

    /** All but the bottom. The sides are darker than the top, so the shape shows. */
    fun faces(): List<Face> {
        val low = listOf(
            Point(from.northM, from.eastM, from.upM),
            Point(from.northM, to.eastM, from.upM),
            Point(to.northM, to.eastM, from.upM),
            Point(to.northM, from.eastM, from.upM),
        )
        val high = low.map { it.copy(upM = to.upM) }
        val outwards = listOf(Point(-1.0, 0.0, 0.0), Point(0.0, 1.0, 0.0), Point(1.0, 0.0, 0.0), Point(0.0, -1.0, 0.0))
        val sides = outwards.mapIndexed { i, way ->
            val next = (i + 1) % low.size
            Face(listOf(low[i], low[next], high[next], high[i]), way, darker(if (way.eastM == 0.0) 0.8 else 0.6))
        }
        return sides + Face(high, UP, colour)
    }

    private fun darker(share: Double): Int {
        fun part(shift: Int) = ((colour shr shift and 0xFF) * share).toInt() shl shift
        return (0xFF shl 24) or part(16) or part(8) or part(0)
    }

    /** How far along [ray] it enters the box, or null if it misses. */
    fun distanceTo(eye: Point, ray: Point): Double? {
        var enters = 0.0
        var leaves = Double.MAX_VALUE
        for (along in listOf(Point::northM, Point::eastM, Point::upM)) {
            val speed = along(ray)
            val toFrom = along(from) - along(eye)
            val toTo = along(to) - along(eye)
            if (speed == 0.0) {
                if (toFrom > 0 || toTo < 0) return null
                continue
            }
            enters = max(enters, min(toFrom / speed, toTo / speed))
            leaves = min(leaves, max(toFrom / speed, toTo / speed))
        }
        return enters.takeIf { it <= leaves && it > 0 }
    }
}
