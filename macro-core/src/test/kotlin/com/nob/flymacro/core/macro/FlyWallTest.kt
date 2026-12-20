package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneLimits
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.drone.MoveCommand
import com.nob.flymacro.core.drone.SimulatedDrone
import com.nob.flymacro.core.drone.Sticks
import com.nob.flymacro.core.wall.Wall
import com.nob.flymacro.core.wall.WallPlace
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlyWallTest {
    private val limits = DroneLimits(maxHorizontalMps = 12.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0)
    private val drone = SimulatedDrone(homeLatitude = -38.95, homeLongitude = -68.06, limits = limits)
    private val frame = LocalFrame(-38.95, -68.06)
    private var status: MacroStatus = MacroStatus.Idle
    private val runner = MacroRunner(limits) { status = it }

    /** A wall that runs north, east of home, with a corner of some 37 degrees at B, and the wind from the west. */
    private var wall = wallThrough(LocalPoint(0.0, 40.0, 10.0), LocalPoint(60.0, 50.0, 14.0), LocalPoint(120.0, 20.0, 10.0))

    /** Every place the drone went, and what it was doing there. */
    private val trail = mutableListOf<Pair<LocalPoint, String>>()

    private fun wallThrough(vararg places: LocalPoint): Wall =
        places.fold(Wall()) { wall, place -> wall.add(frame.toGeo(place)) }.withWindFrom(270.0)

    private val here get() = LocalPoint(drone.northM, drone.eastM, drone.heightM)

    /** Hovers there, looking wherever the nose ended up. */
    private fun hoverAt(northM: Double, eastM: Double, heightM: Double) {
        if (drone.phase == SimulatedDrone.Phase.ON_GROUND) {
            drone.takeOff()
            repeat(100) { drone.step(MoveCommand.HOVER, 50) }
        }
        val goal = LocalPoint(northM, eastM, heightM)
        while (here.distanceTo(goal) > 0.1) {
            val command = steer(
                drone.state, 0.0, drone.headingDeg,
                aheadMps = approachSpeed(abs(northM - drone.northM), 8.0) * if (northM > drone.northM) 1 else -1,
                rightMps = approachSpeed(abs(eastM - drone.eastM), 8.0) * if (eastM > drone.eastM) 1 else -1,
                upMps = approachSpeed(abs(heightM - drone.heightM), 3.0) * if (heightM > drone.heightM) 1 else -1,
            )
            drone.step(command, 50)
        }
        repeat(60) { drone.step(MoveCommand.HOVER, 50) }
    }

    private fun values(riseM: Double = 5.0, highestM: Double = 0.0, speedMps: Double = 4.0) =
        SettingValues(mapOf("rise" to riseM, "highest" to highestM, "speed" to speedMps))

    private fun plan(type: MacroType, values: SettingValues): MacroPlan =
        type.plan(Situation(drone.state, wall = wall, wallValues = values), values)

    private fun ready(type: MacroType, values: SettingValues) = when (val plan = plan(type, values)) {
        is MacroPlan.Ready -> plan
        is MacroPlan.NotReady -> throw AssertionError(plan.reason)
    }

    private fun reason(type: MacroType, values: SettingValues = values()) = (plan(type, values) as? MacroPlan.NotReady)?.reason

    /** Flies until it ends or [until], keeping the place as the app does. */
    private fun fly(macro: Macro, until: (WallFlight) -> Boolean = { false }): WallFlight {
        runner.start(macro)
        macro as WallFlight
        while (!until(macro)) {
            val move = runner.next(drone.state, Sticks()) ?: break
            trail += here to macro.doing
            drone.step(move.command, 50)
            macro.place?.let { wall = wall.copy(place = it) }
            if (drone.state.timeMs > 3_600_000) throw AssertionError("still flying: ${macro.doing}")
        }
        if (macro.isOver) wall = wall.copy(place = null)
        return macro
    }

    private fun stop() {
        runner.stop("you pressed stop")
        repeat(100) { drone.step(MoveCommand.HOVER, 50) }
    }

    private fun assertWentThrough(vararg places: LocalPoint) {
        var from = 0
        for (place in places) {
            val i = (from..trail.lastIndex).firstOrNull { trail[it].first.distanceTo(place) < 1.0 }
            assertTrue("did not go through $place in its turn", i != null)
            from = i!!
        }
    }

    private fun assertEndedAt(northM: Double, eastM: Double, heightM: Double) {
        val goal = LocalPoint(northM, eastM, heightM)
        assertTrue("$here is not $goal", here.distanceTo(goal) < 1.0)
    }

    @Test
    fun `flies forth and back, higher each time, with the nose into the wind`() {
        hoverAt(0.0, 0.0, 20.0)
        val plan = ready(FlyWall, values(riseM = 5.0, highestM = 25.0))
        assertEquals("3 passes from A (40 m away), up to 24 m", plan.summary)
        runner.start(plan.macro)
        while (true) {
            val move = runner.next(drone.state, Sticks()) ?: break
            trail += here to (plan.macro as WallFlight).doing
            drone.step(move.command, 50)
            if ("Turning" !in trail.last().second && drone.eastM > 2) {
                assertEquals("the nose", 270.0, drone.headingDeg, 5.0)
            }
            assertTrue("speed ${drone.state.speedMps}", drone.state.speedMps < 4.2)
        }

        assertEquals(MacroStatus.Ended(FlyWall, null), status)
        assertWentThrough(
            LocalPoint(0.0, 40.0, 20.0), LocalPoint(0.0, 40.0, 10.0), LocalPoint(60.0, 50.0, 14.0), LocalPoint(120.0, 20.0, 10.0),
            LocalPoint(120.0, 20.0, 15.0), LocalPoint(60.0, 50.0, 19.0), LocalPoint(0.0, 40.0, 15.0),
            LocalPoint(0.0, 40.0, 20.0), LocalPoint(60.0, 50.0, 24.0), LocalPoint(120.0, 20.0, 20.0),
        )
        assertEndedAt(120.0, 20.0, 20.0)
        assertEquals(
            listOf(
                "Turning the nose into the wind", "Going to A, _ to go", "Going to A, _ to descend",
                "Pass 1 to B, _ to go", "Pass 1 to C, _ to go", "Pass 2 to C, _ to climb",
                "Pass 2 to B, _ to go", "Pass 2 to A, _ to go", "Pass 3 to A, _ to climb",
                "Pass 3 to B, _ to go", "Pass 3 to C, _ to go",
            ),
            trail.map { it.second.replace(Regex("\\d+ m"), "_") }.distinct(),
        )
    }

    @Test
    fun `does not stop at a gentle corner, and flies straight`() {
        wall = wallThrough(LocalPoint(0.0, 40.0, 10.0), LocalPoint(60.0, 50.0, 10.0), LocalPoint(120.0, 40.0, 10.0))
        hoverAt(0.0, 38.0, 10.0)
        runner.start(ready(FlyWall, values(riseM = 0.0, speedMps = 6.0)).macro)
        val legs = listOf(
            Straight(LocalPoint(0.0, 40.0, 10.0), LocalPoint(60.0, 50.0, 10.0)),
            Straight(LocalPoint(60.0, 50.0, 10.0), LocalPoint(120.0, 40.0, 10.0)),
        )
        var slowest = Double.POSITIVE_INFINITY
        while (true) {
            val move = runner.next(drone.state, Sticks()) ?: break
            drone.step(move.command, 50)
            if (drone.northM in 20.0..100.0) {
                slowest = minOf(slowest, drone.state.speedMps)
                assertTrue("off the wall at $here", legs.minOf { it.distanceM(here) } < 1.0)
            }
        }
        assertEquals(MacroStatus.Ended(FlyWall, null), status)
        assertTrue("slowed down to $slowest", slowest > 3.0)
    }

    @Test
    fun `climbs before it moves, and descends at the end`() {
        hoverAt(0.0, 0.0, 5.0)
        fly(ready(FlyWall, values(riseM = 0.0)).macro)
        for ((place, _) in trail.filter { it.first.eastM in 2.0..38.0 && it.first.northM < 5 }) {
            assertTrue("moves at ${place.upM}", place.upM > 9.0)
        }
        trail.clear()
        hoverAt(0.0, 0.0, 30.0)
        fly(ready(FlyWall, values(riseM = 0.0)).macro)
        for ((place, _) in trail.filter { it.first.eastM in 2.0..38.0 && it.first.northM < 5 }) {
            assertTrue("moves at ${place.upM}", place.upM > 29.0)
        }
    }

    @Test
    fun `comes back down from where it is, to the points and no lower`() {
        hoverAt(115.0, 22.0, 32.0)
        val plan = ready(FlyWall, values(riseM = -8.0))
        assertEquals("C is closer", "4 passes from C (5 m away), down to 10 m", plan.summary)
        fly(plan.macro)

        assertEquals(MacroStatus.Ended(FlyWall, null), status)
        assertWentThrough(
            LocalPoint(120.0, 20.0, 32.0), LocalPoint(60.0, 50.0, 36.0), LocalPoint(0.0, 40.0, 32.0),
            LocalPoint(0.0, 40.0, 24.0), LocalPoint(120.0, 20.0, 24.0), LocalPoint(120.0, 20.0, 16.0),
            LocalPoint(0.0, 40.0, 16.0), LocalPoint(0.0, 40.0, 10.0), LocalPoint(60.0, 50.0, 14.0),
        )
        assertEndedAt(120.0, 20.0, 10.0)
        assertTrue("never lower than the points", trail.all { it.first.upM > 9.5 })

        assertEquals("Climb first: with a negative rise it goes down to the points", reason(FlyWall, values(riseM = -8.0)))
    }

    @Test
    fun `going down respects the highest too`() {
        hoverAt(0.0, 40.0, 50.0)
        val plan = ready(FlyWall, values(riseM = -10.0, highestM = 34.0))
        assertEquals("3 passes from A, down to 10 m", plan.summary)
        fly(plan.macro)
        assertWentThrough(LocalPoint(0.0, 40.0, 50.0), LocalPoint(0.0, 40.0, 30.0), LocalPoint(60.0, 50.0, 34.0))
    }

    @Test
    fun `stops when the drone does not climb any more`() {
        // The drone does not tell its limit.
        hoverAt(0.0, 40.0, 10.0)
        val plan = ready(FlyWall, values(riseM = 5.0))
        assertEquals("from A, 5 m higher each pass, with no end", plan.summary)
        drone.heightLimitM = 22.0
        val macro = fly(plan.macro)

        assertEquals(MacroStatus.Ended(FlyWall, "the drone cannot climb any more"), status)
        assertTrue("there is nothing to continue", macro.isOver)
        assertNull(wall.place)
        assertEquals(22.0, drone.heightM, 0.1)
    }

    @Test
    fun `stays below the limit that the drone tells`() {
        hoverAt(0.0, 40.0, 10.0)
        drone.heightLimitM = 25.0
        val plan = ready(FlyWall, values(riseM = 5.0))
        assertEquals("3 passes from A, up to 24 m", plan.summary)
        fly(plan.macro)
        assertEquals(MacroStatus.Ended(FlyWall, null), status)
        drone.heightLimitM = 12.0
        assertEquals("Pass 1 goes up to 14 m, and the limit is 11 m", reason(FlyWall))
    }

    @Test
    fun `skips the points that are off`() {
        wall = wall.change("B") { it.copy(isOn = false) }
        hoverAt(0.0, 40.0, 10.0)
        fly(ready(FlyWall, values(riseM = 0.0)).macro)
        assertEndedAt(120.0, 20.0, 10.0)
        assertTrue(trail.none { it.first.eastM > 41.0 })
    }

    @Test
    fun `goes on from where it stopped`() {
        hoverAt(0.0, 40.0, 10.0)
        fly(ready(FlyWall, values(highestM = 25.0)).macro) { it.place?.pass == 2 && drone.northM < 100 }
        stop()
        // As if the app had closed.
        wall = Wall.of(wall.toText())
        assertEquals(WallPlace(2, 5.0, isForth = false, next = "B"), wall.place)

        val plan = ready(ContinueWall, values(highestM = 25.0))
        assertEquals("pass 2, on to B at 19 m", plan.summary)
        trail.clear()
        fly(plan.macro)
        assertEquals(MacroStatus.Ended(ContinueWall, null), status)
        assertTrue("does not go back", trail.take(200).all { it.first.northM < 102 })
        assertWentThrough(LocalPoint(60.0, 50.0, 19.0), LocalPoint(0.0, 40.0, 15.0), LocalPoint(0.0, 40.0, 20.0))
        assertEndedAt(120.0, 20.0, 20.0)
        assertEquals("There is no wall to continue", reason(ContinueWall))
    }

    @Test
    fun `goes back to the last point if the drone moved away`() {
        hoverAt(0.0, 40.0, 10.0)
        fly(ready(FlyWall, values(highestM = 25.0)).macro) { it.place?.pass == 2 && drone.northM < 30 }
        stop()
        assertEquals(WallPlace(2, 5.0, isForth = false, next = "A"), wall.place)
        hoverAt(0.0, 0.0, 10.0)

        val plan = ready(ContinueWall, values(highestM = 25.0))
        assertEquals("pass 2 from B (78 m away), at 19 m", plan.summary)
        trail.clear()
        fly(plan.macro)
        assertWentThrough(
            LocalPoint(0.0, 0.0, 19.0), LocalPoint(60.0, 50.0, 19.0), LocalPoint(0.0, 40.0, 15.0),
            LocalPoint(0.0, 40.0, 20.0), LocalPoint(120.0, 20.0, 20.0),
        )
        assertEquals(MacroStatus.Ended(ContinueWall, null), status)
    }

    @Test
    fun `can stop to come back down`() {
        hoverAt(0.0, 40.0, 10.0)
        fly(ready(FlyWall, values()).macro) { it.place?.pass == 4 && drone.northM < 100 }
        stop()
        fly(ready(ContinueWall, values(riseM = -10.0)).macro)
        assertEquals(MacroStatus.Ended(ContinueWall, null), status)
        assertWentThrough(
            LocalPoint(0.0, 40.0, 25.0), LocalPoint(0.0, 40.0, 15.0), LocalPoint(120.0, 20.0, 15.0), LocalPoint(120.0, 20.0, 10.0),
        )
        assertEndedAt(0.0, 40.0, 10.0)
    }

    @Test
    fun `starting again and stopping at once does not lose the place`() {
        hoverAt(0.0, 40.0, 10.0)
        fly(ready(FlyWall, values()).macro) { it.place?.pass == 2 && drone.northM < 100 }
        stop()
        val place = wall.place!!
        val start = drone.state.timeMs
        fly(ready(FlyWall, values()).macro) { drone.state.timeMs > start + 3000 }
        stop()
        assertEquals(place, wall.place)
    }

    @Test
    fun `a stick stops it, and it can go on`() {
        hoverAt(0.0, 40.0, 10.0)
        fly(ready(FlyWall, values()).macro) { it.place?.next == "C" }
        assertNull(runner.next(drone.state, Sticks(rightVertical = 0.5)))
        assertEquals(MacroStatus.Ended(FlyWall, "you moved a stick"), status)
        assertEquals("C", wall.place?.next)
        repeat(100) { drone.step(MoveCommand.HOVER, 50) }
        assertNull(reason(ContinueWall))
    }

    @Test
    fun `turns when the pilot changes the wind on the way, also at full speed`() {
        wall = wallThrough(LocalPoint(0.0, 40.0, 10.0), LocalPoint(300.0, 40.0, 10.0))
        hoverAt(0.0, 40.0, 10.0)
        val macro = ready(FlyWall, values(riseM = 0.0, speedMps = 12.0)).macro
        fly(macro) { drone.northM > 120 }
        (macro as WallFlight).windFromDeg = 180.0
        fly(macro) { drone.northM > 200 }
        assertEquals(180.0, drone.headingDeg, 3.0)
        assertTrue(trail.any { it.first.northM in 120.0..200.0 && "Turning" in it.second })
        fly(macro)
        assertEquals(MacroStatus.Ended(FlyWall, null), status)
        assertEndedAt(300.0, 40.0, 10.0)
        assertTrue("stays on the wall", trail.all { abs(it.first.eastM - 40.0) < 1.5 })
    }

    @Test
    fun `goes to a point at the height it was set`() {
        hoverAt(120.0, 20.0, 30.0)
        wall = wall.change("A") { it.copy(isOn = false) }.copy(selectedName = "A", place = WallPlace(5, 20.0, true, "B"))
        val plan = ready(GoToPoint, SettingValues())
        assertEquals("A at 10 m, 122 m away. Look out for obstacles", plan.summary)
        fly(plan.macro)
        assertEquals(MacroStatus.Ended(GoToPoint, null), status)
        assertEndedAt(0.0, 40.0, 10.0)
        assertEquals(270.0, drone.headingDeg, 3.0)
        assertTrue("descends at the end", trail.filter { it.first.northM > 3 }.all { it.first.upM > 29 })
        assertEquals("the wall can still go on", 5, wall.place?.pass)
        assertEquals("Already at A", reason(GoToPoint))
    }

    @Test
    fun `without wind, going to a point keeps the nose as it is`() {
        hoverAt(0.0, 0.0, 10.0)
        drone.step(MoveCommand(yawRateDegPerSec = 30.0), 2000)
        repeat(60) { drone.step(MoveCommand.HOVER, 50) }
        val headingDeg = drone.headingDeg
        wall = wall.copy(windFromDeg = null, selectedName = "B")
        fly(ready(GoToPoint, SettingValues()).macro)
        assertEndedAt(60.0, 50.0, 14.0)
        assertEquals(headingDeg, drone.headingDeg, 2.0)
    }

    @Test
    fun `stops if something holds the drone or pushes it away`() {
        hoverAt(0.0, 40.0, 10.0)
        fun problemAfter(change: (GeoPoint, Long) -> GeoPoint): String? {
            runner.start(ready(FlyWall, values()).macro)
            val start = drone.state
            var state = start.copy(headingDeg = 270.0)
            repeat(2000) {
                state = state.copy(timeMs = state.timeMs + 50)
                val place = change(start.position, state.timeMs - start.timeMs)
                val now = state.copy(latitude = place.latitude, longitude = place.longitude, heightM = place.heightM)
                runner.next(now, Sticks()) ?: return (status as MacroStatus.Ended).problem
            }
            return "still flying"
        }
        assertEquals("the drone does not get any closer", problemAfter { place, _ -> place })
        assertEquals(
            "the drone drifted off its path",
            problemAfter { place, ms -> if (ms < 2000) place else place.copy(longitude = place.longitude - 0.00005) },
        )
        assertEquals(
            "the drone could not keep its height",
            problemAfter { place, ms -> if (ms < 2000) place else place.copy(heightM = place.heightM - 4) },
        )
    }

    @Test
    fun `says why it cannot start`() {
        assertEquals("Take off first", reason(FlyWall))
        assertEquals("Take off first", reason(GoToPoint))
        hoverAt(0.0, 0.0, 10.0)
        val full = wall
        wall = full.change("A") { it.copy(isOn = false) }.change("B") { it.copy(isOn = false) }
        assertEquals("Set at least 2 points first", reason(FlyWall))
        wall = full.copy(windFromDeg = null)
        assertEquals("Set the wind first", reason(FlyWall))
        wall = full.copy(selectedName = null)
        assertEquals("Select a point first", reason(GoToPoint))
        assertEquals("There is no wall to continue", reason(ContinueWall))
        assertEquals("Pass 1 goes up to 14 m, and the limit is 10 m", reason(FlyWall, values(highestM = 10.0)))
        wall = wallThrough(LocalPoint(1500.0, 0.0, 10.0), LocalPoint(1600.0, 0.0, 10.0))
        assertEquals("A is 1500 m away. Fly closer first", reason(FlyWall))
        assertEquals("B is 1600 m away. Fly closer first", reason(GoToPoint))
    }
}
