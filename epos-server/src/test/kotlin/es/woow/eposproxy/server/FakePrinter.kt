// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

import es.woow.eposproxy.core.PrinterConnection
import es.woow.eposproxy.core.PrinterDevice
import es.woow.eposproxy.core.PrinterStatus
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/** Impresora en memoria cuyos fallos y bloqueos controla cada test. */
class FakePrinter : PrinterDevice {
    override val name = "Fake"
    val opened = AtomicInteger()
    val closed = AtomicInteger()
    val chunks: MutableList<Int> = Collections.synchronizedList(mutableListOf())
    private val received = ByteArrayOutputStream()

    @Volatile var openError: IOException? = null

    @Volatile var writeError: Exception? = null

    @Volatile var blockWrites: CountDownLatch? = null

    @Volatile var blockOpen: CountDownLatch? = null

    val bytes: ByteArray get() = synchronized(received) { received.toByteArray() }

    override fun open(): PrinterConnection {
        blockOpen?.await()
        openError?.let { throw it }
        opened.incrementAndGet()
        return object : PrinterConnection {
            override fun write(data: ByteArray, offset: Int, length: Int) {
                blockWrites?.await()
                writeError?.let { throw it }
                chunks += length
                synchronized(received) { received.write(data, offset, length) }
            }

            override fun status() = PrinterStatus(paperOut = true)

            override fun close() {
                closed.incrementAndGet()
            }
        }
    }
}

/** Espera activa corta: los tests no dependen de pausas fijas. */
fun eventually(what: String, condition: () -> Boolean) {
    val deadline = System.nanoTime() + 5_000_000_000
    while (!condition()) {
        if (System.nanoTime() > deadline) throw AssertionError("timed out waiting for: $what")
        Thread.sleep(5)
    }
}
