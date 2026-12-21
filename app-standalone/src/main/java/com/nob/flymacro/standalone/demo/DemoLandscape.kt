package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.lines.LineFile
import com.nob.flymacro.core.lines.PowerLine
import com.nob.flymacro.core.lines.Tower
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

/**
 * The scene of power lines: flat ground and lines. In demo mode one line, either made up or the pilot's own; in DJI's
 * simulator all of the pilot's lines nearby.
 *
 * @param runs each one a line, or the part of one that is near: where it passes and how high its wires hang there
 */
class DemoLandscape private constructor(
    override val home: GeoPoint,
    runs: List<List<Point>>,
    isMadeUp: Boolean,
) : DemoScene {

    override val beams: List<Beam> = runs.flatMap(::beamsOf)

    /** The made-up line for the map, as if the pilot had uploaded it. Null with the pilot's own, which is there already. */
    val madeUpFile: LineFile? = if (!isMadeUp) null else {
        val frame = LocalFrame(home.latitude, home.longitude)
        val points = runs.single().map { frame.toGeo(LocalPoint(it.northM, it.eastM, it.upM)) }
        LineFile(
            name = MADE_UP_NAME,
            lines = listOf(PowerLine("line:$MADE_UP_NAME", MADE_UP_NAME, null, points, hasHeights = true)),
            towers = points.mapIndexed { i, point -> Tower("${i + 1}", point.latitude, point.longitude) },
            canDelete = false,
        )
    }

    /** The towers of one line, and the wires between them. */
    private fun beamsOf(towers: List<Point>): List<Beam> = buildList {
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

    companion object {
        private const val MADE_UP_NAME = "Demo line"

        /** From home to the line. */
        private const val AWAY_M = 60.0
        private const val SPAN_M = 120.0

        /** Where the wires hang when the file has no heights. */
        private const val WIRE_M = 15.0

        /** Above the wires. */
        private const val TOP_M = 4.0
        private const val FOOT_M = 2.5
        private const val ARM_M = 4.0
        private const val SAG_M = 4.0
        private const val WIRE_PARTS = 12

        /** Of the pilot's own line, as much as the video can draw. Files with only the corners need towers in between. */
        private const val MAX_TOWERS = 40
        private const val MAX_SPAN_M = 400.0

        /** In DJI's simulator: how far from home the lines show, and how many towers at most, the closest first. */
        private const val REACH_M = 3000.0
        private const val MAX_NEAR_TOWERS = 300

        /** The ground is flat, so a line that descends a lot would end below it. */
        private const val MIN_WIRE_M = 8.0

        /** A line that runs from west to east, north of home. */
        fun madeUp(homeLatitude: Double, homeLongitude: Double) = DemoLandscape(
            GeoPoint(homeLatitude, homeLongitude, 0.0),
            listOf((-4..4).map { Point(AWAY_M, it * SPAN_M, WIRE_M) }),
            isMadeUp = true,
        )

        /** Home is to the right of the start of [line]. */
        fun nextTo(line: PowerLine): DemoLandscape {
            val start = line.points.first()
            val frame = LocalFrame(start.latitude, start.longitude)
            val corners = withoutRepeats(line.points.map(frame::toLocal))
            if (corners.size < 2) return madeUp(start.latitude, start.longitude)

            val (first, second) = corners
            val lengthM = hypot(second.northM, second.eastM)
            val homeNorthM = -second.eastM / lengthM * AWAY_M
            val homeEastM = second.northM / lengthM * AWAY_M
            val towers = towersAlong(
                corners.map { wireAt(it, line.hasHeights, first.upM) - Point(homeNorthM, homeEastM, 0.0) },
            )
            val home = frame.toGeo(LocalPoint(homeNorthM, homeEastM, 0.0))
            return DemoLandscape(home.copy(heightM = 0.0), listOf(towers.take(MAX_TOWERS)), isMadeUp = false)
        }

        /**
         * For DJI's simulator: the pilot's [lines] where they really are, as far as [REACH_M] from [home]. The macros fly
         * to the real places, so the lines must be there. Their heights only count against each other, so the wires hang
         * at the usual height at the corner closest to home.
         */
        fun around(home: GeoPoint, lines: List<PowerLine>): DemoLandscape {
            val frame = LocalFrame(home.latitude, home.longitude)
            val corners = lines.map { it to withoutRepeats(it.points.map(frame::toLocal)) }.filter { it.second.size >= 2 }
            val usualUpM = corners.filter { it.first.hasHeights }.flatMap { it.second }.minByOrNull(::fromHome)?.upM

            val runs = corners.flatMap { (line, points) ->
                towersAlong(points.map { wireAt(it, line.hasHeights, usualUpM ?: it.upM) }).inReach()
            }
            var towers = 0
            val shown = runs.sortedBy { run -> run.minOf { hypot(it.northM, it.eastM) } }.filter { run ->
                (towers + run.size <= MAX_NEAR_TOWERS).also { if (it) towers += run.size }
            }
            return DemoLandscape(home.copy(heightM = 0.0), shown, isMadeUp = false)
        }

        private fun fromHome(point: LocalPoint) = hypot(point.northM, point.eastM)

        /** The corners of a line, without those within a metre of the one before. */
        private fun withoutRepeats(points: List<LocalPoint>): List<LocalPoint> = points.fold(listOf()) { kept, point ->
            val last = kept.lastOrNull()
            if (last == null || hypot(point.northM - last.northM, point.eastM - last.eastM) > 1) kept + point else kept
        }

        /** Where the wires hang at [corner], with heights against [usualUpM], where they hang at [WIRE_M]. */
        private fun wireAt(corner: LocalPoint, hasHeights: Boolean, usualUpM: Double): Point {
            val climbM = if (hasHeights) corner.upM - usualUpM else 0.0
            return Point(corner.northM, corner.eastM, max(MIN_WIRE_M, WIRE_M + climbM))
        }

        /** A tower at each corner, and others in between where the span is too long. */
        private fun towersAlong(corners: List<Point>): List<Point> {
            val towers = mutableListOf(corners.first())
            for (corner in corners.drop(1)) {
                val from = towers.last()
                val span = corner - from
                val parts = ceil(hypot(span.northM, span.eastM) / MAX_SPAN_M).toInt()
                for (part in 1..parts) towers += from + span * (part / parts.toDouble())
            }
            return towers
        }

        /** The stretches of a line within [REACH_M] of home, each with two towers at least. */
        private fun List<Point>.inReach(): List<List<Point>> {
            val runs = mutableListOf<MutableList<Point>>()
            var run: MutableList<Point>? = null
            for (tower in this) {
                if (hypot(tower.northM, tower.eastM) > REACH_M) {
                    run = null
                } else {
                    if (run == null) run = mutableListOf<Point>().also { runs += it }
                    run += tower
                }
            }
            return runs.filter { it.size >= 2 }
        }
    }
}
