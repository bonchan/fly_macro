package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.DroneLimits
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.MoveCommand
import com.nob.flymacro.core.drone.SimulatedDrone
import com.nob.flymacro.core.drone.Sticks
import com.nob.flymacro.core.macro.CrossLine
import com.nob.flymacro.core.macro.MacroRunner
import com.nob.flymacro.core.macro.MacroStatus
import kotlin.math.atan2
import org.junit.Assert.assertEquals
import org.junit.Test

/** Flies the macro over the demo's power line, using what the demo's laser measures. */
class CrossLineInDemoTest {
    private val limits = DroneLimits(maxHorizontalMps = 12.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0)
    private val drone = SimulatedDrone(homeLatitude = -38.95, homeLongitude = -68.06, limits = limits)

    private fun look(): DroneState = drone.state.run {
        val eye = Point(drone.northM, drone.eastM, drone.heightM)
        val laserM = DemoLandscape.laserDistance(eye, headingDeg + camera.yawDeg, camera.pitchDeg)
        copy(camera = camera.copy(laserM = laserM))
    }

    private fun fly(command: MoveCommand, until: () -> Boolean) {
        while (!until()) drone.step(command, 50)
        repeat(100) { drone.step(MoveCommand.HOVER, 50) }
    }

    @Test
    fun `sees the same wire from the other side at the same distance`() {
        drone.takeOff()
        fly(MoveCommand(upMps = 2.0)) { drone.heightM > 38 }
        fly(MoveCommand(forwardMps = 4.0)) { drone.northM > 30 }
        fly(MoveCommand(yawRateDegPerSec = 20.0)) { drone.headingDeg in 38.0..60.0 }

        // The nose points north-east. Turn only the camera, to the middle wire on the tower ahead.
        val pitch = -Math.toDegrees(atan2(drone.heightM - 28.0, 60.0 - drone.northM))
        drone.turnCamera(-drone.headingDeg, pitch - drone.cameraPitchDeg, 1000)
        val before = look()

        var status: MacroStatus = MacroStatus.Idle
        val runner = MacroRunner(limits) { status = it }
        runner.start(CrossLine(CrossLine.plan(before) as CrossLine.Plan.Ready))
        repeat(2000) {
            val move = runner.next(look(), Sticks()) ?: return@repeat
            drone.step(move.command, 50)
            if (move.centreCamera) drone.centreCamera(50)
        }

        assertEquals(MacroStatus.Ended(CrossLine.NAME, null), status)
        val after = look()
        assertEquals(before.camera.laserM!!, after.camera.laserM!!, 0.7)
        assertEquals("the same distance behind the line", 60.0 - (drone.northM - 60.0), northOf(before), 0.7)
        assertEquals(180.0, after.headingDeg, 2.0)
        assertEquals(before.heightM, after.heightM, 0.2)
    }

    private fun northOf(state: DroneState) = (state.latitude + 38.95) * 111_320.0
}
