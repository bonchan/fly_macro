package com.nob.flymacro.core.odometer

import com.nob.flymacro.core.odometer.Recorder.Order
import com.nob.flymacro.core.odometer.Recorder.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecorderTest {
    private var timeMs = 1000L
    private val left = camera()
    private val right = camera()
    private val two = TwoRecorders(left, right)

    private fun camera() = Recorder().apply {
        isConnected = true
        isInVideoMode = true
    }

    private fun orders(): List<Order?> = listOf(two.nextOrder(left, timeMs), two.nextOrder(right, timeMs))
    private fun states() = listOf(left.state, right.state)

    private fun startBoth() {
        two.press(timeMs)
        orders()
        left.isRecording = true
        right.isRecording = true
    }

    @Test
    fun `one press starts both, and another stops both`() {
        two.press(timeMs)
        assertEquals(listOf(Order.START, Order.START), orders())
        assertEquals("until the cameras say so", listOf(State.STARTING, State.STARTING), states())
        assertEquals("each order only once", listOf(null, null), orders())
        left.isRecording = true
        assertEquals(listOf(State.RECORDING, State.STARTING), states())
        assertEquals("it is still starting", false, two.isMissing(right))
        right.isRecording = true

        two.press(timeMs)
        assertEquals(listOf(State.STOPPING, State.STOPPING), states())
        assertEquals(listOf(Order.STOP, Order.STOP), orders())
        left.isRecording = false
        right.isRecording = false
        assertEquals(listOf(State.STOPPED, State.STOPPED), states())
        assertEquals(listOf(false, false, false), listOf(two.isOn, two.isMissing(left), two.isMissing(right)))
    }

    @Test
    fun `goes to video mode first, and the other camera waits for it`() {
        right.isInVideoMode = false
        two.press(timeMs)
        assertEquals(listOf(null, Order.VIDEO_MODE), orders())
        timeMs += 1500
        right.isInVideoMode = true
        assertEquals(listOf(Order.START, Order.START), orders())
    }

    @Test
    fun `does not wait forever, and one that fails does not stop the other`() {
        right.isInVideoMode = false
        two.press(timeMs)
        orders()
        timeMs += 2600
        assertEquals(listOf(Order.START, null), orders())
        left.isRecording = true
        timeMs += 4000
        assertEquals(listOf(null, null), orders())
        assertEquals(listOf(State.RECORDING, State.FAILED), states())
        assertEquals(listOf(false, true), listOf(two.isMissing(left), two.isMissing(right)))

        // The pilot can try again with only that one.
        right.start(timeMs)
        assertEquals(listOf(null, Order.VIDEO_MODE), orders())
        right.isInVideoMode = true
        assertEquals(listOf(null, Order.START), orders())
        right.isRecording = true
        assertEquals(listOf(State.RECORDING, State.RECORDING), states())
        assertEquals(false, two.isMissing(right))
    }

    @Test
    fun `fails at once if the camera refuses, and forgets it when the pilot stops`() {
        two.press(timeMs)
        orders()
        left.isRecording = true
        right.onRefused(Order.START)
        assertEquals(State.FAILED, right.state)
        two.press(timeMs)
        assertEquals(listOf(Order.STOP, null), orders())
        assertEquals(State.STOPPED, right.state)
    }

    @Test
    fun `a late answer to an old order changes nothing`() {
        right.isInVideoMode = false
        two.press(timeMs)
        orders()
        right.isInVideoMode = true
        orders()
        right.onRefused(Order.VIDEO_MODE)
        assertEquals(State.STARTING, right.state)
        right.isRecording = true
        right.onRefused(Order.START)
        assertEquals(State.RECORDING, right.state)
    }

    @Test
    fun `stopping while one starts also stops that one`() {
        two.press(timeMs)
        orders()
        left.isRecording = true
        two.press(timeMs)
        assertEquals(listOf(Order.STOP, null), orders())
        right.isRecording = true
        assertEquals(State.STOPPING, right.state)
        assertEquals(Order.STOP, two.nextOrder(right, timeMs))
        right.isRecording = false
        assertEquals(State.STOPPED, right.state)
    }

    @Test
    fun `says that it still records if it does not stop`() {
        startBoth()
        two.press(timeMs)
        orders()
        left.isRecording = false
        timeMs += 6000
        assertNull(two.nextOrder(right, timeMs))
        assertEquals(listOf(State.STOPPED, State.RECORDING), states())
        assertEquals("the next press stops it", true, two.isOn)
    }

    @Test
    fun `tells when only one records, whoever started or stopped it`() {
        left.isRecording = true
        assertEquals(listOf(false, true), listOf(two.isMissing(left), two.isMissing(right)))
        right.isRecording = true
        assertEquals(false, two.isMissing(right))
        left.isRecording = false
        assertEquals("its card is full", true, two.isMissing(left))
    }

    @Test
    fun `records with one camera when the other is not there`() {
        right.isConnected = false
        two.press(timeMs)
        assertEquals(listOf(Order.START, null), orders())
        assertEquals(listOf(State.STARTING, State.NOT_CONNECTED), states())
        left.isRecording = true
        assertEquals(true, two.isMissing(right))

        left.isConnected = false
        assertEquals(State.NOT_CONNECTED, left.state)
        assertEquals(false, two.isOn)
        left.isConnected = true
        assertEquals("it went on without the link", State.RECORDING, left.state)
    }
}
