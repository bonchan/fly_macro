package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MacroCatalogTest {
    /** Two types of flight can share a macro. */
    private val all = FlightType.entries.flatMap(MacroCatalog::of).distinct()

    @Test
    fun `each type of flight has its macros`() {
        assertEquals(listOf(CrossLine, FollowLine), MacroCatalog.of(FlightType.POWER_LINES))
        assertEquals(listOf(FlyWall, ContinueWall, GoToPoint), MacroCatalog.of(FlightType.WALL))
        assertEquals("only records", emptyList<MacroType>(), MacroCatalog.of(FlightType.ODOMETER))
    }

    @Test
    fun `finds the type of flight that was saved`() {
        for (type in FlightType.entries) assertEquals(type, FlightType.of(type.id))
        assertEquals("the app saved this one", FlightType.POWER_LINES, FlightType.of("power-lines"))
        assertEquals("the app saved this one", FlightType.WALL, FlightType.of("wall"))
        assertEquals("the app saved this one", FlightType.ODOMETER, FlightType.of("odometer"))
        assertNull(FlightType.of("no longer exists"))
        assertNull(FlightType.of(null))
    }

    @Test
    fun `what the app saved keeps its meaning`() {
        assertEquals(listOf("cross-line", "follow-line"), listOf(CrossLine, FollowLine).map { it.id })
        assertEquals(listOf("fly-wall", "continue-wall", "go-to-point"), listOf(FlyWall, ContinueWall, GoToPoint).map { it.id })
        assertEquals(listOf("speed", "rise", "highest"), FlyWall.settings.map { it.id })
    }

    @Test
    fun `every macro and setting has its own id`() {
        val macros = all.map { it.id }
        assertEquals(macros.distinct(), macros)
        for (macro in all) {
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
        assertEquals("No limit", FlyWall.HIGHEST.describe(0.0))
        assertEquals("-2.5 m", FlyWall.RISE.describe(-2.5))
    }

    @Test
    fun `no macro is faster than the drone`() {
        val slow = DroneLimits(maxHorizontalMps = 15.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0)
        assertEquals(15.0, FollowLine.SPEED.maxFor(slow), 0.0)
        assertEquals(15.0, CrossLine.SPEED.maxFor(slow), 0.0)
        assertEquals(23.0, FollowLine.SPEED.maxFor(slow.copy(maxHorizontalMps = 40.0)), 0.0)
        assertEquals("only speeds", FollowLine.MAX_LENGTH.max, FollowLine.MAX_LENGTH.maxFor(slow), 0.0)
    }

    @Test
    fun `a setting can be a choice`() {
        val colour = Setting.choice("colour", "Colour", listOf("Red", "Green"), default = 1)
        assertEquals("Green", colour.describe(SettingValues()[colour]))
        assertEquals("0 (no)", FollowLine.LAST_FLIGHTS.describe(0.0))
        assertEquals("10 flights", FollowLine.LAST_FLIGHTS.describe(FollowLine.LAST_FLIGHTS.max))
        assertEquals("Red", colour.describe(SettingValues(mapOf("colour" to 0.0))[colour]))
        assertEquals("Green", colour.describe(SettingValues(mapOf("colour" to 7.0))[colour]))
    }
}
