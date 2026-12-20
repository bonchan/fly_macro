package com.nob.flymacro.core.lines

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** What [LineServer] lets another computer manage. It is called from several threads. */
interface LineLibrary {
    val map: LineMap

    /** Returns why the file is no use, or null. */
    fun save(name: String, content: InputStream): String?
    fun delete(name: String)

    /** The file as it was uploaded, or null if there is none. */
    fun open(name: String): InputStream?
    fun update(change: (LineMap) -> LineMap)
}

/**
 * A small web page to manage the files from another computer on the same network. It runs from when it is created until
 * [stop]. To get in, the pilot types the [code] that the controller shows. The network itself can read what is sent.
 *
 * @param address the controller's own, so that it only answers on that network
 */
class LineServer(
    address: InetAddress,
    private val library: LineLibrary,
    private val wrongCodeWaitMs: Long = 1000,
) {
    private val socket: ServerSocket = open(address)
    val url = "http://${address.hostAddress}:${socket.localPort}"
    val code: String = (1..CODE_DIGITS).joinToString("") { random.nextInt(10).toString() }

    /** When a computer last asked for something, from [System.nanoTime]. */
    @Volatile
    var lastUsedNs = System.nanoTime()
        private set

    /** The browser keeps it after typing the code. */
    private val ticket = (1..4).joinToString("") { random.nextLong().toString(16) }
    private val wrongCode = Any()

    private val clients = ConcurrentHashMap<Socket, Boolean>()
    private val threads = ThreadPoolExecutor(0, MAX_CLIENTS, 10, TimeUnit.SECONDS, SynchronousQueue()) {
        Thread(it, "line-server").apply { isDaemon = true }
    }

    init {
        thread(name = "line-server", isDaemon = true) {
            while (!socket.isClosed) {
                try {
                    val client = socket.accept()
                    try {
                        threads.execute { serve(client) }
                    } catch (_: RejectedExecutionException) {
                        client.close()
                    }
                } catch (_: IOException) {
                    // Closed by stop(), or a client that left at once.
                }
            }
        }
    }

    fun stop() {
        for (open in listOf(socket) + clients.keys) {
            try {
                open.close()
            } catch (_: IOException) {
                // Closed anyway.
            }
        }
        threads.shutdownNow()
    }

    private fun serve(client: Socket) {
        clients[client] = true
        try {
            client.use {
                if (socket.isClosed) return
                it.soTimeout = SILENCE_MS
                val request = Request.read(it.getInputStream().buffered()) ?: return
                lastUsedNs = System.nanoTime()
                val answer = try {
                    answer(request)
                } catch (_: IllegalArgumentException) {
                    Answer(400, "Bad request")
                }
                answer.send(it.getOutputStream())
                lastUsedNs = System.nanoTime()
            }
        } catch (_: Exception) {
            // Usually the browser left, and then an upload that did not finish is not kept. Whatever it was, the browser
            // gets no answer and the app goes on: it must not close because of this page.
        } finally {
            clients.remove(client)
        }
    }

    private fun answer(request: Request): Answer {
        val path = request.path
        val method = request.method
        if (method == "GET" && path == listOf("")) return page()
        if (path.firstOrNull() != "api") return Answer(404, "Not found")
        if (method == "POST" && path == listOf("api", "login")) return login(request)
        if (!isSame(request.cookie(COOKIE), ticket)) return Answer(401, "Type the code first")

        val fileName = path.getOrNull(2).takeIf { path.size == 3 && path[1] == "files" }
        return when {
            method == "GET" && path == listOf("api", "map") -> Answer(200, json(library.map), "application/json")
            method == "PUT" && path == listOf("api", "shown") -> show(request)
            method == "PUT" && fileName != null -> when {
                request.length > MAX_UPLOAD -> Answer(413, "It is too big")
                else -> library.save(fileName, request.body)?.let { Answer(422, it) } ?: Answer(200, "")
            }
            method == "DELETE" && fileName != null -> {
                library.delete(fileName)
                Answer(200, "")
            }
            method == "GET" && fileName != null -> library.open(fileName)?.let { download(fileName, it) } ?: Answer(404, "Not found")
            else -> Answer(404, "Not found")
        }
    }

    private fun login(request: Request): Answer {
        if (request.length > 100) return Answer(400, "Bad request")
        if (!isSame(request.body.readBytes().decodeToString().trim(), code)) {
            // One at a time and slowly, so nobody can try them all.
            synchronized(wrongCode) { Thread.sleep(wrongCodeWaitMs) }
            return Answer(403, "Wrong code")
        }
        return Answer(200, "", headers = mapOf("Set-Cookie" to "$COOKIE=$ticket; Path=/; HttpOnly; SameSite=Strict"))
    }

    private fun isSame(given: String?, expected: String) =
        given != null && MessageDigest.isEqual(given.encodeToByteArray(), expected.encodeToByteArray())

    /** Hides or shows a type ("lines" or "towers"), everything in a "file", or one "item". */
    private fun show(request: Request): Answer {
        val shown = request.query["on"] == "true"
        val id = request.query["id"].orEmpty()
        library.update {
            when (request.query["what"]) {
                "lines" -> it.copy(showLines = shown)
                "towers" -> it.copy(showTowers = shown)
                "file" -> it.showFile(id, shown)
                "item" -> it.show(id, shown)
                else -> throw IllegalArgumentException("Show what?")
            }
        }
        return Answer(200, "")
    }

    private fun page(): Answer {
        val page = LineServer::class.java.getResourceAsStream("page.html") ?: return Answer(404, "The page is missing")
        // Only what is in the page itself may run, and only in a window of its own.
        val policy = "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; " +
            "frame-ancestors 'none'; base-uri 'none'; form-action 'none'"
        return Answer(200, page, "text/html; charset=utf-8", mapOf("Content-Security-Policy" to policy))
    }

    private fun download(name: String, content: InputStream): Answer {
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        return Answer(200, content, "application/octet-stream", mapOf("Content-Disposition" to "attachment; filename*=UTF-8''$encoded"))
    }

    private fun json(map: LineMap): String = json(
        mapOf(
            "showLines" to map.showLines,
            "showTowers" to map.showTowers,
            "files" to map.files.map { file ->
                mapOf(
                    "name" to file.name,
                    "problem" to file.problem,
                    "canDelete" to file.canDelete,
                    "shown" to map.isAllShown(file),
                    "towers" to mapOf("id" to file.towersId, "count" to file.towers.size, "shown" to (file.towersId !in map.hidden)),
                    "lines" to file.lines.map { line ->
                        mapOf(
                            "id" to line.id,
                            "name" to line.name,
                            "folder" to line.folder,
                            "lengthM" to line.lengthM.toInt(),
                            "hasHeights" to line.hasHeights,
                            "shown" to (line.id !in map.hidden),
                            "selected" to (line.id == map.selected?.id),
                        )
                    },
                )
            },
        ),
    )

    private fun json(value: Any?): String = when (value) {
        is Map<*, *> -> value.entries.joinToString(",", "{", "}") { (key, inside) -> "${json(key)}:${json(inside)}" }
        is List<*> -> value.joinToString(",", "[", "]") { json(it) }
        is String -> buildString {
            append('"')
            for (letter in value) {
                when {
                    letter == '"' || letter == '\\' -> append('\\').append(letter)
                    letter < ' ' -> append("\\u00").append(letter.code.toString(16).padStart(2, '0'))
                    else -> append(letter)
                }
            }
            append('"')
        }
        else -> value.toString()
    }

    private class Request(
        val method: String,
        val path: List<String>,
        val query: Map<String, String>,
        private val headers: Map<String, String>,
        val length: Long,
        val body: InputStream,
    ) {
        fun cookie(name: String): String? = headers["cookie"]?.split(';')
            ?.map { it.trim() }?.find { it.startsWith("$name=") }?.substringAfter('=')

        companion object {
            /** Null if it is not HTTP, or the browser opened a connection and said nothing. */
            fun read(input: InputStream): Request? {
                val head = ByteArrayOutputStream()
                var lastFour = 0
                while (lastFour != EMPTY_LINE) {
                    val byte = input.read()
                    if (byte < 0 || head.size() > MAX_HEAD) return null
                    head.write(byte)
                    lastFour = (lastFour shl 8) or byte
                }
                val rows = head.toByteArray().decodeToString().trim().split("\r\n")
                val (method, target) = rows.first().split(' ').takeIf { it.size == 3 } ?: return null
                val headers = rows.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                val length = headers["content-length"]?.toLongOrNull()?.takeIf { it >= 0 } ?: 0
                return try {
                    Request(
                        method,
                        target.substringBefore('?').removePrefix("/").split('/').map(::decode),
                        target.substringAfter('?', "").split('&').associate {
                            decode(it.substringBefore('=')) to decode(it.substringAfter('=', ""))
                        },
                        headers, length, Body(input, length),
                    )
                } catch (_: IllegalArgumentException) {
                    null
                }
            }

            /** The page writes a space as %20, so a plus is just a plus. */
            private fun decode(text: String): String = URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")

            /** The end of the headers: two line breaks, as four bytes. */
            private const val EMPTY_LINE = 0x0d0a0d0a
        }
    }

    /** Ends after [left] bytes, and fails if the connection ends before: half a file must not look like a whole one. */
    private class Body(private val input: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (left == 0L) return -1
            val count = input.read(buffer, offset, minOf(length.toLong(), left).toInt())
            if (count < 0) throw EOFException("The connection ended")
            left -= count
            return count
        }
    }

    private class Answer(
        private val status: Int,
        private val body: InputStream,
        private val type: String,
        private val headers: Map<String, String> = emptyMap(),
    ) {
        constructor(status: Int, text: String, type: String = "text/plain; charset=utf-8", headers: Map<String, String> = emptyMap()) :
            this(status, text.encodeToByteArray().inputStream(), type, headers)

        fun send(output: OutputStream) = body.use {
            val all = headers + mapOf(
                "Content-Type" to type,
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff",
                "Connection" to "close",
            )
            val head = "HTTP/1.1 $status -\r\n" + all.map { (name, value) -> "$name: $value\r\n" }.joinToString("") + "\r\n"
            output.write(head.encodeToByteArray())
            it.copyTo(output)
            output.flush()
        }
    }

    private companion object {
        const val COOKIE = "flymacro"
        const val CODE_DIGITS = 6
        const val MAX_CLIENTS = 16
        const val MAX_HEAD = 16 * 1024
        const val MAX_UPLOAD = 50L * 1024 * 1024
        const val SILENCE_MS = 15_000
        const val FIRST_PORT = 8080

        val random = SecureRandom()

        /** Always the same port if it is free, so the address is easy to remember. */
        fun open(address: InetAddress): ServerSocket {
            for (port in FIRST_PORT until FIRST_PORT + 10) {
                try {
                    return ServerSocket(port, 50, address)
                } catch (_: IOException) {
                    // Another app uses it.
                }
            }
            return ServerSocket(0, 50, address)
        }
    }
}
