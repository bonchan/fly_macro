package com.nob.flymacro.standalone.flight

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.inspection.Shot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhotoCounterTest {
    private val counter = PhotoCounter()

    /** The drone flies east, so the place tells the time. */
    private fun at(timeMs: Long, file: Int? = null) = Shot(timeMs, GeoPoint(-38.0, timeMs / 1e6, 40.0), fileNumber = file)

    private fun save(timeMs: Long, file: Int, isPhoto: Boolean = true) = counter.onSaved(file, isPhoto, at(timeMs, file))

    @Test
    fun `one photo with three files counts once, where it began`() {
        for (second in listOf(1L, 3L, 5L)) {
            val start = second * 1000
            val file = second.toInt() * 10
            counter.onStarted(at(start))
            assertEquals(at(start, file), save(start + 900, file))
            assertNull("zoom", save(start + 1200, file + 1))
            assertNull("thermal", save(start + 1500, file + 2))
        }
    }

    @Test
    fun `the last file from before is not a new photo`() {
        assertNull(save(1000, 7))
        assertNull("connected again", save(60_000, 7))
        assertEquals("a photo without a warning", at(61_000, 8), save(61_000, 8))

        val fresh = PhotoCounter()
        fresh.onStarted(at(1000))
        assertEquals("the first one of an empty card", at(1000, 1), fresh.onSaved(1, true, at(1800, 1)))
    }

    @Test
    fun `photos in a row that only report their files`() {
        counter.onStarted(at(1000))
        val photos = (1..4).map { save(it * 2000L, it) }
        assertEquals(listOf(1000L, 4000L, 6000L, 8000L), photos.map { it?.timeMs })
    }

    @Test
    fun `videos do not count`() {
        assertNull(save(1000, 1, isPhoto = false))
        assertNull(save(9000, 2, isPhoto = false))
        assertEquals(at(12_000, 3), save(12_000, 3))
    }

    @Test
    fun `a photo that never ended does not move the next one`() {
        save(500, 1)
        counter.onStarted(at(1000))
        assertEquals(at(60_000, 2), save(60_000, 2))
    }
}
