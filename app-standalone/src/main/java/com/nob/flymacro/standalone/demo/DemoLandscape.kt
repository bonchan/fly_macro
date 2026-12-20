package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.lines.LineFile
import com.nob.flymacro.core.lines.PowerLine
import com.nob.flymacro.core.lines.Tower
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Metres from home. */
data class Point(val northM: Double, val eastM: Double, val upM: Double)

/** A straight piece of a wire or a tower. */
data class Beam(val from: Point, val to: Point, val isWire: Boolean)

/**
 * What there is around the demo drone: flat ground and a power line, either made up or the pilot's own.
 *
 * @param towers where the line passes and how high its wires hang there
 */
class DemoLandscape private constructor(val home: GeoPoint, towers: List<Point>, isMadeUp: Boolean) {

    val beams: List<Beam> = buildList {
        // Where the line goes at each tower: the arms are across it.
        val ways = towers.indices.map { i ->
            val along = towers[minOf(i + 1, towers.lastIndex)] - towers[max(i - 1, 0)]
            Point(along.northM, along.eastM, 0.0) * (1 / max(1e-9, hypot(along.northM, along.eastM)))
        }
        fun arm(tower: Int, side: Int) =
            towers[tower] + Point(-ways[tower].eastM, ways[tower].northM, 0.0) * (side * ARM_M)

        for ((i, tower) in towers.withIndex()) {
            val top = tower + Point(0.0, 0.0, TOP_M)
            for (side in listOf(-FOOT_M, FOOT_M)) add(Beam((tower + ways[i] * side).copy(upM = 0.0), top, isWire = false))
            add(Beam(arm(i, -1), arm(i, 1), isWire = false))
            if (i == towers.lastIndex) continue
            for (side in -1..1) {
                val from = arm(i, side)
                val span = arm(i + 1, side) - from
                val points = (0..WIRE_PARTS).map { part ->
                    val share = part / WIRE_PARTS.toDouble()
                    // Wires hang lower in the middle of a span.
                    from + span * share - Point(0.0, 0.0, 4 * SAG_M * share * (1 - share))
                }
                points.zipWithNext { a, b -> add(Beam(a, b, isWire = true)) }
            }
        }
    }

    /** The made-up line for the map, as if the pilot had uploaded it. Null with the pilot's own, which is there already. */
    val madeUpFile: LineFile? = if (!isMadeUp) null else {
        val frame = LocalFrame(home.latitude, home.longitude)
        val points = towers.map { frame.toGeo(LocalPoint(it.northM, it.eastM, it.upM)) }
        LineFile(
            name = MADE_UP_NAME,
            lines = listOf(PowerLine("line:$MADE_UP_NAME", MADE_UP_NAME, null, points, hasHeights = true)),
            towers = points.mapIndexed { i, point -> Tower("${i + 1}", point.latitude, point.longitude) },
            canDelete = false,
        )
    }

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

    companion object {
        private const val MADE_UP_NAME = "Demo line"

        /** From home to the line. */
        private const val AWAY_M = 60.0
        private const val SPAN_M = 120.0
        private const val WIRE_M = 28.0

        /** Above the wires. */
        private const val TOP_M = 4.0
        private const val FOOT_M = 2.5
        private const val ARM_M = 4.0
        private const val SAG_M = 4.0
        private const val WIRE_PARTS = 12

        /** Of the pilot's own line, as much as the video can draw. Files with only the corners need towers in between. */
        private const val MAX_TOWERS = 40
        private const val MAX_SPAN_M = 400.0

        private const val LASER_MIN_M = 3.0
        private const val LASER_MAX_M = 1200.0

        /** A line that runs from west to east, north of home. */
        fun madeUp(homeLatitude: Double, homeLongitude: Double) = DemoLandscape(
            GeoPoint(homeLatitude, homeLongitude, 0.0),
            (-4..4).map { Point(AWAY_M, it * SPAN_M, WIRE_M) },
            isMadeUp = true,
        )

        /** Home is to the right of the start of [line]. */
        fun nextTo(line: PowerLine): DemoLandscape {
            val start = line.points.first()
            val frame = LocalFrame(start.latitude, start.longitude)
            val corners = mutableListOf<LocalPoint>()
            for (point in line.points.map(frame::toLocal)) {
                val last = corners.lastOrNull()
                if (last == null || hypot(point.northM - last.northM, point.eastM - last.eastM) > 1) corners += point
            }
            if (corners.size < 2) return madeUp(start.latitude, start.longitude)

            val (first, second) = corners
            val lengthM = hypot(second.northM, second.eastM)
            val homeNorthM = -second.eastM / lengthM * AWAY_M
            val homeEastM = second.northM / lengthM * AWAY_M
            fun towerAt(point: LocalPoint): Point {
                val climbM = if (line.hasHeights) point.upM - first.upM else 0.0
                return Point(point.northM - homeNorthM, point.eastM - homeEastM, max(MIN_WIRE_M, WIRE_M + climbM))
            }

            val towers = mutableListOf(towerAt(first))
            for (corner in corners.drop(1)) {
                val from = towers.last()
                val span = towerAt(corner) - from
                val parts = ceil(hypot(span.northM, span.eastM) / MAX_SPAN_M).toInt()
                for (part in 1..parts) towers += from + span * (part / parts.toDouble())
                if (towers.size >= MAX_TOWERS) break
            }
            val home = frame.toGeo(LocalPoint(homeNorthM, homeEastM, 0.0))
            return DemoLandscape(home.copy(heightM = 0.0), towers.take(MAX_TOWERS), isMadeUp = false)
        }

        /** The ground is flat, so a line that descends a lot would end below it. */
        private const val MIN_WIRE_M = 8.0
    }
}

private operator fun Point.plus(o: Point) = Point(northM + o.northM, eastM + o.eastM, upM + o.upM)
private operator fun Point.minus(o: Point) = Point(northM - o.northM, eastM - o.eastM, upM - o.upM)
private operator fun Point.times(by: Double) = Point(northM * by, eastM * by, upM * by)
private infix fun Point.dot(o: Point) = northM * o.northM + eastM * o.eastM + upM * o.upM
