package com.nob.flymacro.core.web

import com.nob.flymacro.core.inspection.Coverage
import com.nob.flymacro.core.inspection.Inspection
import com.nob.flymacro.core.inspection.Inspections
import com.nob.flymacro.core.inspection.toExcel
import com.nob.flymacro.core.inspection.toKml
import com.nob.flymacro.core.lines.LineFile
import com.nob.flymacro.core.lines.LineMap
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The files that [WebServer] lets another computer manage. It is called from several threads. */
interface LineLibrary {
    val map: LineMap

    /** Returns why the file is no use, or null. */
    fun save(name: String, content: InputStream): String?
    fun delete(name: String)

    /** The file as it was uploaded, or null if there is none. */
    fun open(name: String): InputStream?
    fun update(change: (LineMap) -> LineMap)
}

/** The inspections that [WebServer] lets another computer manage. It is called from several threads. */
interface InspectionLibrary {
    val inspections: Inspections

    /** How many photos a new one can start with, because they were taken when no inspection could get them. */
    val waitingPhotos: Int

    /** What to offer for a new one. */
    val nextCoverage: Coverage

    /** Starts one with the lines that the map shows, and maybe the waiting photos. Returns why it could not, or null. */
    fun create(name: String, coverage: Coverage, withWaiting: Boolean): String?

    /** Gives the photos to this one from now on, or to none. */
    fun use(id: String?)

    /** Returns why it could not, or null. */
    fun setCoverage(id: String, coverage: Coverage): String?
    fun delete(id: String)
}

/**
 * A small web page to manage the files and inspections from another computer on the same network. It runs from when it is
 * created until [stop]. To get in, the pilot types the [code] that the controller shows. The network itself can read what
 * is sent.
 *
 * @param address the controller's own, so that it only answers on that network
 */
