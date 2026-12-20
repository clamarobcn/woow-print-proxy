// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

/** `vvvv:pppp` en hexadecimal, como lo muestran `lsusb` y las fichas técnicas. */
fun usbId(vendorId: Int, productId: Int): String =
    vendorId.toString(16).padStart(4, '0') + ":" + productId.toString(16).padStart(4, '0')

/**
 * Impresoras de tickets cuya interfaz USB es específica del fabricante y no se
 * reconocen por la clase. Cada entrada indica de dónde sale el dato; las que
 * falten se pueden elegir igualmente en "dispositivos no reconocidos".
 *
 * Al añadir una hay que añadirla también a `usb_device_filter.xml`.
 */
object KnownPrinters {
    private val ids = setOf(
        // Interfaz UB-U05 de las Epson TM (TM-T70, TM-T88IV…). Fuente: linux-usb.org/usb.ids.
        // La TM-m30II usa el mismo en modo "vendor class" (Epson, Technical Reference Guide).
        usbId(0x04b8, 0x0202),
        // Unyka 80 mm, se presenta como "Printer-80". Comprobada en un terminal iMin I22D01.
        usbId(0x1fc9, 0x2016)
    )

    fun contains(vendorId: Int, productId: Int): Boolean = usbId(vendorId, productId) in ids
}
