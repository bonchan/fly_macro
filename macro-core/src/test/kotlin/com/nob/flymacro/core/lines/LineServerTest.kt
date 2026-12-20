package com.nob.flymacro.core.lines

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
class LineServerTest {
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
    private val server = LineServer(InetAddress.getByName("127.0.0.1"), library, wrongCodeWaitMs = 50)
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
            ask("GET", "/api/map"),
            ask("GET", "/api/files/a.kml"),
            ask("PUT", "/api/files/b.kml", kml),
            ask("DELETE", "/api/files/a.kml"),
            ask("PUT", "/api/shown?what=lines&on=false"),
        ).map { it.status }
        assertEquals(List(5) { 401 }, closed())
        cookie = "flymacro=guess"
        assertEquals(List(5) { 401 }, closed())
        assertEquals("a.kml", library.map.files.single().name)
        assertTrue(library.map.showLines)

        val wrong = if (server.code == "000000") "111111" else "000000"
        assertEquals(403, ask("POST", "/api/login", wrong).status)
        assertEquals(401, ask("GET", "/api/map").status)
        logIn()
        assertEquals(200, ask("GET", "/api/map").status)
    }

    @Test
    fun `uploads, shows, hides, downloads and deletes`() {
        logIn()
        val path = "/api/files/L%C3%ADnea%20%2B1.kml"
        assertEquals(200, ask("PUT", path, kml).status)
        val file = library.map.files.single()
        assertEquals("Línea +1.kml", file.name)
        val text = ask("GET", "/api/map").text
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

        val second = LineServer(InetAddress.getByName("127.0.0.1"), library)
        assertNotEquals("uses another port", server.url, second.url)
        second.stop()

        server.stop()
        assertThrows(IOException::class.java) { ask("GET", "/") }
    }
}
