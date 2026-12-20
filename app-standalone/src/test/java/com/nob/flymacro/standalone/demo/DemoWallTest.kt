package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.DroneLimits
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.MoveCommand
import com.nob.flymacro.core.drone.SimulatedDrone
import com.nob.flymacro.core.drone.Sticks
import com.nob.flymacro.core.macro.FlyWall
import com.nob.flymacro.core.macro.MacroPlan
import com.nob.flymacro.core.macro.MacroRunner
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.core.macro.Situation
import com.nob.flymacro.core.wall.Wall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoWallTest {
    private var wall = DemoWall.madeUp(-38.95, -68.06)
    private val scene = DemoWall.near(wall, -38.95, -68.06) { wall }

    @Test
    fun `the made-up wall can be flown as soon as the drone takes off`() {
        val limits = DroneLimits(maxHorizontalMps = 12.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0)
        val drone = SimulatedDrone(scene.home.latitude, scene.home.longitude, limits).apply { heightLimitM = scene.heightLimitM }
        drone.takeOff()
        repeat(100) { drone.step(MoveCommand.HOVER, 50) }

        var status: MacroStatus = MacroStatus.Idle
        val runner = MacroRunner(limits) { status = it }
        val plan = FlyWall.plan(Situation(drone.state, wall = wall)) as MacroPlan.Ready
        assertEquals("22 passes from A (47 m away), up to 115 m", plan.summary)
        runner.start(plan.macro)
        while (true) drone.step((runner.next(drone.state, Sticks()) ?: break).command, 50)

        assertEquals(MacroStatus.Ended(FlyWall, null), status)
        assertEquals(115.0, drone.heightM, 1.0)
        assertTrue("took ${drone.state.timeMs / 60_000} min", drone.state.timeMs < 25 * 60_000)
    }

    @Test
    fun `the video shows the points as the pilot changes them`() {
        fun postHeights() = scene.marks.filter { it.from.upM == 0.0 }.map { it.to.upM }
        assertEquals(listOf(10.0, 10.0, 10.0), postHeights())
        wall = wall.change("B") { it.copy(heightM = 20.0) }.remove("C")
        assertEquals(listOf(10.0, 20.0), postHeights())
    }

    @Test
    fun `the laser measures the stack, and goes through the points`() {
        val inFront = Point(northM = 25.0, eastM = 70.0, upM = 5.0)
        assertEquals("behind the post of B", 98.0, scene.laserDistance(inFront, 270.0, 0.0)!!, 0.1)
    }

    @Test
    fun `starts next to the pilot's own points`() {
        val faraway = GeoPoint(-38.0, -68.0, 12.0)
        val own = Wall().add(faraway)
        val home = DemoWall.near(own, -38.95, -68.06) { own }.home
        val start = LocalFrame(home.latitude, home.longitude).toLocal(faraway)
        assertEquals(0.0, start.northM, 0.1)
        assertEquals(40.0, start.eastM, 0.1)
    }
}
