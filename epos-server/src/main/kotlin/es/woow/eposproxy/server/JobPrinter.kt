// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

/** Resultado de un trabajo de impresión. */
sealed interface PrintResult {
    data object Printed : PrintResult

    /** Hay demasiados trabajos esperando. */
    data object QueueFull : PrintResult

    /** Sin impresora, no se puede abrir o ha fallado la escritura. */
    data class Failed(val reason: String) : PrintResult
}

/** Imprime un trabajo ya convertido y espera a que termine. */
fun interface JobPrinter {
    fun print(data: ByteArray): PrintResult
}
