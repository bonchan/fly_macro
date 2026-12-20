package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneLimits
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.drone.MoveCommand
import com.nob.flymacro.core.drone.SimulatedDrone
import com.nob.flymacro.core.drone.Sticks
import com.nob.flymacro.core.lines.Direction
import com.nob.flymacro.core.lines.PowerLine
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowLineTest private constructor(private val limits: DroneLimits) {
    constructor() : this(DroneLimits(maxHorizontalMps = 12.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0))

    private val home = LocalFrame(-38.95, -68.06)
    private val drone = SimulatedDrone(homeLatitude = -38.95, homeLongitude = -68.06, limits = limits)
    private var status: MacroStatus = MacroStatus.Idle
    private val runner = MacroRunner(limits) { status = it }
    private var topMps = 0.0

    private fun fly(command: MoveCommand, until: () -> Boolean) {
        while (!until()) drone.step(command, 50)
        repeat(100) { drone.step(MoveCommand.HOVER, 50) }
    }

    /** Hovers close to this place. The nose points north-east, so along a line to the east it goes east. */
    private fun hover(northM: Double, eastM: Double, heightM: Double) {
        drone.takeOff()
        fly(MoveCommand(upMps = 2.0)) { drone.heightM > heightM - 1 }
        fly(MoveCommand(forwardMps = if (northM > 0) 3.0 else -3.0)) { (drone.northM - northM) * northM >= -1.6 }
        fly(MoveCommand(rightMps = if (eastM > 0) 3.0 else -3.0)) { eastM == 0.0 || (drone.eastM - eastM) * eastM >= 0 }
        turnTo(45.0)
    }

    private fun turnTo(headingDeg: Double) {
        fun left() = turnBetween(drone.headingDeg, headingDeg)
        fly(MoveCommand(yawRateDegPerSec = if (left() > 0) 5.0 else -5.0)) { abs(left()) < 0.5 }
    }

    /** The heights are above sea level in a file: home is at 270 m. */
    private fun line(vararg points: LocalPoint, hasHeights: Boolean = true) =
        PowerLine("id", "name", null, points.map { home.toGeo(it.copy(upM = it.upM + 270)) }, hasHeights)

    private fun PowerLine.local() = points.map(home::toLocal).map { it.copy(upM = it.upM - 270) }

    private fun nose(option: String) =
        SettingValues(mapOf("nose" to FollowLine.NOSE.options.indexOf(option).also { assertTrue(it >= 0) }.toDouble()))

    private fun plan(line: PowerLine?, values: SettingValues = SettingValues(), direction: Direction? = null) =
        FollowLine.plan(Situation(drone.state, line, direction), values)

    /** Flies to the end and returns the closest the drone came to [line]. */
    private fun follow(line: PowerLine, values: SettingValues = SettingValues(), direction: Direction? = null): Double {
        val plan = plan(line, values, direction)
        assertTrue("$plan", plan is MacroPlan.Ready)
        runner.start((plan as MacroPlan.Ready).macro)
        var closest = Double.MAX_VALUE
        while (true) {
            val move = runner.next(drone.state, Sticks()) ?: break
            drone.step(move.command, 50)
            closest = minOf(closest, distanceTo(line.local()))
            topMps = maxOf(topMps, drone.state.speedMps)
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
        val heading = drone.headingDeg
        val away = hypot(60.0 - north, height - 28.0)

        val closest = follow(line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 120.0, 28.0)), nose("As it is"))

        assertEquals(120.0, drone.eastM, 0.5)
        assertEquals(north, drone.northM, 0.3)
        assertEquals(height, drone.heightM, 0.3)
        assertEquals("still looks at the line", heading, drone.headingDeg, 1.0)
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
            val heading = test.drone.headingDeg
            val closest = test.follow(line, nose("As it is"))
            assertEquals("side $side", away, closest, 1.0)
            assertEquals("nose turned with the line", heading - 20.0, test.drone.headingDeg, 2.0)
            assertEquals("ends next to the last point", away, test.distanceTo(line.local()), 0.7)
        }
    }

    @Test
    fun `goes where the nose leans, whatever the order of the points`() {
        hover(30.0, 0.0, 36.0)
        val line = line(LocalPoint(60.0, 80.0, 28.0), LocalPoint(60.0, 0.0, 28.0))
        follow(line)
        assertEquals(80.0, drone.eastM, 0.5)
        assertEquals(MacroPlan.NotReady("The line ends here. Turn the nose to go back"), plan(line))
        turnTo(0.0)
        val how = "Take photos along the line, or turn the nose a bit to the side you want to go"
        assertEquals(MacroPlan.NotReady(how), plan(line))
        turnTo(-45.0)
        follow(line)
        assertEquals(0.0, drone.eastM, 0.5)
    }

    @Test
    fun `goes the way of the photos, whatever the nose does`() {
        val line = line(LocalPoint(60.0, -80.0, 28.0), LocalPoint(60.0, 80.0, 28.0))
        hover(30.0, 0.0, 36.0)
        assertTrue((plan(line, direction = Direction.BACK) as MacroPlan.Ready).summary.startsWith("80 m west"))
        follow(line, direction = Direction.BACK)
        assertEquals(-80.0, drone.eastM, 0.5)
        val over = MacroPlan.NotReady("The line ends here. Select it again to go back")
        assertEquals(over, plan(line, direction = Direction.BACK))
        turnTo(0.0)
        follow(line, direction = Direction.FORTH)
        assertEquals(80.0, drone.eastM, 0.5)
    }

    @Test
    fun `turns the nose in its place and then flies`() {
        val line = line(LocalPoint(60.0, -80.0, 28.0), LocalPoint(60.0, 80.0, 28.0))
        val expected = mapOf(
            ("Ahead" to Direction.FORTH) to 90.0, ("Ahead" to Direction.BACK) to 270.0,
            ("At the line" to Direction.FORTH) to 0.0, ("At the line" to Direction.BACK) to 0.0,
            ("Same angle" to Direction.FORTH) to 45.0, ("Same angle" to Direction.BACK) to 315.0,
        )
        for ((case, headingDeg) in expected) {
            val test = FollowLineTest()
            test.hover(30.0, 0.0, 36.0)
            val okDeg = if (case.first == "Same angle") 4.0 else 2.0 // It does not start at exactly 45.
            val plan = test.plan(line, nose(case.first), case.second) as MacroPlan.Ready
            val start = test.drone.run { hypot(northM, eastM) }
            test.runner.start(plan.macro)
            assertEquals("Turning the nose", plan.macro.doing)
            var moved = 0.0
            while (true) {
                val move = test.runner.next(test.drone.state, Sticks()) ?: break
                val isTurning = plan.macro.doing == "Turning the nose"
                test.drone.step(move.command, 50)
                if (isTurning) moved = maxOf(moved, abs(test.drone.run { hypot(northM, eastM) } - start))
                if (!isTurning) assertEquals("$case", 0.0, turnBetween(headingDeg, test.drone.headingDeg), okDeg)
            }
            assertEquals(MacroStatus.Ended(FollowLine, null), test.status)
            assertTrue("$case moved $moved m while turning", moved < 0.3)
            assertEquals(80.0, abs(test.drone.eastM), 0.5)
        }
    }

    @Test
    fun `reaches the next tower at the same angle after crossing`() {
        val line = line(LocalPoint(0.0, -80.0, 28.0), LocalPoint(0.0, 80.0, 28.0))
        // North of the line and looking back at it, as after crossing it with the nose to the north-east.
        hover(30.0, 0.0, 36.0)
        turnTo(225.0)
        follow(line, direction = Direction.FORTH)
        assertEquals("south-east: at the line and ahead", 135.0, drone.headingDeg, 3.0)
        assertEquals(80.0, drone.eastM, 0.5)
        turnTo(170.0)
        follow(line, direction = Direction.BACK)
        assertEquals("almost straight at the line", 190.0, drone.headingDeg, 3.0)
    }

    @Test
    fun `the angle is that of the camera`() {
        hover(30.0, 0.0, 36.0)
        drone.camera.turn(20.0, 0.0, 1000)
        follow(line(LocalPoint(60.0, -80.0, 28.0), LocalPoint(60.0, 80.0, 28.0)), direction = Direction.BACK)
        assertEquals("from 65 to its mirror image", 295.0, drone.headingDeg + drone.camera.yawDeg, 3.0)
    }

    @Test
    fun `stays on its path at full speed, also round corners and up a hill`() {
        val fast = DroneLimits(maxHorizontalMps = 17.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0)
        val values = SettingValues(mapOf("speed" to 17.0, "max-length" to 3000.0))
        val corner = listOf(5.0, 12.0, 22.0, 35.0, 60.0).map { deg ->
            val turn = Math.toRadians(90 - deg)
            listOf(LocalPoint(0.0, 600.0, 28.0), LocalPoint(400 * cos(turn), 600 + 400 * sin(turn), 28.0))
        }
        val hill = listOf(LocalPoint(0.0, 300.0, 28.0), LocalPoint(0.0, 600.0, 178.0), LocalPoint(0.0, 900.0, 28.0))
        for (points in corner + listOf(hill)) for (side in listOf(-1.0, 1.0)) {
            val test = FollowLineTest(fast)
            test.hover(side * 20.0, 0.0, 34.0)
            val line = line(LocalPoint(0.0, 0.0, 28.0), *points.toTypedArray())
            val away = hypot(test.drone.northM, test.drone.heightM - 28.0)
            val closest = test.follow(line, values)
            assertTrue("$points, side $side: $closest of $away", closest > away - 1.2)
            if (points !== hill) assertTrue("${test.topMps}", test.topMps > 16.5)
        }
    }

    @Test
    fun `flies as far as usual, but never farther than the pilot allows`() {
        hover(30.0, 0.0, 36.0)
        val line = line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 900.0, 28.0))
        fun summary(lastM: List<Double>, vararg values: Pair<String, Double>) =
            (FollowLine.plan(Situation(drone.state, line, null, lastM), SettingValues(mapOf(*values))) as MacroPlan.Ready)
                .summary.substringBefore(',')
        val last = listOf(300.0, 300.0, 300.0, 100.0, 104.0, 20.0, 110.0)
        assertEquals("500 m east", summary(emptyList()))
        assertEquals("too few to tell", "500 m east", summary(listOf(100.0, 100.0)))
        assertEquals("the middle one of them all", "110 m east as usual", summary(last))
        assertEquals("a short one does not matter", "102 m east as usual", summary(last, "last-flights" to 4.0))
        assertEquals("65 m east as usual", summary(last, "last-flights" to 2.0))
        assertEquals("the last one", "110 m east as usual", summary(last, "last-flights" to 1.0))
        assertEquals("500 m east", summary(last, "last-flights" to 0.0))
        assertEquals("500 m east", summary(List(3) { 700.0 }))
        assertEquals("80 m east", summary(last, "max-length" to 80.0))
    }

    @Test
    fun `looks at a line to the south from its other side`() {
        hover(30.0, 0.0, 36.0)
        follow(line(LocalPoint(0.0, 0.0, 28.0), LocalPoint(0.0, 80.0, 28.0)), nose("At the line"))
        assertEquals(180.0, drone.headingDeg, 2.0)
        assertEquals(80.0, drone.eastM, 0.5)
    }

    @Test
    fun `stays level without heights`() {
        hover(30.0, 0.0, 36.0)
        val height = drone.heightM
        val line = line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 100.0, 58.0), hasHeights = false)
        val summary = (plan(line) as MacroPlan.Ready).summary
        assertTrue(summary, summary.startsWith("100 m east, ") && summary.endsWith(" m from its side, level"))
        follow(line)
        assertEquals(height, drone.heightM, 0.3)
        assertEquals(100.0, drone.eastM, 0.5)
    }

    @Test
    fun `stops at the longest flight, and at a corner it cannot turn`() {
        hover(30.0, 0.0, 36.0)
        follow(line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 9000.0, 28.0)), SettingValues(mapOf("max-length" to 50.0)))
        assertEquals(50.0, drone.eastM, 0.5)
        follow(line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 100.0, 28.0), LocalPoint(90.0, 20.0, 28.0)))
        assertEquals(100.0, drone.eastM, 0.5)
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
    fun `follows the piece next to it, not one that points at it`() {
        hover(30.0, 0.0, 36.0)
        // The first piece ends 500 m away, but goes straight towards the drone.
        val line = line(
            LocalPoint(30.0, -500.0, 28.0), LocalPoint(30.0, -700.0, 28.0), LocalPoint(60.0, -650.0, 28.0),
            LocalPoint(60.0, 100.0, 28.0),
        )
        follow(line)
        assertEquals(100.0, drone.eastM, 0.5)
    }

    @Test
    fun `uses the pilot's speed`() {
        hover(30.0, 0.0, 36.0)
        val line = line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 100.0, 28.0))
        val before = drone.state.timeMs
        follow(line, SettingValues(mapOf("speed" to 8.0)))
        val fastMs = drone.state.timeMs - before
        turnTo(-45.0)
        val again = drone.state.timeMs
        follow(line, SettingValues(mapOf("speed" to 2.0)))
        val slowMs = drone.state.timeMs - again
        assertTrue("$fastMs $slowMs", fastMs in 12_000..30_000 && slowMs in 50_000..65_000)
    }

    @Test
    fun `says why it cannot start`() {
        val straight = line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 100.0, 28.0))
        fun reason(line: PowerLine?) = (plan(line) as? MacroPlan.NotReady)?.reason ?: "ready"

        assertEquals("Take off first", reason(straight))
        hover(30.0, 0.0, 36.0)
        val north = drone.northM
        assertEquals("ready", reason(straight))
        assertEquals("Select a line on the map first", reason(null))
        assertEquals("The line is too short", reason(line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 0.0, 28.0))))
        val close = line(LocalPoint(north + 4.5, 0.0, 28.0), LocalPoint(north + 4.5, 100.0, 28.0))
        assertEquals("Only 4 m to the side of the line, needs 5", reason(close))
        assertTrue("the pilot allowed it", plan(close, SettingValues(mapOf("min-away" to 0.0))) is MacroPlan.Ready)
        assertEquals("Too far from the line: 171 m", reason(line(LocalPoint(north + 170.5, 0.0, 28.0), LocalPoint(north + 170.5, 100.0, 28.0))))
        assertTrue("beyond the end", reason(line(LocalPoint(60.0, 300.0, 28.0), LocalPoint(60.0, 400.0, 28.0))).startsWith("Too far"))
        assertEquals("The line is too steep", reason(line(LocalPoint(60.0, 0.0, 28.0), LocalPoint(60.0, 20.0, 48.0))))

        repeat(40) { drone.step(MoveCommand(rightMps = 4.0), 50) }
        assertEquals("Stop the drone first", reason(straight))
    }
}
