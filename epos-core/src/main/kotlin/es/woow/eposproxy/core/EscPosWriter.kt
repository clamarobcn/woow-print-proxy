// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.core

import java.io.ByteArrayOutputStream

enum class Alignment(internal val code: Int) { LEFT(0), CENTER(1), RIGHT(2) }

enum class PrinterFont(internal val code: Int) { A(0), B(1), C(2) }

/**
 * Escribe órdenes ESC/POS en un búfer. Cada función emite una única orden,
 * con el nombre que le da el manual de Epson en el comentario.
 */
class EscPosWriter {
    private val out = ByteArrayOutputStream()

    /** `ESC @`: deja la impresora en su estado inicial. */
    fun initialize() = emit(ESC, 0x40)

    /** `ESC a n`: alineación. */
    fun align(alignment: Alignment) = emit(ESC, 0x61, alignment.code)

    /** `GS ! n`: doble ancho (bit 4) y doble alto (bit 0). */
    fun characterSize(doubleWidth: Boolean, doubleHeight: Boolean) =
        emit(GS, 0x21, (if (doubleWidth) 0x10 else 0) or (if (doubleHeight) 0x01 else 0))

    /** `ESC M n`: tipo de letra. */
    fun font(font: PrinterFont) = emit(ESC, 0x4D, font.code)

    /** `ESC E n`: negrita. */
    fun emphasis(on: Boolean) = emit(ESC, 0x45, flag(on))

    /** `ESC - n`: subrayado. */
    fun underline(on: Boolean) = emit(ESC, 0x2D, flag(on))

    /** Texto tal cual, en UTF-8. */
    fun text(value: String) = apply { out.writeAll(value.toByteArray(Charsets.UTF_8)) }

    /** `LF` repetido. */
    fun lineFeed(lines: Int = 1) = apply { repeat(lines) { out.write(0x0A) } }

    /** `GS V 65 n`: avanza el papel hasta la cuchilla más n y hace un corte total. */
    fun cut() = emit(GS, 0x56, 0x41, 0x0A)

    /**
     * Abre el cajón: `ESC =` selecciona la impresora y `ESC p` manda un pulso
     * de 50 ms a cada uno de los dos conectores posibles (pines 2 y 5).
     */
    fun openDrawer() = apply {
        emit(ESC, 0x3D, 0x01)
        emit(ESC, 0x70, 0x00, PULSE_TIME, PULSE_TIME)
        emit(ESC, 0x70, 0x01, PULSE_TIME, PULSE_TIME)
    }

    /**
     * `GS v 0`: imagen de 1 bit. Se parte en bandas porque muchas impresoras
     * económicas no tienen memoria para imágenes altas de una sola vez.
     */
    fun rasterImage(image: MonoBitmap) = apply {
        var row = 0
        while (row < image.height) {
            val rows = minOf(MAX_BAND_ROWS, image.height - row)
            emit(GS, 0x76, 0x30, 0x00)
            emitUInt16(image.bytesPerRow)
            emitUInt16(rows)
            out.write(image.data, row * image.bytesPerRow, rows * image.bytesPerRow)
            row += rows
        }
    }

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun flag(on: Boolean) = if (on) 1 else 0

    private fun emit(vararg values: Int) = apply { values.forEach(out::write) }

    private fun emitUInt16(value: Int) = emit(value and 0xFF, value shr 8 and 0xFF)

    private fun ByteArrayOutputStream.writeAll(bytes: ByteArray) = write(bytes, 0, bytes.size)

    private companion object {
        const val ESC = 0x1B
        const val GS = 0x1D

        /** Duración del pulso en unidades de 2 ms. */
        const val PULSE_TIME = 0x19
        const val MAX_BAND_ROWS = 255
    }
}
