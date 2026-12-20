// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import es.woow.eposproxy.core.PrinterConnection
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream

/** Conexión sobre un flujo de salida: la comparten TCP, Bluetooth y serie. */
internal class StreamConnection(
    private val out: OutputStream,
    private val resource: Closeable,
    /** Margen antes de cerrar, para transportes que descartan lo que aún no han enviado. */
    private val drainMs: Long = 0
) : PrinterConnection {
    @Volatile
    private var healthy = false

    override fun write(data: ByteArray, offset: Int, length: Int) {
        healthy = false
        out.write(data, offset, length)
        out.flush()
        healthy = true
    }

    override fun close() {
        if (healthy && drainMs > 0) Thread.sleep(drainMs)
        try {
            out.close()
        } catch (_: IOException) {
        } finally {
            resource.close()
        }
    }
}
