// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

import es.woow.eposproxy.core.PrinterConnection
import es.woow.eposproxy.core.PrinterDevice
import es.woow.eposproxy.core.PrinterStatus
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Cola de una impresora. Un hilo imprime los trabajos por orden; el
 * dispositivo se abre con el primero y se cierra al vaciarse la cola, para que
 * otras aplicaciones puedan usar la impresora.
 *
 * Las operaciones con el dispositivo corren en un segundo hilo con plazo: ni
 * un `write` sobre un socket ni una transferencia USB se pueden interrumpir de
 * forma fiable. Si vence el plazo se cierra la conexión y se abandona ese hilo.
 */
class PrintQueue(
    private val device: PrinterDevice,
    private val log: ServerLog = ServerLog.NONE,
    private val limits: Limits = Limits()
) : JobPrinter,
    Closeable {

    data class Limits(
        val maxPendingJobs: Int = 100,
        val chunkBytes: Int = 8 * 1024,
        val openTimeoutMs: Long = 10_000,
        val chunkTimeoutMs: Long = 5_000,
        val statusTimeoutMs: Long = 1_000
    )

    private class Job(val data: ByteArray) {
        private val done = CountDownLatch(1)
        private lateinit var result: PrintResult

        fun finish(value: PrintResult) {
            result = value
            done.countDown()
        }

        fun await(): PrintResult {
            done.await()
            return result
        }
    }

    private val pending = LinkedBlockingQueue<Job>(limits.maxPendingJobs)
    private val lock = Any()
    private var closed = false
    private var connection: PrinterConnection? = null
    private var io: ExecutorService = newIoThread()
    private val worker = Thread(::run, "print-queue").apply { isDaemon = true }

    /** Último estado que comunicó la impresora, si sabe hacerlo. */
    @Volatile
    var lastStatus: PrinterStatus? = null
        private set

    val deviceName: String get() = device.name

    /** Trabajos en espera, sin contar el que se está imprimiendo. */
    internal val pendingJobs: Int get() = pending.size

    init {
        worker.start()
    }

    override fun print(data: ByteArray): PrintResult {
        val job = Job(data)
        synchronized(lock) {
            if (closed) return CLOSED
            if (!pending.offer(job)) return PrintResult.QueueFull
        }
        return job.await()
    }

    /** Cancela lo pendiente y libera el dispositivo sin esperar a que termine. */
    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
        }
        worker.interrupt()
    }

    private fun run() {
        try {
            while (true) {
                val job = pending.poll() ?: waitForJob()
                val result = try {
                    process(job.data)
                } catch (e: InterruptedException) {
                    job.finish(CLOSED)
                    throw e
                }
                job.finish(result)
            }
        } catch (_: InterruptedException) {
            log.debug("print queue closed: ${device.name}")
        } finally {
            closeConnection()
            io.shutdownNow()
            generateSequence { pending.poll() }.forEach { it.finish(CLOSED) }
        }
    }

    private fun waitForJob(): Job {
        if (connection != null) {
            readStatus()
            closeConnection()
        }
        return pending.take()
    }

    private fun process(data: ByteArray): PrintResult = try {
        val target = connection ?: openDevice().also { connection = it }
        for (offset in data.indices step limits.chunkBytes) {
            val length = minOf(limits.chunkBytes, data.size - offset)
            withDeadline(limits.chunkTimeoutMs, "write") { target.write(data, offset, length) }
        }
        PrintResult.Printed
    } catch (e: IOException) {
        log.warning("printing on ${device.name} failed", e)
        closeConnection()
        PrintResult.Failed(e.message ?: e.javaClass.simpleName)
    }

    private fun openDevice(): PrinterConnection {
        val abandoned = AtomicBoolean(false)
        try {
            return withDeadline(limits.openTimeoutMs, "open") {
                // Si la apertura termina fuera de plazo nadie usará la conexión.
                device.open().also { if (abandoned.get()) it.close() }
            }
        } catch (e: Exception) {
            abandoned.set(true)
            throw e
        }
    }

    private fun readStatus() {
        val target = connection ?: return
        try {
            lastStatus = withDeadline(limits.statusTimeoutMs, "status") { target.status() }
        } catch (e: IOException) {
            log.debug("no status from ${device.name}: ${e.message}")
        }
    }

    private fun closeConnection() {
        try {
            connection?.close()
        } catch (e: Exception) {
            log.debug("closing ${device.name}: ${e.message}")
        }
        connection = null
    }

    /** Ejecuta [operation] con plazo; cualquier fallo sale como [IOException]. */
    private fun <T> withDeadline(timeoutMs: Long, what: String, operation: () -> T): T {
        val task = io.submit(operation)
        try {
            return task.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            io.shutdownNow()
            io = newIoThread()
            throw IOException("$what timed out after $timeoutMs ms", e)
        } catch (e: ExecutionException) {
            val cause = e.cause ?: e
            throw cause as? IOException ?: IOException("$what failed: ${cause.message}", cause)
        }
    }

    private fun newIoThread() = Executors.newSingleThreadExecutor { task ->
        Thread(task, "printer-io").apply { isDaemon = true }
    }

    private companion object {
        val CLOSED = PrintResult.Failed("printer changed or server stopped")
    }
}
