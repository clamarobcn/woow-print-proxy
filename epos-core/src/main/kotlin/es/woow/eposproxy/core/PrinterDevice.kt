// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.core

import java.io.Closeable
import java.io.IOException

/** Destino de impresión configurado. No mantiene nada abierto por sí mismo. */
interface PrinterDevice {
    /** Nombre corto para la interfaz y los registros. */
    val name: String

    /**
     * Abre el dispositivo. Cada llamada devuelve una conexión nueva, de modo
     * que una escritura atascada en una conexión vieja no afecte a la siguiente.
     */
    @Throws(IOException::class)
    fun open(): PrinterConnection
}

/** Conexión abierta con la impresora. [close] puede llamarse desde otro hilo. */
interface PrinterConnection : Closeable {
    @Throws(IOException::class)
    fun write(data: ByteArray, offset: Int, length: Int)

    /** Estado del papel y la tapa, o `null` si la conexión no permite saberlo. */
    fun status(): PrinterStatus? = null
}

data class PrinterStatus(val paperOut: Boolean = false, val coverOpen: Boolean = false)
