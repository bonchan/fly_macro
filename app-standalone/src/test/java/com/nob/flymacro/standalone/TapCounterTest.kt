package com.nob.flymacro.standalone

import org.junit.Assert.assertEquals
import org.junit.Test

class TapCounterTest {
    private val counter = TapCounter(needed = 3, maxGapMs = 1000)

    @Test
    fun `fires on the last tap and starts again`() {
        val results = listOf(0L, 500, 1000, 1500, 2000, 2500).map(counter::tap)
        assertEquals(listOf(false, false, true, false, false, true), results)
    }

    @Test
    fun `a pause starts the count again`() {
        val results = listOf(0L, 500, 1600, 2000, 2400).map(counter::tap)
        assertEquals(listOf(false, false, false, false, true), results)
    }
}
