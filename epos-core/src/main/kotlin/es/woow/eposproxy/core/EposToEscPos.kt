// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.core

import kotlin.io.encoding.Base64

/**
 * Traduce un documento ePOS-Print XML a la secuencia ESC/POS equivalente.
 *
 * Admite lo que envía Odoo: `text`, `feed`, `image`, `cut` y `pulse`. Cualquier
 * otro elemento se rechaza, porque ignorarlo imprimiría un ticket incompleto
 * sin que el TPV se enterase.
 */
object EposToEscPos {
    private val base64 = Base64.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

    /** @throws EposSchemaException si el documento no es válido. */
    fun convert(body: ByteArray): ByteArray = convert(String(body, Charsets.UTF_8))

    /** @throws EposSchemaException si el documento no es válido. */
    fun convert(body: String): ByteArray {
        val elements = EposDocumentReader.read(body)
        val out = EscPosWriter().initialize()
        for (element in elements) {
            when (element.name) {
                "text" -> writeText(element, out)
                "feed" -> out.lineFeed(feedLines(element["line"]))
                "image" -> writeImage(element, out)
                "cut" -> out.cut()
                "pulse" -> out.openDrawer()
                else -> throw EposSchemaException("unsupported element <${element.name}>")
            }
        }
        return out.toByteArray()
    }

    private fun writeText(element: EposElement, out: EscPosWriter) {
        alignment(element)?.let(out::align)
        val doubleWidth = boolean(element["dw"]) ?: false
        val doubleHeight = boolean(element["dh"]) ?: false
        if (doubleWidth || doubleHeight) out.characterSize(doubleWidth, doubleHeight)
        when (element["font"]) {
            "font_a" -> out.font(PrinterFont.A)
            "font_b" -> out.font(PrinterFont.B)
            "font_c" -> out.font(PrinterFont.C)
        }
        boolean(element["em"])?.let(out::emphasis)
        boolean(element["ul"])?.let(out::underline)
        out.text(element.text)
    }

    private fun writeImage(element: EposElement, out: EscPosWriter) {
        val image = decodeImage(element)
        // La impresora ya alinea a la izquierda tras `ESC @`.
        alignment(element)?.takeIf { it != Alignment.LEFT }?.let(out::align)
        out.rasterImage(image)
    }

    private fun decodeImage(element: EposElement): MonoBitmap {
        val width = dimension(element, "width")
        val height = dimension(element, "height")
        return try {
            val data = base64.decode(element.text.filterNot(Char::isWhitespace))
            MonoBitmap(width, height, data)
        } catch (e: IllegalArgumentException) {
            throw EposSchemaException("invalid image: ${e.message}", e)
        }
    }

    private fun dimension(element: EposElement, name: String): Int = element[name]?.toIntOrNull()?.takeIf { it > 0 }
        ?: throw EposSchemaException("invalid image: bad or missing $name")

    private fun alignment(element: EposElement): Alignment? = when (element["align"]) {
        "left" -> Alignment.LEFT
        "center" -> Alignment.CENTER
        "right" -> Alignment.RIGHT
        else -> null
    }

    private fun boolean(value: String?): Boolean? = when (value) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }

    private fun feedLines(value: String?): Int = (value?.toIntOrNull() ?: 1).coerceIn(1, 255)
}
