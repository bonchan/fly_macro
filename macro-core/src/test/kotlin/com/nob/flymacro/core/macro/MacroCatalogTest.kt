package com.nob.flymacro.core.macro

import org.junit.Assert.assertEquals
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
    fun `a setting can be a choice`() {
        val colour = Setting.choice("colour", "Colour", listOf("Red", "Green"), default = 1)
        assertEquals("Green", colour.describe(SettingValues()[colour]))
        assertEquals("Red", colour.describe(SettingValues(mapOf("colour" to 0.0))[colour]))
        assertEquals("Green", colour.describe(SettingValues(mapOf("colour" to 7.0))[colour]))
    }
}
