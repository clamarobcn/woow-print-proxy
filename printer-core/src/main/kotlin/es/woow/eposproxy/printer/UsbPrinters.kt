// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager

/** Dispositivo USB conectado por el que se podría imprimir. */
class UsbCandidate internal constructor(
    val device: UsbDevice,
    val hasPermission: Boolean,
    /** Es de clase impresora o está en la lista de modelos conocidos. */
    val recognized: Boolean,
    val serial: String?
) {
    val id: String = usbId(device.vendorId, device.productId)
    val label: String = listOfNotNull(device.manufacturerName, device.productName)
        .map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" ").ifEmpty { id }

    fun toConfig() = PrinterConfig.Usb(device.vendorId, device.productId, serial, label)

    /** Si es la impresora de [config]; el número de serie solo cuenta si se conocen los dos. */
    fun matches(config: PrinterConfig.Usb): Boolean = device.vendorId == config.vendorId &&
        device.productId == config.productId &&
        (serial == null || config.serial == null || serial == config.serial)
}

object UsbPrinters {
    /** Candidatos conectados: primero los reconocidos, después el resto. */
    fun list(manager: UsbManager): List<UsbCandidate> = manager.deviceList.values
        .mapNotNull { device ->
            val target = target(device) ?: return@mapNotNull null
            val known = KnownPrinters.contains(device.vendorId, device.productId)
            UsbCandidate(device, manager.hasPermission(device), target.printerClass || known, serial(device))
        }
        .sortedWith(compareByDescending<UsbCandidate> { it.recognized }.thenBy { it.label })

    internal fun target(device: UsbDevice): UsbTarget? =
        UsbPrinterRules.selectTarget((0 until device.interfaceCount).map { describe(device, it) })

    private fun describe(device: UsbDevice, index: Int): UsbInterfaceInfo {
        val usbInterface = device.getInterface(index)
        val bulkOut = (0 until usbInterface.endpointCount).filter {
            val endpoint = usbInterface.getEndpoint(it)
            endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK && endpoint.direction == UsbConstants.USB_DIR_OUT
        }
        return UsbInterfaceInfo(index, usbInterface.interfaceClass, usbInterface.interfaceProtocol, bulkOut)
    }

    /** Desde Android 10 leer el número de serie exige tener ya el permiso USB. */
    private fun serial(device: UsbDevice): String? = try {
        device.serialNumber?.trim()?.ifEmpty { null }
    } catch (_: SecurityException) {
        null
    }
}
