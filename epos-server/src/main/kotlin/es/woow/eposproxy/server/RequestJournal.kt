// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

/** Una petición de impresión atendida, para la lista de la pantalla principal. */
data class JournalEntry(
    val timeMs: Long,
    val remoteAddress: String,
    val origin: String,
    val bytes: Int,
    val raw: Boolean,
    val code: String,
    val error: String,
    val durationMs: Long
) {
    val success: Boolean get() = code.isEmpty()
}

/** Guarda en memoria las últimas peticiones, de la más antigua a la más nueva. */
class RequestJournal(private val capacity: Int = 20, private val onChange: (List<JournalEntry>) -> Unit = {}) {
    private val entries = ArrayDeque<JournalEntry>()

    @Synchronized
    fun add(entry: JournalEntry) {
        if (entries.size == capacity) entries.removeFirst()
        entries.addLast(entry)
        onChange(entries.toList())
    }

    @Synchronized
    fun clear() {
        entries.clear()
        onChange(emptyList())
    }

    @Synchronized
    fun snapshot(): List<JournalEntry> = entries.toList()
}
