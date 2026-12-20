// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

/** Registro de actividad; la app lo conecta con logcat y con su fichero. */
fun interface ServerLog {
    enum class Level { DEBUG, INFO, WARNING, ERROR }

    fun log(level: Level, message: String, error: Throwable?)

    fun debug(message: String) = log(Level.DEBUG, message, null)

    fun info(message: String) = log(Level.INFO, message, null)

    fun warning(message: String, error: Throwable? = null) = log(Level.WARNING, message, error)

    companion object {
        val NONE = ServerLog { _, _, _ -> }
    }
}
