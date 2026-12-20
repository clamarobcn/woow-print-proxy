// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch

/** Arranca el servidor al encender el terminal y después de actualizar la app. */
class BootReceiver : BroadcastReceiver() {
    // La acción no se comprueba: lo peor que puede provocar otra app es que
    // arranque el servidor que el usuario ya tiene activado.
    @SuppressLint("UnsafeProtectedBroadcastReceiver")
    override fun onReceive(context: Context, intent: Intent) {
        val app = ProxyApp.from(context)
        val pending = goAsync()
        app.scope.launch {
            try {
                val settings = app.settings.current()
                if (settings.autostart && settings.serverEnabled) ProxyService.start(app)
            } finally {
                pending.finish()
            }
        }
    }
}
