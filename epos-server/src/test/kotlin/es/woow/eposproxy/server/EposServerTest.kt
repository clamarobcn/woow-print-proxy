// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

import java.io.File
import java.io.IOException
import java.net.Socket
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Habla con el servidor por un socket, para controlar cada byte de la petición. */
class EposServerTest {
    private val testData = File(System.getProperty("testdata"))
    private val printer = FakePrinter()
    private val queue = PrintQueue(printer)
    private val journal = RequestJournal()
    private var target: JobPrinter = queue
    private val limits = HttpServer.Limits(maxBodyBytes = 100_000, readTimeoutMs = 2_000)
    private val server = HttpServer.start(0, allInterfaces = false, limits = limits, handler = router())

    private fun router() = EposRouter(JobPrinter { target.print(it) }, journal)

    private class Reply(val status: Int, val headers: Map<String, String>, val body: String)

    @After
    fun tearDown() {
        server.close()
        queue.close()
    }

    private fun exchange(request: ByteArray): Reply? = Socket("127.0.0.1", server.port).use { socket ->
        socket.soTimeout = 5_000
        socket.getOutputStream().apply {
            write(request)
            flush()
        }
        val text = String(socket.getInputStream().readBytes(), Charsets.ISO_8859_1)
        if (text.isEmpty()) return null
        val (head, body) = text.removePrefix("HTTP/1.1 100 Continue\r\n\r\n").split("\r\n\r\n", limit = 2)
        val lines = head.split("\r\n")
        val headers = lines.drop(1).associate { it.substringBefore(": ") to it.substringAfter(": ") }
        assertEquals("CORS on every response", "*", headers["Access-Control-Allow-Origin"])
        Reply(lines[0].split(' ')[1].toInt(), headers, body)
    }

    private fun send(method: String, path: String, body: ByteArray = ByteArray(0), vararg headers: String): Reply {
        val head = buildString {
            append("$method $path HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: ${body.size}\r\n")
            headers.forEach { append(it).append("\r\n") }
            append("\r\n")
        }
        return exchange(head.toByteArray() + body)!!
    }

    private fun assertEpos(reply: Reply, success: Boolean, code: String) {
        assertEquals(200, reply.status)
        assertEquals("application/xml", reply.headers["Content-Type"])
        assertEquals(
            """<?xml version="1.0" encoding="UTF-8"?><response success="$success" code="$code" status=""></response>""",
            reply.body
        )
    }

    private val cut = "<epos-print><cut/></epos-print>".toByteArray()

    @Test
    fun greeting() {
        val reply = send("GET", "/")
        assertEquals(200, reply.status)
        assertTrue(reply.headers.getValue("Content-Type").startsWith("text/plain"))
        assertEquals("Hello from ePOS proxy", reply.body)
        assertEquals("", send("HEAD", "/").body)
    }

    @Test
    fun odooReceiptReachesThePrinterOnEveryEposPath() {
        val receipt = File(testData, "fixtures/odoo-receipt.xml").readBytes()
        val expected = File(testData, "golden/odoo-receipt.bin").readBytes()
        val paths = listOf(
            "/cgi-bin/epos/service.cgi?devid=local_printer&timeout=10000",
            "/p/kitchen/cgi-bin/epos/service.cgi",
            "/usb/v1/printer/04b8:0202/cgi-bin/epos/service.cgi?devid=x"
        )
        for (path in paths) {
            assertEpos(send("POST", path, receipt, "Origin: https://example.odoo.com"), true, "")
        }
        assertArrayEquals(expected + expected + expected, printer.bytes)
        val entry = journal.snapshot().first()
        assertEquals("https://example.odoo.com", entry.origin)
        assertEquals("127.0.0.1", entry.remoteAddress)
        assertEquals(receipt.size, entry.bytes)
        assertTrue(entry.success)
    }

    @Test
    fun eposErrorsAreReportedInsideA200() {
        val path = "/cgi-bin/epos/service.cgi"
        assertEpos(send("POST", path, "<nope/>".toByteArray()), false, "SchemaError")
        assertEpos(send("POST", path), false, "SchemaError")
        assertEpos(send("POST", path, ByteArray(100_001)), false, "SchemaError")
        printer.openError = IOException("unplugged")
        assertEpos(send("POST", path, cut), false, "EX_BADPORT")
        assertEquals("unplugged", journal.snapshot().last().error)
        target = JobPrinter { PrintResult.QueueFull }
        assertEpos(send("POST", path, cut), false, "TooManyRequests")
    }

