package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.wall.Wall
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The demo scene of a wall: a tank with a stack that leaks gas. The gas blows where the pilot says that the wind blows, and
 * the pilot's points are poles as high as the points, so the video shows whether the wall is in its way.
 *
 * @param wall what the pilot has set now. Any thread can ask.
 */
class DemoWall private constructor(override val home: GeoPoint, private val wall: () -> Wall) : DemoScene {
    override val heightLimitM = 120.0
    private val frame = LocalFrame(home.latitude, home.longitude)

    override val beams: List<Beam> = buildList {
        val rings = listOf(0.0, TANK_M).map { upM -> List(SIDES) { TANK + around(it * 2 * PI / SIDES, TANK_WIDE_M, upM) } }
        for (side in 0 until SIDES) {
            for (ring in rings) add(Beam(ring[side], ring[(side + 1) % SIDES], isWire = false))
            add(Beam(rings[0][side], rings[1][side], isWire = false))
        }
        add(Beam(STACK, STACK_TOP, isWire = false))
    }

    /** The last wall drawn, because the video asks many times a second. */
    private var drawn: Pair<Wall, List<Beam>>? = null

    override val marks: List<Beam>
        get() {
            val wall = wall()
            drawn?.let { (last, marks) -> if (last == wall) return marks }
            return (posts(wall) + gas(wall)).also { drawn = wall to it }
        }

    /** A post for each point, and a line between those that are on. */
    private fun posts(wall: Wall): List<Beam> = buildList {
        fun topOf(position: GeoPoint) = frame.toLocal(position).run { Point(northM, eastM, upM) }
        for (point in wall.points) {
            val top = topOf(point.position)
            add(Beam(top.copy(upM = 0.0), top, isWire = !point.isOn))
        }
        wall.pointsOn.map { topOf(it.position) }.zipWithNext { a, b -> add(Beam(a, b, isWire = true)) }
    }

    /** It spreads as it goes. */
    private fun gas(wall: Wall): List<Beam> {
        val blowsTo = Math.toRadians((wall.windFromDeg ?: USUAL_WIND_DEG) + 180.0)
        return (-2..2).flatMap { sideways ->
            (-1..1).map { up ->
                val spread = around(blowsTo + PI / 2, sideways * GAS_WIDE_M / 2, up * GAS_HIGH_M)
                Beam(STACK_TOP, STACK_TOP + around(blowsTo, GAS_M, 0.0) + spread, isWire = true)
            }
        }
    }

    companion object {
        private const val USUAL_WIND_DEG = 270.0

        /** Home is at zero, and the tank is to the north-west. */
        private val TANK = Point(25.0, -40.0, 0.0)
        private val STACK = Point(25.0, -28.0, 0.0)
        private val STACK_TOP = STACK.copy(upM = 14.0)
        private const val TANK_M = 8.0
        private const val TANK_WIDE_M = 7.0
        private const val SIDES = 12
        private const val GAS_M = 130.0
        private const val GAS_WIDE_M = 35.0
        private const val GAS_HIGH_M = 12.0

        /** The pilot's own points can be anywhere: farther than this from the usual place, home is next to them. */
        private const val TOO_FAR_M = 500.0
        private const val BESIDE_M = 40.0

        private fun around(angle: Double, awayM: Double, upM: Double) = Point(cos(angle) * awayM, sin(angle) * awayM, upM)

        /** At the usual place, unless [start] has its points somewhere else. */
        fun near(start: Wall, latitude: Double, longitude: Double, wall: () -> Wall): DemoWall {
            val usual = GeoPoint(latitude, longitude, 0.0)
            val first = start.points.firstOrNull() ?: return DemoWall(usual, wall)
            val place = LocalFrame(latitude, longitude).toLocal(first.position)
            if (hypot(place.northM, place.eastM) < TOO_FAR_M) return DemoWall(usual, wall)
            val beside = LocalFrame(first.latitude, first.longitude).toGeo(LocalPoint(0.0, -BESIDE_M, 0.0))
            return DemoWall(beside, wall)
        }

        /** Until the pilot sets others: three points across the wind, with the gas blowing through. */
        fun madeUp(latitude: Double, longitude: Double): Wall {
            val frame = LocalFrame(latitude, longitude)
            return listOf(LocalPoint(-25.0, 40.0, 10.0), LocalPoint(25.0, 50.0, 10.0), LocalPoint(75.0, 40.0, 10.0))
                .fold(Wall()) { wall, place -> wall.add(frame.toGeo(place)) }
                .withWindFrom(USUAL_WIND_DEG).copy(selectedName = null)
        }
    }
}
