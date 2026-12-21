package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.DroneLimits
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.MoveCommand
import com.nob.flymacro.core.drone.SimulatedDrone
import com.nob.flymacro.core.drone.Sticks
import com.nob.flymacro.core.macro.CrossLine
import com.nob.flymacro.core.macro.FollowLine
import com.nob.flymacro.core.macro.MacroPlan
import com.nob.flymacro.core.macro.MacroRunner
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.core.macro.MacroType
import com.nob.flymacro.core.macro.Situation
import kotlin.math.atan2
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Test

/** Flies the macros at the demo's power line, using what the demo's laser measures. */
class MacrosInDemoTest {
    private val limits = DroneLimits(maxHorizontalMps = 12.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0)
    private val drone = SimulatedDrone(homeLatitude = -38.95, homeLongitude = -68.06, limits = limits)
    private val landscape = DemoLandscape.madeUp(-38.95, -68.06)
    private val line = landscape.madeUpFile!!.lines.single()

    private fun look(): DroneState = drone.state.run {
        val eye = Point(drone.northM, drone.eastM, drone.heightM)
        val laserM = landscape.laserDistance(eye, headingDeg + camera.yawDeg, camera.pitchDeg)
        copy(camera = camera.copy(laserM = laserM))
    }

    private fun fly(command: MoveCommand, until: () -> Boolean) {
        while (!until()) drone.step(command, 50)
        repeat(100) { drone.step(MoveCommand.HOVER, 50) }
    }

    private fun aimAt(point: Point) {
        val north = point.northM - drone.northM
        val east = point.eastM - drone.eastM
        val yaw = (Math.toDegrees(atan2(east, north)) - drone.headingDeg + 180).mod(360.0) - 180
        val pitch = -Math.toDegrees(atan2(drone.heightM - point.upM, hypot(north, east)))
        drone.camera.turn(yaw - drone.camera.yawDeg, pitch - drone.camera.pitchDeg, 1000)
    }

    private fun run(type: MacroType) {
        var status: MacroStatus = MacroStatus.Idle
        val runner = MacroRunner(limits) { status = it }
        runner.start((type.plan(Situation(look(), line)) as MacroPlan.Ready).macro)
        while (true) {
            val move = runner.next(look(), Sticks()) ?: break
            drone.step(move.command, 50)
            if (move.centreCamera) drone.camera.turnTo(0.0, 50)
        }
        assertEquals(MacroStatus.Ended(type, null), status)
    }

    /** Near the tower north of home, with the nose to the north-east. */
    private fun hoverByTheTower() {
        drone.takeOff()
        fly(MoveCommand(upMps = 2.0)) { drone.heightM > 38 }
        fly(MoveCommand(forwardMps = 4.0)) { drone.northM > 30 }
        fly(MoveCommand(yawRateDegPerSec = 20.0)) { drone.headingDeg in 38.0..60.0 }
    }

    @Test
    fun `crossing shows the same wire from the other side at the same distance`() {
        hoverByTheTower()
        aimAt(Point(northM = 60.0, eastM = 0.0, upM = 15.0))
        val before = look()
        val toLineM = 60.0 - drone.northM

        run(CrossLine)

        val after = look()
        assertEquals(before.camera.laserM!!, after.camera.laserM!!, 0.7)
        assertEquals("as far behind the line", toLineM, drone.northM - 60.0, 0.7)
        assertEquals(180.0, after.headingDeg, 2.0)
        assertEquals(before.heightM, after.heightM, 0.2)
    }

    @Test
    fun `following passes the towers at the same distance`() {
        hoverByTheTower()
        val before = look()
        val toLineM = 60.0 - drone.northM

        run(FollowLine)

        assertEquals("the nose leans east, to the last tower", 480.0, drone.eastM, 1.0)
        assertEquals(toLineM, 60.0 - drone.northM, 1.5)
        assertEquals(before.heightM, drone.heightM, 1.5)
        assertEquals("still looks at the line, and ahead", before.headingDeg, drone.headingDeg, 2.0)
    }
}
