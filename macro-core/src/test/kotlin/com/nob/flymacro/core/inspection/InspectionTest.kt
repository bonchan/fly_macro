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
import kotlin.random.Random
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

    /** Only what each photo covers. */
    private val photosOnly = Coverage(photoM = 20.0, spanM = 0.0)

    private fun create() = folder.create("Red norte", listOf(south, north), photosOnly, isDemo = false, nowMs = 1000)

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
    fun `the closest line gets the photo, even if another is selected`() {
        val inspection = create()
        fun lineAt(northM: Double, selected: String?) = inspection.photoOf(Shot(0, at(northM, 50.0)), selected).lineId
        assertEquals("north", lineAt(40.0, null))
        assertEquals("forgot to select it", "north", lineAt(40.0, "south"))
        assertEquals("forgot to select it", "south", lineAt(-30.0, "north"))
        assertEquals("one that is not inspected", "north", lineAt(40.0, "other"))
        assertNull("far from everything", lineAt(200.0, "south"))

        val far = inspection.photoAt(200.0, 50.0)
        assertEquals("kept, but it inspects nothing", 1 to 0, far.photos.size to far.percent)
    }

    @Test
    fun `photos do not jump between two parallel lines`() {
        val twin = PowerLine("twin", "Twin", null, listOf(at(13.0, 0.0), at(13.0, 300.0)), false)
        fun linesOf(selected: String?): List<String?> {
            val start = Inspection("1", "Twins", 0, true, photosOnly, listOf(south, twin, north))
            // The drone crosses them after each tower.
            return listOf(-13.0, 26.0, -13.0, 26.0).foldIndexed(start) { i, inspection, northM ->
                inspection.copy(photos = inspection.photos + inspection.photoOf(Shot(0, at(northM, i * 100.0)), selected))
            }.photos.map { it.lineId }
        }
        assertEquals(List(4) { "twin" }, linesOf("twin"))
        assertEquals(List(4) { "south" }, linesOf("south"))
        assertEquals("the one that got the first", List(4) { "south" }, linesOf(null))
        assertEquals("nor with one that is far", List(4) { "south" }, linesOf("north"))
    }

    /** Runs east for 6 km, with towers every 100 m: number 1 is at the start. */
    private val long = PowerLine("long", "Long", null, listOf(at(0.0, 0.0), at(0.0, 6000.0)), false)
    private val towers = Coverage(photoM = 20.0, spanM = 110.0)

    /** With a photo of each tower, a bit before it or after it. */
    private fun Inspection.towers(vararg numbers: Int) = numbers.fold(this) { inspection, number ->
        inspection.photoAt(if (number % 2 == 0) 15.0 else -15.0, (number - 1) * 100.0 + if (number % 3 == 0) 14 else -14)
    }

    @Test
    fun `the line between two towers with photos is done, but not a jump`() {
        fun start() = folder.create("Long", listOf(long), towers, isDemo = false, nowMs = 1)
        fun Inspection.done() = progress.single().done.map { (it.fromM / 100).roundToInt() to (it.toM / 100).roundToInt() }

        val jump = start().towers(1, 2, 3, 4, 30)
        assertEquals("not up to tower 30", listOf(0 to 3, 29 to 29), jump.done())
        val back = jump.towers(29, 28, 27)
        assertEquals("and then the other way", listOf(0 to 3, 26 to 29), back.done())
        assertEquals("until they meet", listOf(0 to 29), back.towers(*(26 downTo 5).toList().toIntArray()).done())
        assertEquals("in any order", listOf(0 to 4), start().towers(5, 1, 4, 2, 3).done())
        assertEquals("a tower is missing", listOf(0 to 2, 4 to 5), start().towers(1, 2, 3, 5, 6).done())
        val twice = start().towers(1, 2, 3, 3, 3).photoAt(15.0, 186.0).photoAt(15.0, 200.0)
        assertEquals("photos close together are one tower", 3, twice.progress.single().towers)
        assertEquals("a tower is missing next to one with photos of both sides", listOf(0 to 2, 4 to 4), twice.towers(5).done())
        assertEquals("up to both ends", 100, start().towers(*(1..61).toList().toIntArray()).percent)
    }

    @Test
    fun `a new photo never makes less of the line done`() {
        var inspection = folder.create("Long", listOf(long), towers, isDemo = false, nowMs = 1)
        val random = Random(7)
        repeat(150) {
            val next = inspection.photoAt(10.0, random.nextDouble(6000.0))
            assertTrue(next.doneM >= inspection.doneM - 1e-6)
            inspection = next
        }
        assertTrue("${inspection.percent}", inspection.percent > 50)
    }

    @Test
    fun `a tower of two lines needs one photo`() {
        // Leaves the long one at tower 11, but the file starts it 9 m away.
        val branch = PowerLine("branch", "Branch", null, listOf(at(-9.0, 1003.0), at(-400.0, 1003.0)), false)
        val inspection = folder.create("Branch", listOf(long, branch), towers, isDemo = false, nowMs = 1)
            .towers(10, 11).photoAt(-109.0, 1010.0, "long").photoAt(-209.0, 1010.0, "long").towers(12)
        assertEquals(listOf("long", "long", "branch", "branch", "long"), inspection.photos.map { it.lineId })
        val (main, side) = inspection.progress
        assertEquals("from its first tower", listOf(0 to 210), side.donePieces())
        assertEquals("without a hole", 1, main.done.size)

        val other = folder.create("Branch", listOf(long, branch), towers, isDemo = false, nowMs = 1)
            .towers(10).photoAt(-50.0, 1003.0).photoAt(-30.0, 1003.0).towers(12)
        assertEquals(listOf("long", "branch", "branch", "long"), other.photos.map { it.lineId })
        assertEquals("also when the branch got the photo", 1, other.progress.first().done.size)
        assertEquals("but the photo is of one", listOf(2, 2), other.progress.map { it.photos.size })
    }

    @Test
    fun `a new inspection is like the last one of its kind`() {
        val demo = folder.create("Demo", listOf(long), Coverage(30.0, 350.0), isDemo = true, nowMs = 1)
        assertEquals(Coverage(30.0, 350.0), Inspections(listOf(demo)).nextCoverage(isDemo = true))
        assertEquals(Coverage(20.0, 200.0), Inspections(listOf(demo)).nextCoverage(isDemo = false))
        val file = root.listFiles()!!.single()
        file.writeText(file.readText().replace("\t30.0\t350.0\t", "\t30.0\t"))
        assertEquals("saved before there was a distance", Coverage(30.0, 400.0), folder.load().single().coverage)
    }

    @Test
    fun `gets to 100 and not before`() {
        var inspection = folder.create("Short", listOf(north), photosOnly.copy(photoM = 25.0), isDemo = false, nowMs = 1)
        for (eastM in listOf(12.0, 36.5, 61.0)) inspection = inspection.photoAt(50.0, eastM)
        assertEquals(73, inspection.percent)
        inspection = inspection.photoAt(50.0, 86.7)
        assertEquals("a gap of half a metre does not matter", listOf(0 to 100), inspection.progress.single().donePieces())
        assertEquals(100, inspection.percent)
        assertTrue(inspection.progress.single().pending.isEmpty())
    }

    @Test
    fun `is still there after closing the app`() {
        val saved = folder.update(create().photoAt(-20.0, 100.0, timeMs = 7000).photoAt(500.0, 0.0).copy(coverage = Coverage(50.0, 0.0)))
        val other = folder.create("  ", listOf(north), photosOnly, isDemo = true, nowMs = 1000)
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
        val inspection = folder.create("Late", listOf(south, north), photosOnly, isDemo = true, nowMs = 1000, waiting)
        assertEquals("not the one far away", listOf("south", "north"), inspection.photos.map { it.lineId })
        assertEquals(listOf(listOf(90 to 110), listOf(40 to 60)), inspection.progress.map { it.donePieces() })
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
        assertEquals(listOf("South <1>", "LAT\t132 \\ kV", "300", "20", "0.06", "1", "1", "25578.875", "25578.875"), first)
        assertEquals(listOf("North", "", "100", "0", "0.0", "0", "0", "", ""), second)
        assertEquals(listOf("Total", "", "400", "20", "${inspection.percent / 100.0}", "", "2"), total)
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
