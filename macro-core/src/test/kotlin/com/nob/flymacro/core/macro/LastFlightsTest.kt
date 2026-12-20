package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.lines.Direction
import com.nob.flymacro.core.lines.PowerLine
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Test

class LastFlightsTest {
    private val home = LocalFrame(-38.95, -68.06)
    private val line = PowerLine("id", "name", null, listOf(0.0, 3000.0).map { home.toGeo(LocalPoint(0.0, it, 0.0)) }, false)
    private var saved = emptyList<Double>()
    private var last = LastFlights { saved = it }

    private var northM = -30.0
    private var eastM = 0.0
    private var timeMs = 0L

    /** South of the line, which runs east. */
    private fun state(speedMps: Double = 0.0): DroneState {
        val place = home.toGeo(LocalPoint(northM, eastM, 40.0))
        return DroneState(timeMs, place.latitude, place.longitude, 40.0, headingDeg = 45.0, speedMps, acceptsCommands = true)
    }

    private fun lengths() = last.lengthsM(state()).map { it.roundToInt() }

    /**
     * Follows the line until the pilot moves a stick, or to the end of the macro if [stopAfterM] is null. Returns how far.
     */
    private fun follow(stopAfterM: Double? = null, usualM: Double = 100.0, waitMs: Long = 60_000, speedMps: Double = 0.0): Double {
        timeMs += waitMs
        val fromM = eastM
        val values = SettingValues(mapOf("last-flights" to 1.0))
        val plan = FollowLine.plan(Situation(state(), line, Direction.FORTH, listOf(usualM)), values) as MacroPlan.Ready
        val macro = plan.macro as FollowLine
        last.onStart(macro, state())
        last.onStatus(MacroStatus.Running(FollowLine, "Following"), state())
        timeMs += 20_000
        eastM += stopAfterM ?: macro.lengthM
        last.onStatus(MacroStatus.Ended(FollowLine, if (stopAfterM == null) null else "you moved a stick"), state(speedMps))
        return eastM - fromM
    }

    private fun photo() = last.onPhoto(state().position)

    private fun cross() {
        val aiming = state().run { copy(camera = camera.copy(pitchDeg = -20.0, laserM = 30.0)) }
        last.onStart((CrossLine.plan(Situation(aiming)) as MacroPlan.Ready).macro, state())
        last.onStatus(MacroStatus.Ended(CrossLine, null), state())
        northM = -northM
    }

    @Test
    fun `without photos, every stop counts`() {
        follow(100.0)
        follow(98.0)
        follow()
        follow()
        assertEquals(listOf(100, 98, 100, 100), lengths())
        repeat(10) { follow(60.0) }
        assertEquals(List(10) { 60 }, lengths())
        assertEquals("the last one may still change", 10, saved.size)
    }

    @Test
    fun `without photos, going on at once is the same flight`() {
        follow()
        follow(50.0, waitMs = 3000)
        assertEquals(listOf(150), lengths())
        cross()
        follow()
        follow(50.0, waitMs = 30_000)
        assertEquals("the pilot worked there", listOf(150, 100, 50), lengths())
    }

    @Test
    fun `without photos, counts until the drone stops and the pilot leaves it in its place`() {
        follow(90.0, speedMps = 5.0)
        eastM += 15.0
        assertEquals(listOf(105), lengths())
        last.onStatus(MacroStatus.Ended(FollowLine, "you moved a stick"), state())
        eastM -= 900.0
        assertEquals("flew home", listOf(105), lengths())
        last.finish(state())
        last = LastFlights(saved)
        assertEquals("started again", listOf(105), lengths())
    }

    @Test
    fun `the photo tells where the flight ends, however the pilot got there`() {
        photo()
        follow(usualM = 80.0)
        assertEquals("not clear yet", emptyList<Int>(), lengths())
        eastM += 70.0 // With the sticks.
        photo()
        assertEquals(listOf(150), lengths())

        follow(usualM = 80.0)
        follow(40.0, waitMs = 60_000)
        follow(30.0, waitMs = 60_000)
        photo()
        eastM += 2.0
        photo()
        assertEquals("three steps and a bit", listOf(150, 152), lengths())
    }

    @Test
    fun `flights do not get shorter and shorter`() {
        photo()
        var usualM = 60.0
        repeat(8) {
            val wentM = follow(usualM = usualM)
            eastM += 100.0 - wentM
            photo()
            cross()
            photo()
            usualM = last.lengthsM(state()).last()
        }
        assertEquals(List(8) { 100 }, lengths())
    }

    @Test
    fun `only photos on the way tell where it ends`() {
        photo()
        follow(100.0)
        photo()
        northM = 30.0
        eastM += 35.0
        photo()
        assertEquals("not the one after crossing by hand", listOf(100), lengths())

        northM = -30.0
        follow(120.0)
        eastM += 600.0
        photo()
        assertEquals("nor one far away", listOf(100), lengths())
    }

    @Test
    fun `photos during the flight tell nothing`() {
        val plan = FollowLine.plan(Situation(state(), line, Direction.FORTH)) as MacroPlan.Ready
        last.onStart(plan.macro, state())
        eastM += 40.0
        photo()
        eastM += 60.0
        last.onStatus(MacroStatus.Ended(FollowLine, "you moved a stick"), state())
        assertEquals(listOf(100), lengths())
    }

    @Test
    fun `crossing the line also ends a flight`() {
        photo()
        follow(60.0)
        follow(45.0)
        cross()
        assertEquals(listOf(105), lengths())
    }

    @Test
    fun `when the pilot stops taking photos, every stop counts again`() {
        photo()
        repeat(3) { follow(100.0) }
        assertEquals(listOf(100, 100, 100), lengths())
        follow(90.0)
        assertEquals(listOf(100, 100, 100, 90), lengths())
    }

    @Test
    fun `the end of the line and a false start tell nothing`() {
        repeat(3) { follow(100.0) }
        repeat(6) { follow(4.0) }
        eastM = 2960.0
        follow()
        assertEquals(3000.0, eastM, 0.5)
        assertEquals(listOf(100, 100, 100), lengths())
    }
}
