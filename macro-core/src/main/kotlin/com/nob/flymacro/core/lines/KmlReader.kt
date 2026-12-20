package com.nob.flymacro.core.lines

import com.nob.flymacro.core.drone.GeoPoint
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

/** The message is for the pilot. */
class UnreadableFile(message: String) : Exception(message)

/** Reads the lines (LineString) and towers (Point) of a KML or KMZ file. Other shapes are ignored. */
object KmlReader {
    /** A KMZ is compressed: a small one could fill the memory. */
    private const val MAX_BYTES = 50L * 1024 * 1024

    /** @throws UnreadableFile if it is not a KML or KMZ, or makes no sense */
    fun read(name: String, content: InputStream): LineFile {
        val handler = KmlHandler(name)
        try {
            // Off, because some programs use prefixes such as "gx:" without declaring them.
            val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = false }
            val reader = factory.newSAXParser().xmlReader
            reader.contentHandler = handler
            reader.errorHandler = handler
            reader.entityResolver = handler
            reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
            reader.parse(InputSource(Limited(kmlIn(content))))
        } catch (e: SAXException) {
            throw e.exception as? UnreadableFile ?: UnreadableFile("It is not a valid KML file")
        } catch (e: IOException) {
            throw UnreadableFile("It is damaged, or not a KML file")
        } catch (e: OutOfMemoryError) {
            throw UnreadableFile("It is too big")
        }
        return LineFile(name, handler.lines, handler.towers)
    }

    /** A KMZ is a zip with a KML inside. */
    private fun kmlIn(content: InputStream): InputStream {
        val input = BufferedInputStream(content)
        input.mark(2)
        val isZip = input.read() == 'P'.code && input.read() == 'K'.code
        input.reset()
        if (!isZip) return input

        val zip = ZipInputStream(input)
        while (true) {
            val entry = zip.nextEntry ?: throw UnreadableFile("There is no KML file inside")
            if (entry.name.endsWith(".kml", ignoreCase = true) && !entry.name.startsWith("__MACOSX")) return zip
        }
    }

    private class Limited(input: InputStream) : FilterInputStream(input) {
        private var left = MAX_BYTES

        override fun read(): Int = super.read().also { if (it >= 0) count(1) }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            super.read(buffer, offset, length).also { if (it > 0) count(it) }

        private fun count(bytes: Int) {
            left -= bytes
            if (left < 0) throw UnreadableFile("It is too big")
        }
    }
}

private class KmlHandler(private val fileName: String) : DefaultHandler2() {
    val lines = mutableListOf<PowerLine>()
    val towers = mutableListOf<Tower>()

    /** The elements around the one being read, and the names of the folders among them. */
    private val parents = ArrayList<String>()
    private val folders = ArrayList<String?>()
    private val text = StringBuilder()
    private val idsInUse = HashSet<String>()

    private var placemark = ""
    private var heightsAre = ""
    private var points = emptyList<GeoPoint>()
    private var everyPointHasHeight = false
    private val shapes = mutableListOf<() -> Unit>()

    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
        val element = nameOf(localName, qName)
        parents += element
        text.setLength(0)
        when (element) {
            "Folder" -> folders += null
            "Placemark" -> placemark = ""
            "LineString", "Point" -> {
                heightsAre = ""
                points = emptyList()
            }
        }
    }

    override fun characters(characters: CharArray, start: Int, length: Int) {
        text.append(characters, start, length)
    }

    override fun endElement(uri: String?, localName: String?, qName: String?) {
        val element = nameOf(localName, qName)
        parents.removeAt(parents.lastIndex)
        val parent = parents.lastOrNull()
        when (element) {
            "name" -> when (parent) {
                "Placemark" -> placemark = textOnOneLine()
                "Folder" -> folders[folders.lastIndex] = textOnOneLine().ifEmpty { null }
            }
            "altitudeMode" -> heightsAre = textOnOneLine()
            "coordinates" -> if (parent == "LineString" || parent == "Point") readCoordinates()
            // The name of a placemark may come after its shape, so they wait for its end.
            "LineString" -> points.let { if (it.size > 1) addLine(it, heightsAre == "absolute" && everyPointHasHeight) }
            "Point" -> points.firstOrNull()?.let { point ->
                shapes += { towers += Tower(placemark.ifEmpty { "Tower" }, point.latitude, point.longitude) }
            }
            "Placemark" -> {
                shapes.forEach { add -> add() }
                shapes.clear()
            }
            "Folder" -> folders.removeAt(folders.lastIndex)
        }
        text.setLength(0)
    }

    private fun nameOf(localName: String?, qName: String?) =
        (if (qName.isNullOrEmpty()) localName.orEmpty() else qName).substringAfter(':')

    private fun textOnOneLine() = text.trim().replace(SPACES, " ")

    /** Other modes are measured from the ground, which the drone does not know, so those heights are no use. */
    private fun addLine(points: List<GeoPoint>, hasHeights: Boolean) {
        shapes += {
            val folder = folders.lastOrNull { it != null }
            val name = placemark.ifEmpty { "Line" }
            val names = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name ($it)" }
            val freeName = names.first { idsInUse.add("line:$fileName/${folder.orEmpty()}/$it") }
            val id = "line:$fileName/${folder.orEmpty()}/$freeName"
            lines += PowerLine(id, freeName, folder, points, hasHeights && points.any { it.heightM != 0.0 })
        }
    }

    /** Longitude, latitude and maybe height, separated by commas. Some programs add spaces after the commas. */
    private fun readCoordinates() {
        everyPointHasHeight = true
        points = text.trim().replace(AROUND_COMMA, ",").split(SPACES).filter { it.isNotEmpty() }.map { place ->
            val numbers = place.split(',').map { it.toDoubleOrNull() ?: wrongCoordinates() }
            val longitude = numbers[0]
            val latitude = numbers.getOrNull(1) ?: wrongCoordinates()
            val heightM = numbers.getOrNull(2)
            if (heightM == null) everyPointHasHeight = false
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || heightM?.isFinite() == false) wrongCoordinates()
            GeoPoint(latitude, longitude, heightM ?: 0.0)
        }
    }

    private fun wrongCoordinates(): Nothing =
        throw SAXException(UnreadableFile("“${placemark.ifEmpty { "A placemark" }}” has wrong coordinates"))

    /** A KML never has one, and it could be used to make the app read other files or run out of memory. */
    override fun startDTD(name: String?, publicId: String?, systemId: String?): Unit =
        throw SAXException(UnreadableFile("It is not a valid KML file"))

    private companion object {
        val SPACES = Regex("\\s+")
        val AROUND_COMMA = Regex("\\s*,\\s*")
    }
}
