// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

import es.woow.eposproxy.core.PrinterStatus
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrintQueueTest {
    private val printer = FakePrinter()
    private val clients = Executors.newCachedThreadPool()
    private var queue = PrintQueue(printer)

    private fun useLimits(limits: PrintQueue.Limits) {
        queue.close()
        queue = PrintQueue(printer, limits = limits)
    }

    private fun printAsync(vararg data: Byte) = clients.submit(Callable { queue.print(data) })

    private fun assertFailed(result: PrintResult, text: String) {
        assertTrue("$result", result is PrintResult.Failed && text in result.reason)
    }

    @After
    fun tearDown() {
        printer.blockWrites?.countDown()
        printer.blockOpen?.countDown()
        queue.close()
        clients.shutdownNow()
    }

    @Test
    fun writesInChunksAndReleasesThePrinterWhenIdle() {
        val data = ByteArray(20_000) { it.toByte() }
        assertEquals(PrintResult.Printed, queue.print(data))
        assertArrayEquals(data, printer.bytes)
        assertEquals(listOf(8192, 8192, 3616), printer.chunks)
        eventually("device closed") { printer.closed.get() == 1 }
        assertEquals(PrinterStatus(paperOut = true), queue.lastStatus)

        assertEquals(PrintResult.Printed, queue.print(byteArrayOf(1)))
        assertEquals(2, printer.opened.get())
    }

    @Test
    fun rejectsJobsWhenFullAndKeepsTheOrderOfTheRest() {
        useLimits(PrintQueue.Limits(maxPendingJobs = 2))
        val gate = CountDownLatch(1).also { printer.blockWrites = it }
        val first = printAsync(1)
        eventually("first job started") { printer.opened.get() == 1 }
        val second = printAsync(2)
        eventually("second job waiting") { queue.pendingJobs == 1 }
        val third = printAsync(3)
        eventually("third job waiting") { queue.pendingJobs == 2 }
        assertEquals(PrintResult.QueueFull, queue.print(byteArrayOf(4)))
        gate.countDown()
        listOf(first, second, third).forEach { assertEquals(PrintResult.Printed, it.get(5, TimeUnit.SECONDS)) }
        assertArrayEquals(byteArrayOf(1, 2, 3), printer.bytes)
        assertEquals("one connection for the whole burst", 1, printer.opened.get())
    }

    @Test
    fun openFailureIsReportedAndTheNextJobRetries() {
        printer.openError = IOException("no such device")
        assertFailed(queue.print(byteArrayOf(1)), "no such device")
        printer.openError = null
        assertEquals(PrintResult.Printed, queue.print(byteArrayOf(2)))
    }

    @Test
    fun writeFailureClosesTheDevice() {
        printer.writeError = SecurityException("permission revoked")
        assertFailed(queue.print(byteArrayOf(1)), "permission revoked")
        assertEquals(1, printer.closed.get())
        printer.writeError = null
        assertEquals(PrintResult.Printed, queue.print(byteArrayOf(2)))
        assertEquals(2, printer.opened.get())
    }

    @Test
    fun stuckWriteTimesOutAndDoesNotBlockTheNextJob() {
        useLimits(PrintQueue.Limits(chunkTimeoutMs = 100))
        printer.blockWrites = CountDownLatch(1)
        assertFailed(queue.print(byteArrayOf(1)), "write timed out")
        assertEquals(1, printer.closed.get())
        printer.blockWrites = null
        assertEquals(PrintResult.Printed, queue.print(byteArrayOf(2)))
        assertArrayEquals(byteArrayOf(2), printer.bytes)
    }

    @Test
    fun stuckOpenTimesOut() {
        useLimits(PrintQueue.Limits(openTimeoutMs = 100))
        printer.blockOpen = CountDownLatch(1)
        assertFailed(queue.print(byteArrayOf(1)), "open timed out")
    }

    @Test
    fun closingFailsTheRunningAndThePendingJobs() {
        printer.blockWrites = CountDownLatch(1)
        val running = printAsync(1)
        eventually("job started") { printer.opened.get() == 1 }
        val waiting = printAsync(2)
        queue.close()
        assertFailed(running.get(5, TimeUnit.SECONDS), "stopped")
        assertFailed(waiting.get(5, TimeUnit.SECONDS), "stopped")
        assertFailed(queue.print(byteArrayOf(3)), "stopped")
        eventually("device closed") { printer.closed.get() == 1 }
    }
}