    @Test
    fun rawPrinting() {
        val path = "/p/1/pstprnt"
        val zpl = "^XA^FO50,50^FDHola^FS^XZ".toByteArray()
        assertEquals(200, send("POST", path, zpl).status)
        assertArrayEquals(zpl, printer.bytes)
        assertEquals(400, send("POST", path).status)
        assertEquals(413, send("POST", path, ByteArray(100_001)).status)
        target = JobPrinter { PrintResult.QueueFull }
        assertEquals(429, send("POST", path, zpl).status)
        target = JobPrinter { PrintResult.Failed("no printer") }
        assertEquals(500, send("POST", path, zpl).status)
        assertEquals(listOf(true, false, false, false, false), journal.snapshot().map { it.success })
    }

    @Test
    fun preflight() {
        val reply = send(
            "OPTIONS",
            "/cgi-bin/epos/service.cgi",
            headers = arrayOf(
                "Origin: https://example.odoo.com",
                "Access-Control-Request-Method: POST",
                "Access-Control-Request-Headers: content-type,x-custom",
                "Access-Control-Request-Private-Network: true"
            )
        )
        assertEquals(204, reply.status)
        assertEquals("GET,POST,HEAD,PUT,DELETE,PATCH", reply.headers["Access-Control-Allow-Methods"])
        assertEquals("content-type,x-custom", reply.headers["Access-Control-Allow-Headers"])
        assertEquals("true", reply.headers["Access-Control-Allow-Private-Network"])

        val plain = send("OPTIONS", "/anything")
        assertEquals(204, plain.status)
        assertNull(plain.headers["Access-Control-Allow-Private-Network"])
        assertNull(plain.headers["Access-Control-Allow-Headers"])
    }

    @Test
    fun unknownPathsAndMethods() {
        assertEquals(404, send("GET", "/favicon.ico").status)
        assertEquals(404, send("POST", "/p//pstprnt").status)
        assertEquals(405, send("GET", "/cgi-bin/epos/service.cgi").status)
        assertEquals(405, send("POST", "/", cut).status)
        assertEquals(0, journal.snapshot().size)
    }

    @Test
    fun chunkedBodyAndExpectContinue() {
        val request = "POST /cgi-bin/epos/service.cgi HTTP/1.1\r\nTransfer-Encoding: chunked\r\n" +
            "Expect: 100-continue\r\n\r\n" +
            "c;ext=1\r\n<epos-print>\r\n13\r\n<cut/></epos-print>\r\n0\r\nTrailer: x\r\n\r\n"
        assertEpos(exchange(request.toByteArray())!!, true, "")
    }

    @Test
    fun malformedRequestsGet400() {
        val invalid = listOf(
            "nonsense\r\n\r\n",
            "GET / SPDY/3\r\n\r\n",
            "GET / HTTP/1.1\r\nno-colon\r\n\r\n",
            "GET / HTTP/1.1\r\nX: ${"a".repeat(20_000)}\r\n\r\n",
            "POST /p/1/pstprnt HTTP/1.1\r\nContent-Length: -1\r\n\r\n",
            "POST /p/1/pstprnt HTTP/1.1\r\nTransfer-Encoding: gzip\r\n\r\n",
            "POST /p/1/pstprnt HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n",
            "OPTIONS / HTTP/1.1\r\nAccess-Control-Request-Headers: a\rSet-Cookie: b\r\n\r\n"
        )
        for (request in invalid) {
            assertEquals(request.take(60), 400, exchange(request.toByteArray())!!.status)
        }
    }

    @Test
    fun idlePreconnectionsDoNotBlockOthers() {
        val idle = List(5) { Socket("127.0.0.1", server.port) }
        assertEquals(200, send("GET", "/").status)
        idle.forEach { it.close() }
        assertEquals(200, send("GET", "/").status)
    }

    @Test
    fun journalKeepsTheLastTwenty() {
        repeat(25) { send("POST", "/cgi-bin/epos/service.cgi", cut) }
        assertEquals(20, journal.snapshot().size)
        journal.clear()
        assertEquals(0, journal.snapshot().size)
    }

    @Test
    fun portIsReleasedOnCloseAndConflictsAreReported() {
        val port = server.port
        assertThrows(IOException::class.java) { HttpServer.start(port, allInterfaces = false, handler = router()) }
        server.close()
        assertFalse(server.isRunning)
        // Varias veces: reabrir justo después de cerrar dependía de qué hilo llegaba antes.
        repeat(20) {
            HttpServer.start(port, allInterfaces = it % 2 == 0, handler = router()).use { reopened ->
                assertEquals(port, reopened.port)
            }
        }
    }
}
