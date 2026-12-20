// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import es.woow.eposproxy.core.PrinterConnection
import es.woow.eposproxy.core.PrinterDevice
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Impresora interna que el terminal expone como puerto serie (`/dev/ttyS1`…)
 * con permiso de escritura para las aplicaciones.
 *
 * Desde Java no se puede cambiar la velocidad del puerto. Lo normal es que el
 * firmware ya lo deje configurado; si no, hace falta el SDK del fabricante.
 */
class SerialPrinter(private val path: String) : PrinterDevice {
    override val name = "Serial $path"

    override fun open(): PrinterConnection {
        val file = File(path)
        if (!file.exists()) throw IOException("$path does not exist")
        if (!file.canWrite()) throw IOException("no write permission on $path")
        val out = FileOutputStream(file)
        return StreamConnection(out, out)
    }

    companion object {
        private val PORT_NAME = Regex("tty(S|USB|ACM|GS|MT|HS)\\d+")

        internal fun isSerialPortName(name: String) = PORT_NAME.matches(name)

        /** Puertos serie presentes y con permiso de escritura. */
        fun availablePorts(): List<String> = File("/dev").list().orEmpty()
            .filter(::isSerialPortName)
            .map { "/dev/$it" }
            .filter { File(it).canWrite() }
            .sorted()
    }
}
