package com.nob.flymacro.standalone.types

import com.nob.flymacro.core.macro.FlightType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlightInUseTest {
    private var saved: String? = null

    /** A new one every time the app starts, which only knows what was saved. */
    private fun startApp() = FlightInUse({ saved }, { saved = it })

    /** As the app does: the flight screen is forgotten when it opens. */
    private fun openFlight(works: Boolean) = startApp().run {
        forget()
        if (works) remember(FlightType.POWER_LINES)
    }

    @Test
    fun `the first time, the pilot chooses`() {
        assertNull(startApp().type)
    }

    @Test
    fun `goes back to the flight that the app closed in, every time`() {
        repeat(2) {
            openFlight(works = true)
            assertEquals(FlightType.POWER_LINES, startApp().type)
            assertEquals("still, if the app closes again before it opens", FlightType.POWER_LINES, startApp().type)
        }
    }

    @Test
    fun `does not go back once the pilot leaves`() {
        openFlight(works = true)
        startApp().forget()
        assertNull(startApp().type)
    }

    @Test
    fun `does not go back to a flight screen that fails as soon as it opens`() {
        openFlight(works = true)
        openFlight(works = false)
        assertNull(startApp().type)
    }

    @Test
    fun `ignores a type of flight that no longer exists`() {
        saved = "submarine"
        assertNull(startApp().type)
    }
}
