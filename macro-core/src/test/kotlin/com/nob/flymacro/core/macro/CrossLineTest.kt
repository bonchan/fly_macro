package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.CameraState
import com.nob.flymacro.core.drone.DroneLimits
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.MoveCommand
import com.nob.flymacro.core.drone.SimulatedDrone
import com.nob.flymacro.core.drone.Sticks
import com.nob.flymacro.core.macro.CrossLine.Plan
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossLineTest {
    private val limits = DroneLimits(maxHorizontalMps = 12.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0)
    private val drone = SimulatedDrone(homeLatitude = -38.95, homeLongitude = -68.06, limits = limits)
    private var status: MacroStatus = MacroStatus.Idle
    private val runner = MacroRunner(limits) { status = it }
    private val seen = mutableListOf<String>()

    private fun fly(seconds: Double, command: MoveCommand = MoveCommand.HOVER) {
        repeat((seconds * 20).toInt()) { drone.step(command, 50) }
    }

    /** Hovers at [heightM], at home, with the nose towards [headingDeg]. */
    private fun hover(heightM: Double, headingDeg: Double = 0.0) {
        drone.takeOff()
        fly(3.0)
        while (drone.heightM < heightM - 1) drone.step(MoveCommand(upMps = 2.0), 50)
        while (abs(drone.headingDeg - headingDeg) > 1) drone.step(MoveCommand(yawRateDegPerSec = 20.0), 50)
        fly(5.0)
    }

    /** Points the camera at a wire [northM] north of home and [wireHeightM] high, and returns the laser distance. */
    private fun aimAt(northM: Double, wireHeightM: Double): Double {
        val away = northM - drone.northM
        val below = drone.heightM - wireHeightM
        val yaw = (0.0 - drone.headingDeg + 180).mod(360.0) - 180
        val pitch = -Math.toDegrees(atan2(below, away))
        drone.turnCamera(yaw - drone.cameraYawDeg, pitch - drone.cameraPitchDeg, 1000)
        return hypot(away, below)
    }

    private fun planWith(laserM: Double?): Plan = CrossLine.plan(drone.state.run { copy(camera = camera.copy(laserM = laserM)) })

    private fun run(sticks: Sticks = Sticks(), untilMs: Long = 120_000) {
        val end = drone.state.timeMs + untilMs
        while (drone.state.timeMs < end) {
            val move = runner.next(drone.state, sticks) ?: break
            (status as? MacroStatus.Running)?.doing?.substringBefore(',')?.let { if (seen.lastOrNull() != it) seen += it }
            drone.step(move.command, 50)
            if (move.centreCamera) drone.centreCamera(50)
        }
    }

    @Test
    fun `ends as far behind the line as it started, looking back at it`() {
        hover(40.0)
        val heightM = drone.heightM
        val laserM = aimAt(northM = 25.0, wireHeightM = 28.0)
        val plan = planWith(laserM) as Plan.Ready
        assertEquals(50.0, plan.forwardM, 0.2)
        assertEquals(heightM - 28.0, plan.aboveM, 0.01)

        runner.start(CrossLine(plan))
        run()

        assertEquals(MacroStatus.Ended("Cross + 180", null), status)
        assertEquals(50.0, drone.northM, 0.5)
        assertEquals(0.0, drone.eastM, 0.5)
        assertEquals(heightM, drone.heightM, 0.2)
        assertEquals(180.0, drone.headingDeg, 2.0)
        assertEquals("sees the wire at the same distance", laserM, hypot(drone.northM - 25.0, drone.heightM - 28.0), 0.5)
        assertEquals(listOf("Lining up with the camera", "Crossing", "Turning 180°"), seen)
    }

    @Test
    fun `crosses where the camera looks, not where the nose points`() {
        for (headingDeg in listOf(60.0, 200.0, 300.0)) {
            val test = CrossLineTest()
            test.hover(40.0, headingDeg)
            val start = test.drone.northM
            val laserM = test.aimAt(northM = 20.0, wireHeightM = 28.0)
            val plan = test.planWith(laserM) as Plan.Ready
            test.runner.start(CrossLine(plan))
            test.run()

            assertEquals(MacroStatus.Ended("Cross + 180", null), test.status)
            assertEquals("nose at $headingDeg", start + plan.forwardM, test.drone.northM, 0.5)
            assertEquals("nose at $headingDeg", 0.0, test.drone.eastM, 0.5)
            assertEquals("nose at $headingDeg", 180.0, test.drone.headingDeg, 2.0)
            assertEquals("camera is centred", 0.0, test.drone.cameraYawDeg, 1.5)
        }
    }

    @Test
    fun `never comes lower or goes much too far on the way`() {
        hover(40.0)
        val heightM = drone.heightM
        val plan = planWith(aimAt(northM = 12.0, wireHeightM = 28.0)) as Plan.Ready
        runner.start(CrossLine(plan))
        while (true) {
            val move = runner.next(drone.state, Sticks()) ?: break
            drone.step(move.command, 50)
            if (move.centreCamera) drone.centreCamera(50)
            assertTrue("height ${drone.heightM}", drone.heightM > heightM - 0.3)
            assertTrue("north ${drone.northM}", drone.northM < plan.forwardM + 1.0)
            assertTrue("speed ${drone.velocity.forwardMps}", drone.velocity.forwardMps <= 4.01)
        }
        assertEquals(MacroStatus.Ended("Cross + 180", null), status)
    }

    @Test
    fun `starts well while the drone is still moving`() {
        hover(40.0)
        fly(3.0, MoveCommand(forwardMps = 3.0, rightMps = 4.0))
        val start = drone.northM
        val plan = planWith(aimAt(northM = start + 25.0, wireHeightM = 28.0)) as Plan.Ready
        runner.start(CrossLine(plan))
        run()
        assertEquals(MacroStatus.Ended("Cross + 180", null), status)
        assertEquals(start + 50.0, drone.northM, 0.6)
    }

    @Test
    fun `a stick gives control back at once`() {
        hover(40.0)
        runner.start(CrossLine(planWith(aimAt(25.0, 28.0)) as Plan.Ready))
        run(untilMs = 5_000)
        assertTrue(status is MacroStatus.Running)
        run(Sticks(leftHorizontal = 0.05), untilMs = 1_000)
        assertTrue("noise does not count", status is MacroStatus.Running)

        assertNull(runner.next(drone.state, Sticks(rightVertical = -0.2)))
        assertEquals(MacroStatus.Ended("Cross + 180", "you moved a stick"), status)
        assertNull("stays stopped", runner.next(drone.state, Sticks()))
    }

    @Test
    fun `stops when the drone returns home, loses height, drifts or gets nowhere`() {
        hover(40.0)
        val plan = planWith(aimAt(25.0, 28.0)) as Plan.Ready
        fun problemAfter(change: (DroneState) -> DroneState): String? {
            runner.start(CrossLine(plan))
            var state = plan.start
            repeat(2000) {
                // Lines up at once, then never moves.
                state = state.copy(timeMs = state.timeMs + 50)
                runner.next(change(state), Sticks()) ?: return (status as MacroStatus.Ended).problem
            }
            return "still running"
        }
        assertEquals("the drone is landing or returning home", problemAfter { it.copy(acceptsCommands = false) })
        assertEquals("the drone lost height", problemAfter { it.copy(heightM = it.heightM - 2) })
        assertEquals("it took too long", problemAfter { it })
        assertEquals("it took too long", problemAfter { it.copy(camera = it.camera.copy(yawDeg = 30.0)) })
        assertEquals("the drone drifted off its path", problemAfter {
            if (it.timeMs - plan.start.timeMs < 3_000) it else it.copy(longitude = it.longitude + 0.0001)
        })
    }

    @Test
    fun `says why it cannot start`() {
        fun reason(pitchDeg: Double, laserM: Double?, flying: Boolean = true): String {
            val state = DroneState(0, -38.95, -68.06, 40.0, 0.0, flying, CameraState(0.0, pitchDeg, laserM))
            return (CrossLine.plan(state) as? Plan.NotReady)?.reason ?: "ready"
        }
        assertEquals("ready", reason(-30.0, 20.0))
        assertEquals("Take off first", reason(-30.0, 20.0, flying = false))
        assertEquals("No laser distance", reason(-30.0, null))
        assertEquals("No laser distance", reason(-30.0, Double.NaN))
        assertEquals("the line is level with the drone", "Look down at the line", reason(0.0, 20.0))
        assertEquals("the line is above the drone", "Look down at the line", reason(10.0, 20.0))
        assertEquals("Only 3 m above, needs 5", reason(-10.0, 20.0))
        assertEquals("Already over it", reason(-89.0, 20.0))
        assertEquals("Too far: 139 m, limit 100", reason(-30.0, 80.0))
    }
}
