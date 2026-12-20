// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Trabajos que genera la propia app, sin pasar por Odoo. */
object BuiltInJobs {
    /**
     * Ticket de prueba. Incluye una imagen del ancho completo del papel: si
     * los bordes salen cortados, el ancho elegido no es el de la impresora.
     */
    fun testTicket(paperWidthMm: Int, printerName: String, now: Date = Date()): ByteArray {
        val dots = if (paperWidthMm >= 80) DOTS_80_MM else DOTS_58_MM
        return EscPosWriter()
            .initialize()
            .align(Alignment.CENTER)
            .characterSize(doubleWidth = true, doubleHeight = true)
            .text("WooW Print Proxy").lineFeed()
            .characterSize(doubleWidth = false, doubleHeight = false)
            .text("$paperWidthMm mm - $dots px").lineFeed()
            .text(asciiOnly(printerName)).lineFeed()
            .text(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(now)).lineFeed(2)
            .rasterImage(framedCheckerboard(dots, CHECKERBOARD_HEIGHT))
            .lineFeed(2)
            .text("woow.cat").lineFeed(2)
            .cut()
            .toByteArray()
    }

    fun openDrawer(): ByteArray = EscPosWriter().initialize().openDrawer().toByteArray()

    /** Sin saber la página de códigos activa, solo el ASCII es seguro en texto. */
    private fun asciiOnly(text: String) = text.map { if (it in ' '..'~') it else '?' }.joinToString("")

    /** Tablero de ajedrez con un marco que toca los cuatro bordes. */
    internal fun framedCheckerboard(width: Int, height: Int): MonoBitmap {
        val bytesPerRow = (width + 7) / 8
        val data = ByteArray(bytesPerRow * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val border = x < BORDER || y < BORDER || x >= width - BORDER || y >= height - BORDER
                if (border || (x / SQUARE + y / SQUARE) % 2 == 0) {
                    val index = y * bytesPerRow + x / 8
                    data[index] = (data[index].toInt() or (0x80 shr x % 8)).toByte()
                }
            }
        }
        return MonoBitmap(width, height, data)
    }

    private const val DOTS_80_MM = 576
    private const val DOTS_58_MM = 384
    private const val CHECKERBOARD_HEIGHT = 96
    private const val SQUARE = 16
    private const val BORDER = 2
}
