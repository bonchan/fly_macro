package com.nob.flymacro.standalone.controller

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SideButtonTest {
    @Test
    fun `F1 to F6 are L1 to R3`() {
        assertEquals(SideButton.L1, SideButton.of(KeyEvent.KEYCODE_F1))
        assertEquals(SideButton.R3, SideButton.of(KeyEvent.KEYCODE_F6))
        assertNull(SideButton.of(KeyEvent.KEYCODE_BACK))
    }

    @Test
    fun `only the RC Plus controllers have them`() {
        assertTrue(SideButton.existOn("DJI RC PLUS 2"))
        assertTrue(SideButton.existOn("DJI RC Plus"))
        assertFalse(SideButton.existOn("Smart Controller Enterprise"))
    }
}
