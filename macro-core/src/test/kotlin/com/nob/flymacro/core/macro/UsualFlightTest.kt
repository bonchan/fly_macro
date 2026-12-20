package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.lines.Direction
import com.nob.flymacro.core.lines.PowerLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsualFlightTest {
    private val home = LocalFrame(-38.95, -68.06)
    private val line = PowerLine("id", "name", null, listOf(0.0, 2000.0).map { home.toGeo(LocalPoint(0.0, it, 0.0)) }, false)
    private var saved = emptyList<Double>()
    private var usual = UsualFlight { saved = it }

    private var eastM = 0.0
    private var timeMs = 0L

    /** South of the line, which runs east. */
    private fun state(speedMps: Double = 0.0): DroneState {
        val place = home.toGeo(LocalPoint(-30.0, eastM, 40.0))
        return DroneState(timeMs, place.latitude, place.longitude, 40.0, headingDeg = 45.0, speedMps, acceptsCommands = true)
    }

    private fun lengthM() = usual.lengthM(state())

    /** Follows the line until the pilot moves a stick, or to the end of the macro if [stopAfterM] is null. */
    private fun follow(stopAfterM: Double? = null, waitMs: Long = 60_000): Double {
        val fromM = eastM
        timeMs += waitMs
        val plan = FollowLine.plan(Situation(state(), line, Direction.FORTH, lengthM())) as MacroPlan.Ready
        val macro = plan.macro as FollowLine
        usual.onStart(macro, state())
        usual.onStatus(MacroStatus.Running(FollowLine, "Following"), state())
        timeMs += 20_000
        eastM += stopAfterM ?: macro.lengthM
        usual.onStatus(MacroStatus.Ended(FollowLine, if (stopAfterM == null) null else "you moved a stick"), state())
        return eastM - fromM
    }

    private fun cross() = usual.onStart(
        (CrossLine.plan(Situation(state().run { copy(camera = camera.copy(pitchDeg = -20.0, laserM = 30.0)) })) as MacroPlan.Ready).macro,
        state(),
    )

    @Test
    fun `three flights are enough, and it knows before the next one starts`() {
        follow(100.0)
        follow(98.0)
        assertNull(lengthM())
        follow(103.0)
        assertEquals(100.0, lengthM()!!, 0.5)
        follow()
        assertEquals("the macro stopped there", 401.0, eastM, 0.5)
        follow()
        assertEquals("two flights, not a long one", 100.0, lengthM()!!, 0.5)
    }

    @Test
    fun `one different flight does not matter, and new lines do`() {
        repeat(5) { follow(100.0) }
        follow(20.0)
        assertEquals(100.0, lengthM()!!, 0.5)
        repeat(6) { follow(60.0) }
        assertEquals(60.0, lengthM()!!, 0.5)
        assertEquals(10, saved.size)
    }

    @Test
    fun `learns longer flights when the pilot goes on at once`() {
        repeat(3) { follow(100.0) }
        repeat(6) {
            val wentM = follow()
            if (wentM < 149) follow(150 - wentM, waitMs = 3000)
            cross()
        }
        assertEquals(150.0, lengthM()!!, 1.0)
    }

    @Test
    fun `counts until the drone stops and the pilot leaves it in its place`() {
        repeat(3) {
            follow(90.0)
            usual.onStatus(MacroStatus.Ended(FollowLine, "you moved a stick"), state(speedMps = 5.0))
            eastM += 15.0
        }
        assertEquals(105.0, lengthM()!!, 0.5)
        eastM -= 900.0
        assertEquals("flew home", 105.0, lengthM()!!, 0.5)
        usual.finish(state())
        usual = UsualFlight(saved)
        assertEquals("started again", 105.0, lengthM()!!, 0.5)
    }

    @Test
    fun `the end of the line and a false start tell nothing`() {
        repeat(3) { follow(100.0) }
        repeat(6) { follow(4.0) }
        eastM = 1960.0
        follow()
        assertEquals(2000.0, eastM, 0.5)
        assertEquals(100.0, lengthM()!!, 0.5)
        usual.finish(state())
        assertEquals(3, saved.size)
    }
}
