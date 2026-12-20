// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.core

/**
 * Imagen de 1 bit por punto: filas alineadas a byte y bit más significativo a
 * la izquierda (1 = negro), el formato que comparten ePOS-Print y `GS v 0`.
 */
class MonoBitmap(val width: Int, val height: Int, val data: ByteArray) {
    val bytesPerRow: Int = (width - 1) / 8 + 1

    init {
        require(width > 0 && height > 0) { "invalid bitmap size ${width}x$height" }
        require(bytesPerRow <= 0xFFFF) { "bitmap too wide: $width" }
        require(data.size.toLong() >= bytesPerRow.toLong() * height) {
            "bitmap data too short: ${data.size} bytes for ${width}x$height"
        }
    }
}
