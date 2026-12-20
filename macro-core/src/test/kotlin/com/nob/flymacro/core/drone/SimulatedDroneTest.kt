package com.nob.flymacro.core.drone

import com.nob.flymacro.core.drone.SimulatedDrone.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimulatedDroneTest {
    private val limits = DroneLimits(maxHorizontalMps = 10.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0)
    private val drone = SimulatedDrone(homeLatitude = -35.0, homeLongitude = -60.0, limits = limits)

    private fun fly(seconds: Double, command: MoveCommand = MoveCommand.HOVER) {
        repeat((seconds * 10).toInt()) { drone.step(command, 100) }
    }

    private fun takeOff() {
        drone.takeOff()
        fly(5.0)
        assertEquals(Phase.FLYING, drone.phase)
    }

    @Test
    fun `ignores commands on the ground`() {
        fly(5.0, MoveCommand(forwardMps = 5.0, upMps = 2.0))
        assertEquals(Phase.ON_GROUND, drone.phase)
        assertEquals(0.0, drone.heightM, 0.0)
        assertEquals(0.0, drone.distanceHomeM, 0.0)
    }

    @Test
    fun `takes off and hovers just above the ground`() {
        takeOff()
        assertTrue("height ${drone.heightM}", drone.heightM in 1.2..2.5)
        assertEquals(0.0, drone.velocity.upMps, 0.05)
    }

    @Test
    fun `forward follows the nose`() {
        takeOff()
        fly(10.0, MoveCommand(forwardMps = 5.0))
        assertTrue("north ${drone.northM}", drone.northM in 45.0..50.0)
        assertEquals(0.0, drone.eastM, 1e-6)
        assertTrue(drone.state.latitude > -35.0)

        fly(3.0)
        fly(3.0, MoveCommand(yawRateDegPerSec = 30.0))
        fly(5.0)
        assertEquals(90.0, drone.headingDeg, 3.0)
        val northBefore = drone.northM
        fly(10.0, MoveCommand(forwardMps = 5.0))
        assertTrue("east ${drone.eastM}", drone.eastM in 45.0..50.0)
        assertEquals(northBefore, drone.northM, 3.0)
        assertTrue(drone.state.longitude > -60.0)
    }

    @Test
    fun `never goes faster than its limits`() {
        takeOff()
        fly(10.0, MoveCommand(forwardMps = 100.0, upMps = 100.0))
        assertTrue(drone.velocity.forwardMps <= 10.0)
        assertTrue(drone.velocity.upMps <= 4.0)
    }

    @Test
    fun `returns home at the chosen height and lands`() {
        takeOff()
        fly(10.0, MoveCommand(forwardMps = 8.0, rightMps = 3.0))
        drone.returnHeightM = 20.0
        drone.returnHome()

        var highest = 0.0
        repeat(1200) {
            drone.step(MoveCommand.HOVER, 100)
            highest = maxOf(highest, drone.heightM)
        }
        assertEquals(Phase.ON_GROUND, drone.phase)
        assertTrue("distance ${drone.distanceHomeM}", drone.distanceHomeM < 1.0)
        assertTrue("highest $highest", highest in 19.0..22.0)
    }

    @Test
    fun `landing can be cancelled`() {
        takeOff()
        fly(5.0, MoveCommand(upMps = 4.0))
        drone.land()
        fly(1.0)
        drone.cancel()
        fly(3.0)
        assertEquals(Phase.FLYING, drone.phase)
        assertTrue(drone.heightM > 5.0)
    }

    @Test
    fun `tilts the camera to an angle and stays there`() {
        assertEquals(false, drone.camera.tiltTo(-61.0, 100))
        repeat(20) { drone.camera.tiltTo(-61.0, 100) }
        assertEquals(-61.0, drone.camera.pitchDeg, 0.0)
        assertEquals(true, drone.camera.tiltTo(-61.0, 100))

        repeat(30) { drone.camera.tiltTo(80.0, 100) }
        assertEquals("as far as the camera can", 30.0, drone.camera.pitchDeg, 0.0)
        assertEquals(0.0, drone.camera.yawDeg, 0.0)

        assertEquals(false, drone.camera.turnTo(40.0, 100))
        repeat(20) { drone.camera.turnTo(40.0, 100) }
        assertEquals(40.0, drone.state.camera.yawDeg, 0.0)
        assertEquals("its tilt stays", 30.0, drone.state.camera.pitchDeg, 0.0)
    }
}
