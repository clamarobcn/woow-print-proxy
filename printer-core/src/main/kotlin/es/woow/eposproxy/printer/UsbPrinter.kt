// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import es.woow.eposproxy.core.PrinterConnection
import es.woow.eposproxy.core.PrinterDevice
import es.woow.eposproxy.core.PrinterStatus
import java.io.IOException

/**
 * Impresora conectada por USB al terminal (API *USB Host* de Android).
 *
 * El dispositivo se busca en cada apertura: se puede desenchufar y volver a
 * enchufar sin tocar la configuración.
 */
class UsbPrinter(context: Context, private val config: PrinterConfig.Usb) : PrinterDevice {
    private val manager = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    override val name = config.describe()

    override fun open(): PrinterConnection {
        val usb = manager ?: throw IOException("this terminal has no USB host support")
        val candidate = UsbPrinters.list(usb).firstOrNull { it.matches(config) }
            ?: throw IOException("USB printer ${usbId(config.vendorId, config.productId)} is not connected")
        if (!candidate.hasPermission) throw IOException("no USB permission for ${candidate.label}")

        val device = candidate.device
        val target = UsbPrinters.target(device) ?: throw IOException("${candidate.label} has no printing interface")
        val usbInterface = device.getInterface(target.interfaceIndex)
        val connection = usb.openDevice(device) ?: throw IOException("cannot open ${candidate.label}")
        // `force` desaloja al controlador del kernel (usblp) si se había quedado la interfaz.
        if (!connection.claimInterface(usbInterface, true)) {
            connection.close()
            throw IOException("${candidate.label} is in use by another application")
        }
        // Con varias configuraciones alternativas hay que activar la elegida.
        if (usbInterface.alternateSetting != 0) connection.setInterface(usbInterface)
        val endpoint = usbInterface.getEndpoint(target.endpointIndex)
        return Connection(connection, usbInterface, endpoint, target.printerClass)
    }

    private class Connection(
        private val connection: UsbDeviceConnection,
        private val usbInterface: UsbInterface,
        private val endpoint: UsbEndpoint,
        private val printerClass: Boolean
    ) : PrinterConnection {

        override fun write(data: ByteArray, offset: Int, length: Int) {
            var position = offset
            val end = offset + length
            while (position < end) {
                val sent = connection.bulkTransfer(endpoint, data, position, end - position, TRANSFER_TIMEOUT_MS)
                // 0 tampoco es un avance: repetirlo sería un bucle infinito.
                if (sent <= 0) throw IOException("USB transfer failed or timed out")
                position += sent
            }
        }

        override fun status(): PrinterStatus? {
            if (!printerClass) return null
            val buffer = ByteArray(1)
            val index = (usbInterface.id shl 8) or usbInterface.alternateSetting
            val read = connection.controlTransfer(
                REQUEST_TYPE_CLASS_INTERFACE_IN,
                GET_PORT_STATUS,
                0,
                index,
                buffer,
                buffer.size,
                STATUS_TIMEOUT_MS
            )
            return if (read == 1) UsbPrinterRules.parsePortStatus(buffer[0].toInt()) else null
        }

        override fun close() {
            connection.releaseInterface(usbInterface)
            connection.close()
        }
    }

    private companion object {
        /** Algo menor que el plazo de la cola (5 s), para que el error sea el de USB. */
        const val TRANSFER_TIMEOUT_MS = 4_500
        const val STATUS_TIMEOUT_MS = 500
        const val GET_PORT_STATUS = 1
        const val REQUEST_TYPE_CLASS_INTERFACE_IN =
            UsbConstants.USB_DIR_IN or UsbConstants.USB_TYPE_CLASS or 0x01
    }
}
