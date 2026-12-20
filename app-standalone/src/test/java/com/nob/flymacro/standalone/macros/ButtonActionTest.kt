package com.nob.flymacro.standalone.macros

import com.nob.flymacro.core.macro.ContinueWall
import com.nob.flymacro.core.macro.CrossLine
import com.nob.flymacro.core.macro.FlightType
import com.nob.flymacro.core.macro.FlyWall
import com.nob.flymacro.core.macro.FollowLine
import com.nob.flymacro.core.macro.GoToPoint
import com.nob.flymacro.core.macro.MacroCatalog
import com.nob.flymacro.standalone.controller.SideButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ButtonActionTest {
    @Test
    fun `offers every macro, and finds what was saved`() {
        for (flight in FlightType.entries) {
            val all = ButtonAction.allOf(flight)
            assertTrue(all.containsAll(MacroCatalog.of(flight).map { ButtonAction.Fly(it) }))
            for (action in all) assertEquals(action, ButtonAction.of(flight, action.id))
        }
        assertEquals(ButtonAction.Fly(CrossLine), ButtonAction.of(FlightType.POWER_LINES, "cross-line"))
    }

    @Test
    fun `power lines keeps its buttons, also those already saved`() {
        val buttons = listOf(SideButton.R1, SideButton.R2, SideButton.R3)
        assertEquals(
            listOf(ButtonAction.Fly(CrossLine), ButtonAction.Fly(FollowLine), ButtonAction.None),
            buttons.map { ButtonAction.defaultOf(FlightType.POWER_LINES, it) },
        )
        assertEquals(
            listOf("button.R1", "button.R2", "button.R3"),
            buttons.map { MacroPreferences.nameOf(FlightType.POWER_LINES, it) },
        )
    }

    @Test
    fun `the wall has its own buttons`() {
        val buttons = listOf(SideButton.R1, SideButton.R2, SideButton.R3)
        assertEquals(
            listOf(FlyWall, ContinueWall, GoToPoint).map { ButtonAction.Fly(it) },
            buttons.map { ButtonAction.defaultOf(FlightType.WALL, it) },
        )
        assertEquals(
            listOf("button.wall.R1", "button.wall.R2", "button.wall.R3"),
            buttons.map { MacroPreferences.nameOf(FlightType.WALL, it) },
        )
    }

    @Test
    fun `the buttons of the odometer do nothing, because it has no macros`() {
        for (button in listOf(SideButton.R1, SideButton.R2, SideButton.R3)) {
            assertEquals(ButtonAction.None, ButtonAction.defaultOf(FlightType.ODOMETER, button))
            assertEquals("button.odometer.${button.name}", MacroPreferences.nameOf(FlightType.ODOMETER, button))
        }
        assertEquals(listOf(ButtonAction.None), ButtonAction.allOf(FlightType.ODOMETER))
    }

    @Test
    fun `ignores macros that no longer exist`() {
        assertNull(ButtonAction.of(FlightType.POWER_LINES, "mark-line"))
        assertNull(ButtonAction.of(FlightType.POWER_LINES, null))
    }
}
