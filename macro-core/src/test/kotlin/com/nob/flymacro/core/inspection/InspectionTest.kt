package com.nob.flymacro.core.inspection

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.lines.KmlReader
import com.nob.flymacro.core.lines.PowerLine
import java.io.File
import java.util.TimeZone
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InspectionTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val root by lazy { File(temporary.root, "inspections") }
    private val folder by lazy { InspectionFolder(root) }
    private val home = LocalFrame(-38.95, -68.06)

    private fun at(northM: Double, eastM: Double, upM: Double = 40.0): GeoPoint = home.toGeo(LocalPoint(northM, eastM, upM))

    /** Runs east for 300 m, with a point in the middle. The other one is parallel, 60 m to the north. */
    private val south = PowerLine("south", "South <1>", "LAT\t132 \\ kV", listOf(at(0.0, 0.0), at(0.0, 150.0), at(0.0, 300.0)), true)
    private val north = PowerLine("north", "North", null, listOf(at(60.0, 0.0), at(60.0, 100.0)), false)

    private fun create() = folder.create("Red norte", listOf(south, north), photoCoversM = 20.0, isDemo = false, nowMs = 1000)

    private fun Inspection.photoAt(northM: Double, eastM: Double, selected: String? = null, timeMs: Long = 5000) =
        folder.addPhoto(this, photoOf(Shot(timeMs, at(northM, eastM), 359.5, -20.0, 12), selected))

    private fun LineProgress.donePieces() = done.map { it.fromM.roundToInt() to it.toM.roundToInt() }
    private fun LineProgress.pendingPieces() = pending.map { it.fromM.roundToInt() to it.toM.roundToInt() }

    @Test
    fun `every photo inspects the line next to it`() {
        val inspection = create().photoAt(-20.0, 100.0).photoAt(-20.0, 115.0).photoAt(-20.0, 4.0).photoAt(-25.0, 200.0)
        val (done, untouched) = inspection.progress
        assertEquals(listOf(0 to 14, 90 to 125, 190 to 210), done.donePieces())
        assertEquals(listOf(14 to 90, 125 to 190, 210 to 300), done.pendingPieces())
        assertEquals(23, done.percent)
        assertEquals(0, untouched.percent)
        assertEquals(listOf(0 to 100), untouched.pendingPieces())
        assertEquals("of 400 m", 17, inspection.percent)
        assertEquals("photos at the same place count once", 69.0, inspection.photoAt(-20.0, 100.0).doneM, 0.1)
    }

    @Test
    fun `between two lines the selected one gets the photo`() {
        val inspection = create()
        fun lineAt(northM: Double, selected: String?) = inspection.photoOf(Shot(0, at(northM, 50.0)), selected).lineId
        assertEquals("north", lineAt(40.0, null))
        assertEquals("south", lineAt(40.0, "south"))
        assertEquals("one that is not inspected", "north", lineAt(40.0, "other"))
        assertEquals("the selected one is too far", "north", lineAt(150.0, "south"))
        assertNull("far from everything", lineAt(200.0, "south"))

        val far = inspection.photoAt(200.0, 50.0)
        assertEquals("kept, but it inspects nothing", 1 to 0, far.photos.size to far.percent)
    }

    @Test
    fun `gets to 100 and not before`() {
        var inspection = folder.create("Short", listOf(north), photoCoversM = 25.0, isDemo = false, nowMs = 1)
        for (eastM in listOf(12.0, 36.5, 61.0)) inspection = inspection.photoAt(50.0, eastM)
        assertEquals(73, inspection.percent)
        inspection = inspection.photoAt(50.0, 86.7)
        assertEquals("a gap of half a metre does not matter", listOf(0 to 100), inspection.progress.single().donePieces())
        assertEquals(100, inspection.percent)
        assertTrue(inspection.progress.single().pending.isEmpty())
    }

    @Test
    fun `is still there after closing the app`() {
        val saved = folder.update(create().photoAt(-20.0, 100.0, timeMs = 7000).photoAt(500.0, 0.0).copy(photoCoversM = 50.0))
        val other = folder.create("  ", listOf(north), 20.0, isDemo = true, nowMs = 1000)
        assertEquals("Inspection", other.name)
        assertNotEquals(saved.id, other.id)

        val (newest, loaded) = InspectionFolder(root).load().sortedBy { it.lines.size }
        assertTrue(newest.isDemo && newest.photos.isEmpty())
        assertEquals(saved.copy(lines = emptyList()), loaded.copy(lines = emptyList()))
        val line = loaded.lines.first()
        assertEquals(listOf(south.id, south.name, south.folder), listOf(line.id, line.name, line.folder))
        assertEquals(south.points, line.points)
        assertTrue(line.hasHeights && !loaded.lines.last().hasHeights && loaded.lines.last().folder == null)
        assertEquals(listOf(75 to 125), loaded.progress.first().donePieces())

        folder.delete(loaded)
        assertEquals(listOf(other.id), folder.load().map { it.id })
    }

    @Test
    fun `starts with the photos taken before it`() {
        val waiting = listOf(at(-20.0, 100.0), at(900.0, 0.0), at(40.0, 50.0))
            .map { WaitingPhoto(Shot(500, it, 1.0, -20.0, 3), selectedLineId = "south", isDemo = true) }
        val inspection = folder.create("Late", listOf(south, north), 20.0, isDemo = true, nowMs = 1000, waiting)
        assertEquals("not the one far away", listOf("south", "south"), inspection.photos.map { it.lineId })
        assertEquals(listOf(40 to 60, 90 to 110), inspection.progress.first().donePieces())
        val next = inspection.photoAt(-20.0, 200.0)
        assertEquals(next.photos, InspectionFolder(root).load().single().photos)
    }

    @Test
    fun `loses at most the photo that was being written`() {
        val inspection = create().photoAt(-20.0, 100.0).photoAt(-20.0, 200.0)
        val file = root.listFiles()!!.single()
        val whole = file.readText()
        for (missing in 1..40) {
            file.writeText(whole.dropLast(missing))
            val after = InspectionFolder(root).load().single()
            assertEquals(1, after.photos.size)
            val next = InspectionFolder(root).addPhoto(after, inspection.photos.last())
            assertEquals(next, InspectionFolder(root).load().single().copy(lines = next.lines))
        }
        File(root, "strange.inspection").writeText("hello")
        File(root, "half.part").writeText(whole)
        assertEquals(1, folder.load().size)
    }

    private fun parse(xml: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())

    @Test
    fun `exports to Excel`() {
        val inspection = create().photoAt(-20.0, 100.0, timeMs = 86_400_000L * 10).photoAt(500.0, 0.0)
        val files = ZipInputStream(inspection.toExcel(TimeZone.getTimeZone("GMT-3")).inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes().decodeToString() }
        }
        files.values.forEach(::parse)

        fun rowsOf(sheet: Int): List<List<String>> {
            val rows = parse(files.getValue("xl/worksheets/sheet$sheet.xml")).getElementsByTagName("row")
            return (0 until rows.length).map { i ->
                val cells = rows.item(i).childNodes
                (0 until cells.length).map { cells.item(it).textContent }
            }
        }
        val (header, first, second, total) = rowsOf(1)
        assertEquals("Line", header.first())
        // Day 25579 is 11 January 1970, and at midnight in London it is still the 10th in Argentina.
        assertEquals(listOf("South <1>", "LAT\t132 \\ kV", "300", "20", "0.06", "1", "25578.875", "25578.875"), first)
        assertEquals(listOf("North", "", "100", "0", "0.0", "0", "", ""), second)
        assertEquals(listOf("Total", "", "400", "20", "${inspection.percent / 100.0}", "2"), total)
        val (_, photo, far) = rowsOf(2)
        assertEquals(listOf("South <1>", "100"), photo.subList(1, 3))
        assertEquals(listOf("40", "360", "-20", "12"), photo.takeLast(4))
        assertEquals(listOf("", ""), far.subList(1, 3))
    }

    @Test
    fun `exports a map`() {
        val kml = create().photoAt(-20.0, 100.0).toKml()
        parse(kml)
        val map = KmlReader.read("export.kml", kml.byteInputStream())
        assertEquals(listOf("Inspected", "Missing", "Missing", "Missing"), map.lines.map { it.folder })
        assertEquals(listOf(20, 90, 190, 100), map.lines.map { it.lengthM.roundToInt() })
        assertEquals("has the corner", 3, map.lines[2].points.size)
        assertEquals(listOf(true, true, true, false), map.lines.map { it.hasHeights })
        assertEquals(1, map.towers.size)
    }
}
