// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import es.woow.eposproxy.printer.PrinterConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class Settings(
    val serverEnabled: Boolean = true,
    val port: Int = 8080,
    /** Escuchar en todas las interfaces, no solo en 127.0.0.1. */
    val bindAll: Boolean = false,
    val httpsEnabled: Boolean = false,
    val httpsPort: Int = 8043,
    val printer: PrinterConfig = PrinterConfig.None,
    val paperWidthMm: Int = 80,
    val autostart: Boolean = true,
    val debugLog: Boolean = false
)

private val Context.dataStore by preferencesDataStore(name = "eposproxy")

/**
 * Ajustes guardados. Todas las lecturas y escrituras pasan por aquí y se
 * reparten desde memoria: si se observa directamente DataStore, un cambio
 * guardado durante su primera lectura puede no llegar nunca a los observadores.
 *
 * El nombre del almacén y las claves son los de la 0.1.x:
 * cambiarlos dejaría sin configurar los terminales que se actualicen.
 */
class SettingsStore(context: Context) {
    private val store = context.applicationContext.dataStore

    private val mutex = Mutex()
    private val loaded = MutableStateFlow<Settings?>(null)

    val settings: Flow<Settings> = flow {
        current()
        emitAll(loaded.filterNotNull())
    }

    suspend fun current(): Settings = mutex.withLock { load() }

    private suspend fun load(): Settings = loaded.value ?: read(store.data.first()).also { loaded.value = it }

    private fun read(saved: Preferences): Settings {
        val defaults = Settings()
        return Settings(
            serverEnabled = saved[SERVER_ENABLED] ?: defaults.serverEnabled,
            port = saved[PORT] ?: defaults.port,
            bindAll = saved[BIND_ALL] ?: defaults.bindAll,
            httpsEnabled = saved[HTTPS_ENABLED] ?: defaults.httpsEnabled,
            httpsPort = saved[HTTPS_PORT] ?: defaults.httpsPort,
            printer = PrinterConfig.fromJson(saved[PRINTER]),
            paperWidthMm = saved[PAPER_WIDTH] ?: defaults.paperWidthMm,
            autostart = saved[AUTOSTART] ?: defaults.autostart,
            debugLog = saved[DEBUG_LOG] ?: defaults.debugLog
        )
    }

    suspend fun update(change: (Settings) -> Settings) = mutex.withLock {
        val new = change(load()).let {
            it.copy(port = it.port.coerceIn(VALID_PORTS), httpsPort = it.httpsPort.coerceIn(VALID_PORTS))
        }
        store.edit { saved ->
            saved[SERVER_ENABLED] = new.serverEnabled
            saved[PORT] = new.port
            saved[BIND_ALL] = new.bindAll
            saved[HTTPS_ENABLED] = new.httpsEnabled
            saved[HTTPS_PORT] = new.httpsPort
            saved[PRINTER] = new.printer.toJson()
            saved[PAPER_WIDTH] = new.paperWidthMm
            saved[AUTOSTART] = new.autostart
            saved[DEBUG_LOG] = new.debugLog
        }
        loaded.value = new
    }

    companion object {
        /** Los puertos por debajo de 1024 están reservados al sistema. */
        val VALID_PORTS = 1024..65535

        private val SERVER_ENABLED = booleanPreferencesKey("server_enabled")
        private val PORT = intPreferencesKey("port")
        private val BIND_ALL = booleanPreferencesKey("bind_all")
        private val HTTPS_ENABLED = booleanPreferencesKey("https_enabled")
        private val HTTPS_PORT = intPreferencesKey("https_port")
        private val PRINTER = stringPreferencesKey("printer_json")
        private val PAPER_WIDTH = intPreferencesKey("paper_width_mm")
        private val AUTOSTART = booleanPreferencesKey("autostart")
        private val DEBUG_LOG = booleanPreferencesKey("debug_log")
    }
}
