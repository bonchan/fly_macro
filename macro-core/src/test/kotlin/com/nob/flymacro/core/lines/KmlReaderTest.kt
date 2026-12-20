package com.nob.flymacro.core.lines

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KmlReaderTest {
    private fun read(content: String, name: String = "test.kml") = KmlReader.read(name, content.byteInputStream())

    private fun kml(inside: String) =
        """<?xml version="1.0" encoding="UTF-8"?><kml xmlns="http://www.opengis.net/kml/2.2"><Document>$inside</Document></kml>"""

    private fun line(name: String, coordinates: String, mode: String = "") = "<Placemark><name>$name</name><LineString>" +
        "$mode<coordinates>$coordinates</coordinates></LineString></Placemark>"

    private fun problem(content: String) = assertThrows(UnreadableFile::class.java) { read(content) }.message

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, content) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.encodeToByteArray())
            }
        }
        return bytes.toByteArray()
    }

    @Test
    fun `reads lines and towers with their folders`() {
        val file = read(
            kml(
                "<name>Network</name><Folder><name>LAT 132 kV</name>" +
                    line("Tramo 1", "\n  -68.06,-38.95,0\n  -68.05,-38.95,0 -68.04,-38.94,0\n") +
                    "<Folder><name>Torres</name>" +
                    "<Placemark><name>T-1</name><ExtendedData><Data name=\"x\"><name>not this</name></Data></ExtendedData>" +
                    "<Point><coordinates>-68.06,-38.95,0</coordinates></Point></Placemark>" +
                    "<Placemark><Point><coordinates>-68.05,-38.95</coordinates></Point></Placemark></Folder>" +
                    line("Tramo 2", "-68,-38 -68.1,-38.1") + "</Folder>" +
                    "<Placemark><name>Field</name><Polygon><outerBoundaryIs><LinearRing><coordinates>1,1 2,2 3,3 1,1" +
                    "</coordinates></LinearRing></outerBoundaryIs></Polygon></Placemark>",
            ),
        )
        assertEquals(listOf("Tramo 1", "Tramo 2"), file.lines.map { it.name })
        assertEquals(listOf("LAT 132 kV", "LAT 132 kV"), file.lines.map { it.folder })
        assertEquals(listOf("T-1", "Tower"), file.towers.map { it.name })
        assertEquals(-38.94, file.lines[0].points[2].latitude, 0.0)
        assertEquals(-68.04, file.lines[0].points[2].longitude, 0.0)
        assertEquals(2275.0, file.lines[0].lengthM, 15.0)
    }

    @Test
    fun `only trusts heights above sea level`() {
        fun hasHeights(mode: String?, coordinates: String): Boolean {
            val element = if (mode == null) "" else "<altitudeMode>$mode</altitudeMode>"
            return read(kml(line("a", coordinates, element))).lines.single().hasHeights
        }
        assertTrue(hasHeights("absolute", "-68,-38,301.5 -68.1,-38,310"))
        assertFalse("not said", hasHeights(null, "-68,-38,301.5 -68.1,-38,310"))
        assertFalse("from the ground", hasHeights("relativeToGround", "-68,-38,28 -68.1,-38,28"))
        assertFalse("one is missing", hasHeights("absolute", "-68,-38,301.5 -68.1,-38"))
        assertFalse("never filled in", hasHeights("absolute", "-68,-38,0 -68.1,-38,0"))
    }

    @Test
    fun `gives lines with the same name their own id`() {
        val shape = "<LineString><coordinates>1,1 2,2</coordinates></LineString>"
        val file = read(
            kml(
                line("A", "1,1 2,2") +
                    "<Placemark><MultiGeometry>$shape$shape</MultiGeometry><name>A</name></Placemark>" +
                    "<Folder><name>F</name>" + line("A", "1,1 2,2") + "</Folder>",
            ),
        )
        assertEquals(listOf("A", "A (2)", "A (3)", "A"), file.lines.map { it.name })
        assertEquals(4, file.lines.map { it.id }.toSet().size)
    }

    @Test
    fun `reads what other programs write`() {
        val file = read(
            "\uFEFF<kml:kml><kml:Placemark><kml:name><![CDATA[Línea & más]]></kml:name>" +
                "<gx:balloonVisibility>1</gx:balloonVisibility>" +
                "<kml:LineString><kml:coordinates>-68.0, -38.0, 5\r\n-68.1, -38.1, 5</kml:coordinates></kml:LineString>" +
                "</kml:Placemark></kml:kml>",
        )
        assertEquals("Línea & más", file.lines.single().name)
        assertEquals(2, file.lines.single().points.size)
        assertTrue("shapes without points", read(kml(line("a", "") + line("b", "1,1"))).lines.isEmpty())
    }

    @Test
    fun `reads the KML inside a KMZ`() {
        val bytes = zip("images/tower.png" to "no", "__MACOSX/._doc.kml" to "no", "doc.KML" to kml(line("a", "1,1 2,2")))
        assertEquals("a", KmlReader.read("test.kmz", bytes.inputStream()).lines.single().name)
        for (bad in listOf(zip("a.txt" to "a"), bytes.copyOf(bytes.size / 3))) {
            assertThrows(UnreadableFile::class.java) { KmlReader.read("test.kmz", bad.inputStream()) }
        }
    }

    @Test
    fun `says what is wrong`() {
        assertEquals("It is not a valid KML file", problem("hello"))
        assertEquals("It is not a valid KML file", problem(""))
        assertEquals("It is not a valid KML file", problem(kml(line("a", "1,1 2,2")).dropLast(12)))
        assertEquals("“a” has wrong coordinates", problem(kml(line("a", "1,1 2,x"))))
        assertEquals("“a” has wrong coordinates", problem(kml(line("a", "-38.9,-168.0 -38.8,-168.0"))))
        assertEquals("“a” has wrong coordinates", problem(kml(line("a", "1 2"))))
        assertEquals("“a” has wrong coordinates", problem(kml(line("a", "NaN,1 2,2"))))
    }

    @Test
    fun `does not open other files or fill the memory`() {
        val secret = File.createTempFile("secret", ".txt").apply {
            writeText("secret")
            deleteOnExit()
        }
        val outside = "<!DOCTYPE kml [<!ENTITY x SYSTEM \"${secret.toURI()}\">]>"
        val repeats = "<!DOCTYPE kml [<!ENTITY a \"aaaa\"><!ENTITY x \"&a;&a;\">]>"
        for (start in listOf(outside, repeats)) {
            assertEquals("It is not a valid KML file", problem("$start<kml><Placemark><name>&x;</name></Placemark></kml>"))
        }

        val huge = ByteArrayOutputStream()
        ZipOutputStream(huge).use { zip ->
            zip.putNextEntry(ZipEntry("doc.kml"))
            zip.write("<kml>".encodeToByteArray())
            val comment = "<!--${" ".repeat(1024 * 1024)}-->".encodeToByteArray()
            repeat(60) { zip.write(comment) }
        }
        assertTrue("small to send", huge.size() < 200_000)
        val tooBig = assertThrows(UnreadableFile::class.java) { KmlReader.read("a.kmz", huge.toByteArray().inputStream()) }
        assertEquals("It is too big", tooBig.message)
    }
}
