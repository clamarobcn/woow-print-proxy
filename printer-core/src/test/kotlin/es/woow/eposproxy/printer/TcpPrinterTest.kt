// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TcpPrinterTest {
    @Test
    fun sendsTheBytesAndClosesTheConnection() {
        val executor = Executors.newSingleThreadExecutor()
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val received = executor.submit(Callable { server.accept().use { it.getInputStream().readBytes() } })
            val data = ByteArray(10_000) { it.toByte() }
            TcpPrinter("127.0.0.1", server.localPort).open().use { it.write(data, 100, 9_000) }
            assertArrayEquals(data.copyOfRange(100, 9_100), received.get(5, TimeUnit.SECONDS))
        }
        executor.shutdownNow()
    }

    @Test
    fun refusedConnectionIsAnIoException() {
        val port = ServerSocket(0).use { it.localPort }
        assertThrows(IOException::class.java) { TcpPrinter("127.0.0.1", port).open() }
    }
}
