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
 * simulator all of the pilot's lines, but only the part near the drone, which changes as it flies.
 *
 * @param lines the towers of each line: where it passes and how high its wires hang there
 * @param followsDrone draws only what is within [REACH_M] of the drone, instead of all of [lines]
 */
class DemoLandscape private constructor(
    override val home: GeoPoint,
    private val lines: List<List<Point>>,
    isMadeUp: Boolean,
    private val followsDrone: Boolean,
) : DemoScene {

    /** Where the drone was when the lines nearby were last chosen. */
    private var drawnAround: Point? = null

    @Volatile
    override var beams: List<Beam> =
        if (followsDrone) emptyList() else lines.flatMap { beamsOf(it, it.indices) }
        private set

    override fun droneAt(place: Point) {
        if (!followsDrone) return
        synchronized(this) {
            val last = drawnAround
            if (last != null && hypot(place.northM - last.northM, place.eastM - last.eastM) < REDRAW_M) return
            drawnAround = place
            beams = near(place).flatMap { (line, towers) -> beamsOf(lines[line], towers) }
        }
    }

    /** The made-up line for the map, as if the pilot had uploaded it. Null with the pilot's own, which is there already. */
    val madeUpFile: LineFile? = if (!isMadeUp) null else {
        val frame = LocalFrame(home.latitude, home.longitude)
        val points = lines.single().map { frame.toGeo(LocalPoint(it.northM, it.eastM, it.upM)) }
        LineFile(
            name = MADE_UP_NAME,
            lines = listOf(PowerLine("line:$MADE_UP_NAME", MADE_UP_NAME, null, points, hasHeights = true)),
            towers = points.mapIndexed { i, point -> Tower("${i + 1}", point.latitude, point.longitude) },
            canDelete = false,
        )
    }

    /**
     * The spans of [lines] that pass within [REACH_M] of [drone], the closest first up to [MAX_NEAR_SPANS]: for each
     * stretch of a line, which line it is and which of its towers.
     */
    private fun near(drone: Point): List<Pair<Int, IntRange>> {
        val kept = lines.withIndex().flatMap { (line, towers) ->
            (1..towers.lastIndex).map { span -> Triple(line, span, distance(drone, towers[span - 1], towers[span])) }
        }.filter { it.third <= REACH_M }.sortedBy { it.third }.take(MAX_NEAR_SPANS).map { it.first to it.second }.toSet()

        return buildList {
            for ((line, towers) in lines.withIndex()) {
                var first: Int? = null
                // Span i goes from tower i - 1 to tower i. The last turn, past the end, closes the last stretch.
                for (span in 1..towers.size) {
                    val isNear = (line to span) in kept
                    if (isNear && first == null) first = span - 1
                    if (!isNear && first != null) {
                        add(line to first..span - 1)
                        first = null
                    }
                }
            }
        }
    }

    /** The towers of one line that are in [shown], and the wires between them. */
    private fun beamsOf(towers: List<Point>, shown: IntRange): List<Beam> = buildList {
        // Where the line goes at each tower: the arms are across it.
        val ways = shown.associateWith { i ->
            val along = towers[minOf(i + 1, towers.lastIndex)] - towers[max(i - 1, 0)]
            Point(along.northM, along.eastM, 0.0) * (1 / max(1e-9, hypot(along.northM, along.eastM)))
        }
        fun arm(tower: Int, side: Int): Point {
            val way = ways.getValue(tower)
            return towers[tower] + Point(-way.eastM, way.northM, 0.0) * (side * ARM_M)
        }

        for (i in shown) {
            val tower = towers[i]
            val top = tower + Point(0.0, 0.0, TOP_M)
            for (side in listOf(-FOOT_M, FOOT_M)) add(Beam((tower + ways.getValue(i) * side).copy(upM = 0.0), top, isWire = false))
            add(Beam(arm(i, -1), arm(i, 1), isWire = false))
            if (i == shown.last) continue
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

        /**
         * Of the pilot's own line in demo mode, as much as the video can draw. The files have only the corners, so a tower
         * goes at each one and others in between, so that no span is longer than [MAX_SPAN_M]. Real ones are closer.
         */
        private const val MAX_TOWERS = 40
        private const val MAX_SPAN_M = 300.0

        /**
         * In DJI's simulator: how far from the drone the lines show, how far it flies before they are chosen again, and
         * how many spans at most, the closest first, so that the video can still draw them.
         */
        private const val REACH_M = 1000.0
        private const val REDRAW_M = 50.0
        private const val MAX_NEAR_SPANS = 400

        /** The ground is flat, so a line that descends a lot would end below it. */
        private const val MIN_WIRE_M = 8.0

        /** A line that runs from west to east, north of home. */
        fun madeUp(homeLatitude: Double, homeLongitude: Double) = DemoLandscape(
            GeoPoint(homeLatitude, homeLongitude, 0.0),
            listOf((-4..4).map { Point(AWAY_M, it * SPAN_M, WIRE_M) }),
            isMadeUp = true,
            followsDrone = false,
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
            return DemoLandscape(home.copy(heightM = 0.0), listOf(towers.take(MAX_TOWERS)), isMadeUp = false, followsDrone = false)
        }

        /**
         * For DJI's simulator: the pilot's [lines] where they really are, around [home], where the simulator starts. The
         * macros fly to the real places, so the lines must be there. Their heights only count against each other, so the
         * wires hang at the usual height at the corner closest to home.
         */
        fun around(home: GeoPoint, lines: List<PowerLine>): DemoLandscape {
            val frame = LocalFrame(home.latitude, home.longitude)
            val corners = lines.map { it to withoutRepeats(it.points.map(frame::toLocal)) }.filter { it.second.size >= 2 }
            val usualUpM = corners.filter { it.first.hasHeights }.flatMap { it.second }.minByOrNull(::fromHome)?.upM

            val towers = corners.map { (line, points) ->
                towersAlong(points.map { wireAt(it, line.hasHeights, usualUpM ?: it.upM) })
            }
            return DemoLandscape(home.copy(heightM = 0.0), towers, isMadeUp = false, followsDrone = true)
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

        /** On the ground, how far [place] is from the span between [from] and [to]. */
        private fun distance(place: Point, from: Point, to: Point): Double {
            val spanNorth = to.northM - from.northM
            val spanEast = to.eastM - from.eastM
            val north = place.northM - from.northM
            val east = place.eastM - from.eastM
            val length2 = spanNorth * spanNorth + spanEast * spanEast
            val share = if (length2 == 0.0) 0.0 else ((north * spanNorth + east * spanEast) / length2).coerceIn(0.0, 1.0)
            return hypot(north - spanNorth * share, east - spanEast * share)
        }
    }
}
