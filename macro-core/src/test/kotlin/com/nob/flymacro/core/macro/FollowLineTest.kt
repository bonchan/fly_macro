package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneLimits
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.drone.MoveCommand
import com.nob.flymacro.core.drone.SimulatedDrone
import com.nob.flymacro.core.drone.Sticks
import kotlin.math.hypot
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowLineTest {
    private val limits = DroneLimits(maxHorizontalMps = 12.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0)
    private val home = LocalFrame(-38.95, -68.06)
    private val drone = SimulatedDrone(homeLatitude = -38.95, homeLongitude = -68.06, limits = limits)
    private var status: MacroStatus = MacroStatus.Idle
    private val runner = MacroRunner(limits) { status = it }

    private fun fly(command: MoveCommand, until: () -> Boolean) {
        while (!until()) drone.step(command, 50)
        repeat(100) { drone.step(MoveCommand.HOVER, 50) }
    }

    /** Hovers looking north, close to this place. */
    private fun hover(northM: Double, eastM: Double, heightM: Double) {
        drone.takeOff()
        fly(MoveCommand(upMps = 2.0)) { drone.heightM > heightM - 1 }
        fly(MoveCommand(forwardMps = if (northM > 0) 3.0 else -3.0)) { (drone.northM - northM) * northM >= -1.6 }
        fly(MoveCommand(rightMps = if (eastM > 0) 3.0 else -3.0)) { eastM == 0.0 || (drone.eastM - eastM) * eastM >= 0 }
    }

    private fun line(vararg points: LocalPoint): List<GeoPoint> = points.map(home::toGeo)

    private fun plan(line: List<GeoPoint>, values: SettingValues = SettingValues()) =
        FollowLine.plan(Situation(drone.state, line), values)

    /** Flies to the end and returns the closest the drone came to [line]. */
    private fun follow(line: List<GeoPoint>, values: SettingValues = SettingValues()): Double {
        val plan = plan(line, values)
        assertTrue("$plan", plan is MacroPlan.Ready)
        runner.start((plan as MacroPlan.Ready).macro)
        var closest = Double.MAX_VALUE
        while (true) {
            val move = runner.next(drone.state, Sticks()) ?: break
            drone.step(move.command, 50)
            closest = minOf(closest, distanceTo(line.map(home::toLocal)))
        }
        assertEquals(MacroStatus.Ended(FollowLine, null), status)
        return closest
    }

    private fun distanceTo(line: List<LocalPoint>): Double = line.zipWithNext { a, b ->
        val along = doubleArrayOf(b.northM - a.northM, b.eastM - a.eastM, b.upM - a.upM)
        val rel = doubleArrayOf(drone.northM - a.northM, drone.eastM - a.eastM, drone.heightM - a.upM)
        val share = (along.indices.sumOf { along[it] * rel[it] } / along.sumOf { it * it }).coerceIn(0.0, 1.0)
        sqrt(along.indices.sumOf { (rel[it] - share * along[it]).let { d -> d * d } })
    }.min()

    @Test
    fun `flies along the line at the distance and height it started with`() {
        hover(30.0, 0.0, 36.0)
        val north = drone.northM
        val height = drone.heightM
        val away = hypot(60.0 - north, height - 28.0)

        val closest = follow(line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 120.0, 28.0)))

        assertEquals(120.0, drone.eastM, 0.5)
        assertEquals(north, drone.northM, 0.3)
        assertEquals(height, drone.heightM, 0.3)
        assertEquals("still looks at the line", 0.0, turnBetween(0.0, drone.headingDeg), 1.0)
        assertEquals(away, closest, 0.4)
    }

    @Test
    fun `climbs with the line`() {
        hover(40.0, 0.0, 36.0)
        val height = drone.heightM
        val away = hypot(60.0 - drone.northM, height - 28.0)
        val closest = follow(line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 100.0, 58.0)))
        assertEquals(height + 30.0, drone.heightM, 0.5)
        assertTrue("$closest of $away", closest > away - 1.5)
    }

    @Test
    fun `keeps its distance round corners, on both sides of the line`() {
        for (side in listOf(-1.0, 1.0)) {
            val test = FollowLineTest()
            test.hover(side * 20.0, 0.0, 34.0)
            // Runs east, turns 40 degrees to the left, then 20 to the right.
            val line = line(
                LocalPoint(0.0, 0.0, 28.0), LocalPoint(0.0, 100.0, 28.0),
                LocalPoint(64.3, 176.6, 28.0), LocalPoint(98.5, 270.6, 28.0),
            )
            val away = hypot(test.drone.northM, test.drone.heightM - 28.0)
            val closest = test.follow(line)
            assertEquals("side $side", away, closest, 1.0)
            assertEquals("nose turned with the line", -20.0, turnBetween(0.0, test.drone.headingDeg), 2.0)
            assertEquals("ends next to the last point", away, test.distanceTo(line.map(home::toLocal)), 0.7)
        }
    }

    @Test
    fun `goes back when it is already at the end`() {
        hover(30.0, 0.0, 36.0)
        val line = line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 80.0, 28.0))
        follow(line)
        assertEquals(80.0, drone.eastM, 0.5)
        follow(line)
        assertEquals(0.0, drone.eastM, 0.5)
    }

    @Test
    fun `starts before the line and in the middle of it`() {
        val line = line(LocalPoint(60.0, 30.0, 28.0), LocalPoint(60.0, 100.0, 24.0))
        hover(30.0, 0.0, 36.0)
        val height = drone.heightM
        follow(line)
        assertEquals(100.0, drone.eastM, 0.5)
        assertEquals(height - 4.0, drone.heightM, 0.4)

        val middle = FollowLineTest()
        middle.hover(30.0, 65.0, 36.0)
        middle.follow(line)
        assertEquals(100.0, middle.drone.eastM, 0.5)
    }

    @Test
    fun `uses the pilot's speed`() {
        hover(30.0, 0.0, 36.0)
        val line = line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 100.0, 28.0))
        val before = drone.state.timeMs
        follow(line, SettingValues(mapOf("speed" to 8.0)))
        val fastMs = drone.state.timeMs - before
        follow(line, SettingValues(mapOf("speed" to 2.0)))
        val slowMs = drone.state.timeMs - before - fastMs
        assertTrue("$fastMs $slowMs", fastMs in 12_000..30_000 && slowMs in 50_000..65_000)
    }

    @Test
    fun `says why it cannot start`() {
        val straight = line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 100.0, 28.0))
        fun reason(line: List<GeoPoint>) = (plan(line) as? MacroPlan.NotReady)?.reason ?: "ready"

        assertEquals("Take off first", reason(straight))
        hover(30.0, 0.0, 36.0)
        val north = drone.northM
        assertEquals("ready", reason(straight))
        assertEquals("Mark at least two points of the line", reason(straight.take(1)))
        assertEquals("the same point twice", "Mark at least two points of the line", reason(listOf(straight[0], straight[0])))
        assertEquals(
            "Only 4 m from the line, needs 5",
            reason(line(LocalPoint(north + 4.5, 0.0, drone.heightM), LocalPoint(north + 4.5, 100.0, drone.heightM))),
        )
        assertEquals(
            "The drone is under the line",
            reason(line(LocalPoint(north + 2, 0.0, 50.0), LocalPoint(north + 2, 100.0, 50.0))),
        )
        assertTrue(reason(line(LocalPoint(200.0, 0.0, 28.0), LocalPoint(200.0, 100.0, 28.0))).startsWith("Too far from the line"))
        assertEquals("Too long: 600 m, limit 500", reason(line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 599.5, 28.0))))
        assertEquals("The line is too steep", reason(line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 20.0, 48.0))))
        assertEquals(
            "The line turns too sharply to follow from here",
            reason(line(LocalPoint(60.0, -60.0, 28.0), LocalPoint(60.0, 60.0, 28.0), LocalPoint(90.0, -60.0, 28.0))),
        )

        repeat(40) { drone.step(MoveCommand(rightMps = 4.0), 50) }
        assertEquals("Stop the drone first", reason(straight))
    }
}
