package com.nob.flymacro.core.web

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.inspection.Coverage
import com.nob.flymacro.core.inspection.Inspection
import com.nob.flymacro.core.inspection.Inspections
import com.nob.flymacro.core.inspection.Photo
import com.nob.flymacro.core.inspection.Shot
import com.nob.flymacro.core.lines.LineFolder
import com.nob.flymacro.core.lines.LineMap
import com.nob.flymacro.core.lines.UnreadableFile
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Talks to the server as a browser would. */
class WebServerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val root by lazy { File(temporary.root, "lines") }

    private val library = object : LineLibrary {
        private val folder by lazy { LineFolder(root) }

        @Volatile
        override var map = LineMap()

        override fun save(name: String, content: InputStream): String? = try {
            folder.save(name, content)
            map = map.copy(files = folder.load())
            null
        } catch (e: UnreadableFile) {
            e.message
        }

        override fun delete(name: String) {
            folder.delete(name)
            map = map.copy(files = folder.load())
        }

        override fun open(name: String) = folder.find(name)?.inputStream()

        override fun update(change: (LineMap) -> LineMap) {
            map = change(map)
        }
    }
    private var startedWithWaiting = false
    private val inspectionLibrary = object : InspectionLibrary {
        @Volatile
        override var inspections = Inspections()

        override val waitingPhotos get() = inspections.waiting.size
        override val nextCoverage get() = inspections.nextCoverage(isDemo = false)

        override fun create(name: String, coverage: Coverage, withWaiting: Boolean): String? {
            if (library.map.lines.isEmpty()) return "Show the lines first"
            val new = Inspection("${inspections.all.size + 1}", name, 0, false, coverage, library.map.lines)
            startedWithWaiting = withWaiting
            inspections = Inspections(listOf(new) + inspections.all, new.id)
            return null
        }

        override fun use(id: String?) {
            inspections = inspections.copy(currentId = id)
        }

        override fun setCoverage(id: String, coverage: Coverage): String? {
            inspections = inspections.with(inspections.all.first { it.id == id }.copy(coverage = coverage))
            return null
        }

        override fun delete(id: String) {
            inspections = inspections.copy(all = inspections.all.filter { it.id != id })
        }
    }
    private val server = WebServer(InetAddress.getByName("127.0.0.1"), library, inspectionLibrary, wrongCodeWaitMs = 50)
    private var cookie: String? = null

    private val kml = "<kml><Placemark><name>L \"1\"</name><LineString><coordinates>-68,-38 -68.01,-38</coordinates></LineString>" +
        "</Placemark><Placemark><Point><coordinates>-68,-38</coordinates></Point></Placemark></kml>"

    @After
    fun stop() = server.stop()

    private class Reply(val status: Int, val bytes: ByteArray) {
        val text get() = bytes.decodeToString()
    }

    private fun ask(method: String, path: String, body: String? = null): Reply {
        val connection = URI(server.url + path).toURL().openConnection() as HttpURLConnection
        connection.requestMethod = method
        cookie?.let { connection.setRequestProperty("Cookie", it) }
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body.encodeToByteArray()) }
        }
        val status = connection.responseCode
        connection.getHeaderField("Set-Cookie")?.let { cookie = it.substringBefore(';') }
        val stream = if (status < 400) connection.inputStream else connection.errorStream
        return Reply(status, stream?.use { it.readBytes() } ?: ByteArray(0))
    }

    private fun logIn() = assertEquals(200, ask("POST", "/api/login", server.code).status)

    @Test
    fun `needs the code`() {
        val page = ask("GET", "/")
        assertEquals(200, page.status)
        assertTrue(page.text.contains("Type the code"))
        assertFalse("the page must not give it away", page.text.contains(server.code))

        library.save("a.kml", kml.byteInputStream())
        fun closed() = listOf(
            ask("GET", "/api/state"),
            ask("GET", "/api/files/a.kml"),
            ask("PUT", "/api/files/b.kml", kml),
            ask("DELETE", "/api/files/a.kml"),
            ask("PUT", "/api/shown?what=lines&on=false"),
            ask("GET", "/api/changes"),
            ask("POST", "/api/inspections?name=a"),
            ask("GET", "/api/inspections/1/excel"),
        ).map { it.status }
        assertEquals(List(8) { 401 }, closed())
        cookie = "flymacro=guess"
        assertEquals(List(8) { 401 }, closed())
        assertTrue(inspectionLibrary.inspections.all.isEmpty())
        assertEquals("a.kml", library.map.files.single().name)
        assertTrue(library.map.showLines)

        val wrong = if (server.code == "000000") "111111" else "000000"
        assertEquals(403, ask("POST", "/api/login", wrong).status)
        assertEquals(401, ask("GET", "/api/state").status)
        logIn()
        assertEquals(200, ask("GET", "/api/state").status)
    }

    @Test
    fun `uploads, shows, hides, downloads and deletes`() {
        logIn()
        val path = "/api/files/L%C3%ADnea%20%2B1.kml"
        assertEquals(200, ask("PUT", path, kml).status)
        val file = library.map.files.single()
        assertEquals("Línea +1.kml", file.name)
        val text = ask("GET", "/api/state").text
        for (part in listOf("\"name\":\"L \\\"1\\\"\"", "\"count\":1", "\"lengthM\":877")) assertTrue(text, text.contains(part))

        val id = URLEncoder.encode(file.lines.single().id, "UTF-8").replace("+", "%20")
        assertEquals(200, ask("PUT", "/api/shown?what=item&id=$id&on=false").status)
        assertTrue(library.map.lines.isEmpty() && library.map.towers.size == 1)
        ask("PUT", "/api/shown?what=towers&id=&on=false")
        assertTrue(library.map.towers.isEmpty())
        assertEquals(400, ask("PUT", "/api/shown?what=everything").status)

        assertArrayEquals(kml.encodeToByteArray(), ask("GET", path).bytes)
        assertEquals(200, ask("DELETE", path).status)
        assertTrue(library.map.files.isEmpty())
        assertEquals(404, ask("GET", path).status)
    }

    @Test
    fun `starts, changes, exports and deletes inspections`() {
        logIn()
        val unready = ask("POST", "/api/inspections?name=a")
        assertEquals(422 to "Show the lines first", unready.status to unready.text)
        ask("PUT", "/api/files/a.kml", kml)
        assertEquals(200, ask("POST", "/api/inspections?name=Red%20%C3%B1%2F1&photo=35&waiting=true").status)
        val new = inspectionLibrary.inspections.current!!
        assertEquals("Red ñ/1" to Coverage(35.0, 200.0), new.name to new.coverage)
        assertTrue(startedWithWaiting)
        assertEquals(1, new.lines.size)
        ask("POST", "/api/inspections?name=b&photo=-3&span=150")
        assertEquals("the one before instead of a strange value", Coverage(35.0, 150.0), inspectionLibrary.inspections.current!!.coverage)
        assertFalse(startedWithWaiting)

        val photo = Photo(Shot(0, GeoPoint(-38.0, -68.005, 40.0)), new.lines.single().id, 400.0)
        inspectionLibrary.inspections = inspectionLibrary.inspections.with(new.copy(photos = listOf(photo)))
        val text = ask("GET", "/api/state").text
        for (part in listOf("\"percent\":3", "\"doneM\":35", "\"isCurrent\":true", "\"shownLines\":1")) assertTrue(text, text.contains(part))

        ask("PUT", "/api/inspections/1?photo=100")
        assertEquals(11, inspectionLibrary.inspections.all.last().percent)
        ask("PUT", "/api/inspections/1?span=0")
        assertEquals(Coverage(100.0, 0.0), inspectionLibrary.inspections.all.last().coverage)
        assertEquals(400, ask("PUT", "/api/inspections/1?span=much").status)
        ask("PUT", "/api/inspections/1?current=true")
        assertEquals("1", inspectionLibrary.inspections.currentId)
        ask("PUT", "/api/inspections/1?current=false")
        assertEquals(null, inspectionLibrary.inspections.currentId)

        assertEquals("PK", ask("GET", "/api/inspections/1/excel").text.take(2))
        assertTrue(ask("GET", "/api/inspections/1/kml").text.contains("<name>Red ñ/1, 11 %</name>"))
        assertEquals(404, ask("GET", "/api/inspections/9/excel").status)
        assertEquals(200, ask("DELETE", "/api/inspections/1").status)
        assertEquals(listOf("2"), inspectionLibrary.inspections.all.map { it.id })
        assertEquals(404, ask("DELETE", "/api/inspections/1").status)
    }

    /** The next event, as its name and its text. */
    private fun BufferedReader.event(): Pair<String, String> {
        val rows = generateSequence { readLine() }.takeWhile { it.isNotEmpty() }.toList()
        fun value(name: String) = rows.find { it.startsWith("$name: ") }?.removePrefix("$name: ")
        return (value("event") ?: "message") to value("data").orEmpty()
    }

    @Test
    fun `an open page hears about changes and about the end`() {
        logIn()
        val connection = URI(server.url + "/api/changes").toURL().openConnection() as HttpURLConnection
        connection.setRequestProperty("Cookie", cookie)
        connection.readTimeout = 10_000
        val usedNs = server.lastUsedNs
        connection.inputStream.bufferedReader().use { changes ->
            fun shown() = Regex("\"version\":(\\d+)").find(ask("GET", "/api/state").text)!!.groupValues[1]
            assertEquals("message" to shown(), changes.event())

            library.update { it.copy(showTowers = false) }
            val (_, version) = changes.event()
            assertEquals("the page gets what changed", shown(), version)
            inspectionLibrary.use("3")
            assertNotEquals(version, changes.event().second)

            val before = server.lastUsedNs
            assertTrue("a sign of life", changes.event().first == "message")
            assertEquals("an open page is not use", before, server.lastUsedNs)
            assertTrue(before > usedNs)

            server.stop()
            assertEquals("closed" to "", changes.event())
            assertEquals(null, changes.readLine())
        }
    }

    @Test
    fun `refuses files that are no use and keeps the old one`() {
        logIn()
        ask("PUT", "/api/files/a.kml", kml)
        val broken = ask("PUT", "/api/files/a.kml", "hello")
        assertEquals(422, broken.status)
        assertEquals("It is not a valid KML file", broken.text)
        assertEquals("Only KML and KMZ files work", ask("PUT", "/api/files/a.txt", kml).text)
        assertEquals("It has no lines or towers", ask("PUT", "/api/files/b.kml", "<kml/>").text)
        assertEquals(1, library.map.files.single().lines.size)

        assertEquals("a new version", 200, ask("PUT", "/api/files/a.kml", kml.replace("L ", "M ")).status)
        assertEquals("M \"1\"", library.map.files.single().lines.single().name)
        assertEquals("nothing left behind", listOf("a.kml"), root.list()?.toList())
    }

    @Test
    fun `stays inside its folder`() {
        logIn()
        val secret = File(temporary.root, "secret.kml").apply { writeText(kml) }
        for (name in listOf("..%2Fsecret.kml", "..%5Csecret.kml", "%2E%2E%2Fsecret.kml")) {
            assertEquals(name, 404, ask("GET", "/api/files/$name").status)
            ask("DELETE", "/api/files/$name")
        }
        assertEquals(404, ask("GET", "/api/files/../../secret.kml").status)
        assertTrue(secret.exists())

        ask("PUT", "/api/files/..%2F..%2Fup.kml", kml)
        ask("PUT", "/api/files/.hidden.kml", kml)
        assertEquals(listOf("hidden.kml", "up.kml"), root.list()?.sorted())
    }

    @Test
    fun `does not keep half a file`() {
        logIn()
        Socket("127.0.0.1", URI(server.url).port).use {
            val head = "PUT /api/files/half.kml HTTP/1.1\r\nCookie: $cookie\r\nContent-Length: ${kml.length + 1}\r\n\r\n"
            it.getOutputStream().write((head + kml).encodeToByteArray())
            it.shutdownOutput()
            assertEquals("no answer", -1, it.getInputStream().read())
        }
        assertTrue(library.map.files.isEmpty())
    }

    @Test
    fun `survives nonsense, and ends when told`() {
        val negative = "GET / HTTP/1.1\r\nContent-Length: -5\r\n\r\n"
        for (nonsense in listOf("hello\r\n\r\n", "GET /%zz HTTP/1.1\r\n\r\n", negative, "")) {
            Socket("127.0.0.1", URI(server.url).port).use {
                it.getOutputStream().write(nonsense.encodeToByteArray())
                it.shutdownOutput()
                it.getInputStream().readBytes()
            }
        }
        assertEquals(200, ask("GET", "/").status)

        val second = WebServer(InetAddress.getByName("127.0.0.1"), library, inspectionLibrary)
        assertNotEquals("uses another port", server.url, second.url)
        second.stop()

        server.stop()
        assertThrows(IOException::class.java) { ask("GET", "/") }
    }
}
