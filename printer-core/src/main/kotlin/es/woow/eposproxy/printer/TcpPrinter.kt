// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import es.woow.eposproxy.core.PrinterConnection
import es.woow.eposproxy.core.PrinterDevice
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/** Impresora de red que acepta datos directos por TCP (puerto 9100). */
class TcpPrinter(private val host: String, private val port: Int = 9100) : PrinterDevice {
    override val name = "TCP $host:$port"

    override fun open(): PrinterConnection {
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            return StreamConnection(socket.getOutputStream(), socket)
        } catch (e: IOException) {
            socket.close()
            throw IOException("cannot connect to $host:$port: ${e.message}", e)
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 3_000
    }
}