class WebServer(
    address: InetAddress,
    private val library: LineLibrary,
    private val inspections: InspectionLibrary,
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

    private val stopping = CountDownLatch(1)
    private val clients = ConcurrentHashMap<Socket, Boolean>()
    private val threads = ThreadPoolExecutor(0, MAX_CLIENTS, 10, TimeUnit.SECONDS, SynchronousQueue()) {
        Thread(it, "web-server").apply { isDaemon = true }
    }

    init {
        thread(name = "web-server", isDaemon = true) {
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

    /** Nobody new gets in, and the open pages hear that it is over. */
    fun stop() {
        stopping.countDown()
        close(socket)
        thread(name = "web-server", isDaemon = true) {
            threads.shutdown()
            threads.awaitTermination(GOODBYE_MS, TimeUnit.MILLISECONDS)
            clients.keys.forEach(::close)
        }
    }

    private fun close(open: Closeable) {
        try {
            open.close()
        } catch (_: IOException) {
            // Closed anyway.
        }
    }

    private fun serve(client: Socket) {
        clients[client] = true
        try {
            client.use {
                if (socket.isClosed) return
                it.soTimeout = SILENCE_MS
                val request = Request.read(it.getInputStream().buffered()) ?: return
                lastUsedNs = System.nanoTime()
                if (request.path == listOf("api", "changes") && isInside(request)) return tellChanges(it.getOutputStream())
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
        if (!isInside(request)) return Answer(401, "Type the code first")
        if (path.getOrNull(1) == "inspections") return answerAboutInspections(request)

        val fileName = path.getOrNull(2).takeIf { path.size == 3 && path[1] == "files" }
        return when {
            method == "GET" && path == listOf("api", "state") -> Answer(200, json(state()), "application/json")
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

    private fun answerAboutInspections(request: Request): Answer {
        val method = request.method
        val photoM = request.query["photo"]?.toDoubleOrNull()?.takeIf { it in Coverage.PHOTO_M }
        val spanM = request.query["span"]?.toDoubleOrNull()?.takeIf { it in Coverage.SPAN_M }
        fun changed(old: Coverage) = Coverage(photoM ?: old.photoM, spanM ?: old.spanM)
        if (request.path.size == 2 && method == "POST") {
            val name = request.query["name"].orEmpty()
            val withWaiting = request.query["waiting"] == "true"
            return done(inspections.create(name, changed(inspections.nextCoverage), withWaiting))
        }

        val inspection = inspections.inspections.all.find { it.id == request.path.getOrNull(2) }
            ?: return Answer(404, "That inspection does not exist any more")
        val what = request.path.getOrNull(3)
        return when {
            method == "GET" && what == "excel" -> download("${inspection.name}.xlsx", inspection.toExcel().inputStream())
            method == "GET" && what == "kml" -> download("${inspection.name}.kml", inspection.toKml().byteInputStream())
            what != null -> Answer(404, "Not found")
            method == "DELETE" -> done { inspections.delete(inspection.id) }
            method == "PUT" && (photoM != null || spanM != null) ->
                done(inspections.setCoverage(inspection.id, changed(inspection.coverage)))
            method == "PUT" && "current" in request.query ->
                done { inspections.use(inspection.id.takeIf { request.query["current"] == "true" }) }
            else -> Answer(400, "Bad request")
        }
    }

    private fun done(problem: String?) = if (problem == null) Answer(200, "") else Answer(422, problem)

    private fun done(run: () -> Unit): Answer {
        run()
        return Answer(200, "")
    }

    private fun isInside(request: Request) = isSame(request.cookie(COOKIE), ticket)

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
        val page = WebServer::class.java.getResourceAsStream("page.html") ?: return Answer(404, "The page is missing")
        // Only what is in the page itself may run, and only in a window of its own.
        val policy = "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; " +
            "frame-ancestors 'none'; base-uri 'none'; form-action 'none'"
        return Answer(200, page, "text/html; charset=utf-8", mapOf("Content-Security-Policy" to policy))
    }

    private fun download(name: String, content: InputStream): Answer {
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        return Answer(200, content, "application/octet-stream", mapOf("Content-Disposition" to "attachment; filename*=UTF-8''$encoded"))
    }

    //region What the page shows

    private var countedMap: LineMap? = null
    private var countedInspections: Inspections? = null
    private var changes = 0

    /** Goes up with every change, so a page knows whether it shows the latest. */
    @Synchronized
    private fun version(): Int {
        val map = library.map
        val inspections = inspections.inspections
        if (map !== countedMap || inspections !== countedInspections) changes++
        countedMap = map
        countedInspections = inspections
        return changes
    }

    /**
     * Tells a page when there is something new, and when this ends. The page takes a long silence for a lost connection.
     * See "server-sent events": the browser calls it EventSource.
     */
    private fun tellChanges(output: OutputStream) {
        Answer(200, "", "text/event-stream").sendHead(output)
        var told = -1
        var quietMs = 0L
        do {
            val version = version()
            if (version != told || quietMs >= SIGN_OF_LIFE_MS) {
                output.write("data: $version\n\n".encodeToByteArray())
                output.flush()
                told = version
                quietMs = 0
            }
            quietMs += CHECK_MS
        } while (!stopping.await(CHECK_MS, TimeUnit.MILLISECONDS))
        output.write("event: closed\ndata: \n\n".encodeToByteArray())
        output.flush()
    }

    private fun state(): Map<String, Any?> {
        val version = version()
        val map = library.map
        val waitingPhotos = inspections.waitingPhotos
        val nextCoverage = inspections.nextCoverage
        val inspections = inspections.inspections
        return mapOf(
            "version" to version,
            "showLines" to map.showLines,
            "showTowers" to map.showTowers,
            "shownLines" to map.lines.size,
            "files" to map.files.map { describe(it, map) },
            "waitingPhotos" to waitingPhotos,
            "nextPhotoM" to nextCoverage.photoM,
            "nextSpanM" to nextCoverage.spanM,
            "inspections" to inspections.all.map { describe(it, isCurrent = it.id == inspections.currentId) },
        )
    }

    private fun describe(file: LineFile, map: LineMap) = mapOf(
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

    private fun describe(inspection: Inspection, isCurrent: Boolean) = mapOf(
        "id" to inspection.id,
        "name" to inspection.name,
        "createdMs" to inspection.createdMs,
        "isDemo" to inspection.isDemo,
        "isCurrent" to isCurrent,
        "photoM" to inspection.coverage.photoM,
        "spanM" to inspection.coverage.spanM,
        "photos" to inspection.photos.size,
        "lengthM" to inspection.lengthM.toInt(),
        "doneM" to inspection.doneM.toInt(),
        "percent" to inspection.percent,
        "lines" to inspection.progress.map {
            mapOf(
                "name" to it.line.name,
                "folder" to it.line.folder,
                "lengthM" to it.line.lengthM.toInt(),
                "percent" to it.percent,
                "towers" to it.towers,
                "photos" to it.photos.size,
            )
        },
    )

    //endregion

    private companion object {
        const val COOKIE = "flymacro"
        const val CODE_DIGITS = 6
        const val MAX_CLIENTS = 16
        const val MAX_UPLOAD = 50L * 1024 * 1024
        const val SILENCE_MS = 15_000

        /** How fast the page shows a change made on the controller, and how often it hears something at all. */
        const val CHECK_MS = 300L
        const val SIGN_OF_LIFE_MS = 3000L
        const val GOODBYE_MS = 500L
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
