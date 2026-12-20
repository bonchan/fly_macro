package com.nob.flymacro.core.web

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder

// The little of HTTP that WebServer needs.

/** What a browser asks for. */
internal class Request(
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
        private const val MAX_HEAD = 16 * 1024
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

internal class Answer(
    private val status: Int,
    private val body: InputStream,
    private val type: String,
    private val headers: Map<String, String> = emptyMap(),
) {
    constructor(status: Int, text: String, type: String = "text/plain; charset=utf-8", headers: Map<String, String> = emptyMap()) :
        this(status, text.encodeToByteArray().inputStream(), type, headers)

    fun send(output: OutputStream) = body.use {
        sendHead(output)
        it.copyTo(output)
        output.flush()
    }

    /** Only the start, for an answer that comes little by little. */
    fun sendHead(output: OutputStream) {
        val all = headers + mapOf(
            "Content-Type" to type,
            "Cache-Control" to "no-store",
            "X-Content-Type-Options" to "nosniff",
            "Connection" to "close",
        )
        val head = "HTTP/1.1 $status -\r\n" + all.map { (name, value) -> "$name: $value\r\n" }.joinToString("") + "\r\n"
        output.write(head.encodeToByteArray())
        output.flush()
    }
}
