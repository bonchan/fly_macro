package com.nob.flymacro.standalone.demo

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Metres from home. */
data class Point(val northM: Double, val eastM: Double, val upM: Double)

/** A straight piece of a wire or a tower. */
data class Beam(val from: Point, val to: Point, val isWire: Boolean)

/** What there is around the demo drone: flat ground and a power line that runs east to west, north of home. */
object DemoLandscape {
    private const val LINE_NORTH_M = 60.0
    private const val SPAN_M = 120.0
    private const val TOWER_M = 32.0
    private const val WIRE_M = 28.0
    private const val ARM_M = 4.0
    private const val SAG_M = 4.0
    private const val WIRE_PARTS = 12

    private const val LASER_MIN_M = 3.0
    private const val LASER_MAX_M = 1200.0

    val beams: List<Beam> = buildList {
        for (tower in -4..4) {
            val east = tower * SPAN_M
            val top = Point(LINE_NORTH_M, east, TOWER_M)
            add(Beam(Point(LINE_NORTH_M, east - 2.5, 0.0), top, isWire = false))
            add(Beam(Point(LINE_NORTH_M, east + 2.5, 0.0), top, isWire = false))
            add(Beam(Point(LINE_NORTH_M - ARM_M, east, WIRE_M), Point(LINE_NORTH_M + ARM_M, east, WIRE_M), isWire = false))
            if (tower == 4) continue
            for (side in -1..1) {
                val points = (0..WIRE_PARTS).map { part ->
                    val share = part / WIRE_PARTS.toDouble()
                    Point(LINE_NORTH_M + side * ARM_M, east + share * SPAN_M, wireHeight(share))
                }
                points.zipWithNext { from, to -> add(Beam(from, to, isWire = true)) }
            }
        }
    }

    /** Wires hang lower in the middle of a span. */
    private fun wireHeight(share: Double) = WIRE_M - 4 * SAG_M * share * (1 - share)

    /**
     * What a laser at [eye] would measure, or null if it hits nothing in its range.
     * Passing within a degree of a wire is enough, so wires are easier to hit than in real life.
     */
    fun laserDistance(eye: Point, headingDeg: Double, pitchDeg: Double): Double? {
        val heading = Math.toRadians(headingDeg)
        val pitch = Math.toRadians(pitchDeg)
        val ray = Point(cos(pitch) * cos(heading), cos(pitch) * sin(heading), sin(pitch))

        val ground = if (ray.upM < 0) eye.upM / -ray.upM else null
        val nearest = (beams.mapNotNull { distanceTo(it, eye, ray) } + listOfNotNull(ground)).minOrNull()
        return nearest?.takeIf { it in LASER_MIN_M..LASER_MAX_M }
    }

    /** How far along [ray] it passes closest to [beam], or null if that is not close enough to hit it. */
    private fun distanceTo(beam: Beam, eye: Point, ray: Point): Double? {
        val along = beam.to - beam.from
        val toEye = eye - beam.from
        val slant = ray dot along
        val length2 = along dot along
        val share = ((along dot toEye) - slant * (ray dot toEye)) / max(1e-9, length2 - slant * slant)
        val nearest = share.coerceIn(0.0, 1.0)
        val distance = nearest * slant - (ray dot toEye)
        if (distance <= 0) return null

        val miss = toEye + ray * distance - along * nearest
        return distance.takeIf { sqrt(miss dot miss) <= max(0.3, distance * tan(Math.toRadians(1.0))) }
    }

    private operator fun Point.plus(o: Point) = Point(northM + o.northM, eastM + o.eastM, upM + o.upM)
    private operator fun Point.minus(o: Point) = Point(northM - o.northM, eastM - o.eastM, upM - o.upM)
    private operator fun Point.times(by: Double) = Point(northM * by, eastM * by, upM * by)
    private infix fun Point.dot(o: Point) = northM * o.northM + eastM * o.eastM + upM * o.upM
}
