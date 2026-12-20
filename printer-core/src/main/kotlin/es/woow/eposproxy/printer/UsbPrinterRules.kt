// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import es.woow.eposproxy.core.PrinterStatus

/** Lo que hace falta de los descriptores USB, sin clases de Android. */
internal data class UsbInterfaceInfo(
    /** Posición en la lista de interfaces del dispositivo. */
    val index: Int,
    val interfaceClass: Int,
    val protocol: Int,
    /** Posiciones de los puntos de salida de tipo *bulk*. */
    val bulkOutEndpoints: List<Int>
)

internal data class UsbTarget(val interfaceIndex: Int, val endpointIndex: Int, val printerClass: Boolean)

/**
 * Decide por qué interfaz se imprime, según la especificación *USB Device
 * Class Definition for Printing Devices 1.1*: los datos van por un punto bulk
 * de salida de una interfaz de clase 7, en protocolo unidireccional (1),
 * bidireccional (2) o IEEE 1284.4 (3).
 */
internal object UsbPrinterRules {
    const val CLASS_PRINTER = 7

    /** IPP sobre USB: habla HTTP, no admite ESC/POS directo. */
    private const val PROTOCOL_IPP = 4

    /** Clases que nunca son una impresora aunque tengan un punto bulk de salida. */
    private val EXCLUDED_CLASSES = setOf(
        0x01, // audio
        0x03, // teclados, ratones y lectores de códigos
        0x08, // almacenamiento
        0x09, // concentradores
        0x0B, // lectores de tarjetas
        0x0E, // vídeo
        0xE0 // adaptadores inalámbricos
    )

    /** La mejor interfaz para imprimir, o `null` si no hay ninguna posible. */
    fun selectTarget(interfaces: List<UsbInterfaceInfo>): UsbTarget? {
        val usable = interfaces.filter {
            it.bulkOutEndpoints.isNotEmpty() &&
                it.interfaceClass !in EXCLUDED_CLASSES &&
                !(it.interfaceClass == CLASS_PRINTER && it.protocol == PROTOCOL_IPP)
        }
        val best = usable.firstOrNull { it.interfaceClass == CLASS_PRINTER } ?: usable.firstOrNull() ?: return null
        return UsbTarget(best.index, best.bulkOutEndpoints.first(), best.interfaceClass == CLASS_PRINTER)
    }

    /**
     * Interpreta el byte de la petición GET_PORT_STATUS (apartado 4.2.2). El
     * bit 3 a cero es un error genérico; si no es por papel, en una impresora
     * de tickets casi siempre significa que la tapa está abierta.
     */
    fun parsePortStatus(value: Int): PrinterStatus {
        val paperEmpty = value and 0x20 != 0
        val noError = value and 0x08 != 0
        return PrinterStatus(paperOut = paperEmpty, coverOpen = !noError && !paperEmpty)
    }
}
