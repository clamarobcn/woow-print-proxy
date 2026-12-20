// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import android.content.Context
import es.woow.eposproxy.core.PrinterDevice

/** SDK de un fabricante, en un módulo aparte que la app registra al arrancar. */
interface VendorPrinterProvider {
    val vendor: PrinterConfig.Vendor

    /** Si este terminal parece ser de ese fabricante. */
    fun isAvailable(): Boolean

    fun create(context: Context): PrinterDevice
}

/** Crea el [PrinterDevice] que corresponde a cada configuración. */
class PrinterFactory(context: Context, private val providers: List<VendorPrinterProvider> = emptyList()) {
    private val context = context.applicationContext

    val availableVendors: List<PrinterConfig.Vendor>
        get() = providers.filter { it.isAvailable() }.map { it.vendor }

    /** `null` si no hay impresora elegida o falta el SDK de su fabricante. */
    fun create(config: PrinterConfig): PrinterDevice? = when (config) {
        PrinterConfig.None -> null
        is PrinterConfig.Tcp -> TcpPrinter(config.host, config.port)
        is PrinterConfig.Usb -> UsbPrinter(context, config)
        is PrinterConfig.Bluetooth -> BluetoothPrinter(context, config)
        is PrinterConfig.Serial -> SerialPrinter(config.path)
        is PrinterConfig.Internal -> providers.firstOrNull { it.vendor == config.vendor }?.create(context)
    }
}
