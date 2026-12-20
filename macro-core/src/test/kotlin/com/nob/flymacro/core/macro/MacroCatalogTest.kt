package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.CameraState
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.LocalFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MacroCatalogTest {
    @Test
    fun `every macro and setting has its own id`() {
        val macros = MacroCatalog.all.map { it.id }
        assertEquals(macros.distinct(), macros)
        for (macro in MacroCatalog.all) {
            val settings = macro.settings.map { it.id }
            assertEquals(macro.id, settings.distinct(), settings)
        }
    }

    @Test
    fun `settings are always safe to use`() {
        val speed = Setting("speed", "Speed", "m/s", default = 3.0, min = 0.5, max = 10.0, step = 0.5)
        fun valueFor(saved: Double?) = SettingValues(listOfNotNull(saved).associateBy { "speed" })[speed]
        assertEquals(3.0, valueFor(null), 0.0)
        assertEquals(4.5, valueFor(4.5), 0.0)
        assertEquals(10.0, valueFor(99.0), 0.0)
        assertEquals(0.5, valueFor(-1.0), 0.0)
        assertEquals(3.0, valueFor(Double.NaN), 0.0)
        assertEquals("3 m/s", speed.describe(3.0))
        assertEquals("4.5 m/s", speed.describe(4.5))
    }

    @Test
    fun `marks what the laser hits`() {
        val line = MarkedLine()
        fun look(yawDeg: Double, laserM: Double?) = line.mark(
            DroneState(0, -38.95, -68.06, 40.0, 30.0, 0.0, true, CameraState(yawDeg, -30.0, laserM)),
        )
        assertEquals("Turn the laser on and aim at the line", look(60.0, null))
        assertNull(look(60.0, 20.0))
        assertEquals("Point 1", line.summary)
        assertEquals("Too close to the last point", look(60.0, 22.0))
        assertNull(look(-30.0, 20.0))
        assertEquals("Point 2: 24 m from the last one, 0 m higher", line.summary)

        // The nose points to 30 degrees, so the camera looked east and then north.
        val frame = LocalFrame(-38.95, -68.06)
        val (east, north) = line.points.take(2).map(frame::toLocal)
        assertEquals(17.32, east.eastM, 0.01)
        assertEquals(0.0, east.northM, 0.01)
        assertEquals(30.0, east.upM, 0.01)
        assertEquals(17.32, north.northM, 0.01)
        assertEquals(0.0, north.eastM, 0.01)

        assertNull(look(-30.0, 60.0))
        assertEquals("missed the wire", "Point 3: 35 m from the last one, 20 m lower", line.summary)

        line.clear()
        assertEquals(0, line.points.size)
    }
}
