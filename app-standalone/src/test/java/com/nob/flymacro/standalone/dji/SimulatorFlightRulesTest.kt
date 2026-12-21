package com.nob.flymacro.standalone.dji

import com.nob.flymacro.core.drone.MoveCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SimulatorFlightRulesTest {
    @Test
    fun `forward is roll and right is pitch, with DJI's names`() {
        val command = MoveCommand(forwardMps = 2.0, rightMps = -1.0, upMps = 0.5, yawRateDegPerSec = 30.0)
        assertEquals(DjiVelocity(roll = 2.0, pitch = -1.0, throttle = 0.5, yaw = 30.0), command.toDjiVelocity())
    }

    @Test
    fun `hovering sends nothing but zeros`() {
        assertEquals(DjiVelocity(0.0, 0.0, 0.0, 0.0), MoveCommand.HOVER.toDjiVelocity())
    }

    @Test
    fun `a macro goes on only with the drone connected, in the simulator, and with control`() {
        assertNull(whyStopOnRealDrone(connected = true, simulatorOn = true, lostControl = null))
    }

    @Test
    fun `a real drone outside the simulator never flies a macro`() {
        assertEquals(
            "DJI's simulator is off, and macros only fly a real drone in it",
            whyStopOnRealDrone(connected = true, simulatorOn = false, lostControl = null),
        )
    }

    @Test
    fun `a lost drone comes first, because nothing else can be known then`() {
        assertEquals("the drone disconnected", whyStopOnRealDrone(connected = false, simulatorOn = false, lostControl = "x"))
    }

    @Test
    fun `the simulated laser looks at flat ground at the take-off height`() {
        assertEquals(20.0, laserInSimulator(heightM = 10.0, pitchDeg = -30.0)!!, 1e-9)
        assertEquals(10.0, laserInSimulator(heightM = 10.0, pitchDeg = -90.0)!!, 1e-9)
    }

    @Test
    fun `the simulated laser measures nothing level, up, on the ground or too far`() {
        assertNull(laserInSimulator(heightM = 10.0, pitchDeg = 0.0))
        assertNull(laserInSimulator(heightM = 10.0, pitchDeg = 20.0))
        assertNull(laserInSimulator(heightM = 0.0, pitchDeg = -45.0))
        assertNull(laserInSimulator(heightM = 1.0, pitchDeg = -90.0))
        assertNull(laserInSimulator(heightM = 100.0, pitchDeg = -2.0))
    }

    @Test
    fun `DJI taking control back stops the macro`() {
        assertEquals("paused", whyStopOnRealDrone(connected = true, simulatorOn = true, lostControl = "paused"))
    }
}
