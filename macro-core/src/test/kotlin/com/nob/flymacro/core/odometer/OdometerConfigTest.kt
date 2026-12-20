package com.nob.flymacro.core.odometer

import com.nob.flymacro.core.drone.CameraState
import org.junit.Assert.assertEquals
import org.junit.Test

class OdometerConfigTest {
    private val own = OdometerConfig(
        left = CameraState(pitchDeg = -44.6, yawDeg = -1.2, laserM = 61.3),
        right = CameraState(pitchDeg = -28.0, yawDeg = 57.5, laserM = null),
    )

    @Test
    fun `starts with the angles and distances the user asked for`() {
        val start = OdometerConfig.of(null)
        assertEquals(CameraState(pitchDeg = -45.0, yawDeg = 0.0, laserM = 60.0), start.left)
        assertEquals(CameraState(pitchDeg = -45.0, yawDeg = 40.0, laserM = 90.0), start.right)
    }

    @Test
    fun `reads what it saved, also without a laser distance`() {
        assertEquals(own, OdometerConfig.of(own.toText()))
        assertEquals("the app saved this", own, OdometerConfig.of("-44.6 -1.2 61.3;-28.0 57.5 -"))
    }

    @Test
    fun `starts again if it cannot read what was saved`() {
        for (text in listOf("", "-45.0 0.0 60.0", "-45.0 0.0 60.0;-45.0 x 90.0", "-45.0 0.0 60.0;-45.0 40.0", "NaN 0.0 60.0;-45.0 40.0 90.0")) {
            assertEquals(text, OdometerConfig.DEFAULT, OdometerConfig.of(text))
        }
    }
}
