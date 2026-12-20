package com.nob.flymacro.standalone.macros

import com.nob.flymacro.core.macro.CrossLine
import com.nob.flymacro.core.macro.MacroCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ButtonActionTest {
    @Test
    fun `offers every macro, and finds what was saved`() {
        assertTrue(ButtonAction.all.containsAll(MacroCatalog.all.map { ButtonAction.Fly(it) }))
        for (action in ButtonAction.all) assertEquals(action, ButtonAction.of(action.id))
        assertEquals(ButtonAction.Fly(CrossLine), ButtonAction.of("cross-line"))
    }

    @Test
    fun `ignores macros that no longer exist`() {
        assertNull(ButtonAction.of("mark-line"))
        assertNull(ButtonAction.of(null))
    }
}
