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
    fun `DJI taking control back stops the macro`() {
        assertEquals("paused", whyStopOnRealDrone(connected = true, simulatorOn = true, lostControl = "paused"))
    }
}
