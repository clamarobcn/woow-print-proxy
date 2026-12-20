// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import es.woow.eposproxy.printer.PrinterConfig
import kotlinx.coroutines.launch

/**
 * Configura la app desde `adb`, para probar sin tocar la pantalla. Solo existe
 * en las versiones debug. El JSON debe llegar entre comillas simples al shell
 * del dispositivo:
 *
 * ```
 * adb shell "am broadcast -p cat.woow.printproxy.debug -a cat.woow.printproxy.debug.SET_PRINTER \
 *     --es json '{\"kind\":\"TCP\",\"host\":\"10.0.2.2\",\"port\":9100}'"
 * adb shell am broadcast -p cat.woow.printproxy.debug -a cat.woow.printproxy.debug.SET_SERVER \
 *     --ez enabled true --ei port 8080 --ez bind_all false --ez https false
 * adb shell am broadcast -p cat.woow.printproxy.debug -a cat.woow.printproxy.debug.TEST_PRINT --ei width 80
 * ```
 */
class DebugConfigReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = ProxyApp.from(context)
        val pending = goAsync()
        app.scope.launch {
            try {
                when (intent.action) {
                    "cat.woow.printproxy.debug.SET_PRINTER" -> {
                        val printer = PrinterConfig.fromJson(intent.getStringExtra("json"))
                        app.settings.update { it.copy(printer = printer) }
                        Log.i(TAG, "printer = ${printer.toJson()}")
                    }
                    "cat.woow.printproxy.debug.SET_SERVER" -> {
                        app.settings.update { it.with(intent) }
                        if (app.settings.current().serverEnabled) ProxyService.start(app) else ProxyService.stop(app)
                        Log.i(TAG, "settings = ${app.settings.current()}")
                    }
                    "cat.woow.printproxy.debug.TEST_PRINT" -> {
                        val width = intent.getIntExtra("width", app.settings.current().paperWidthMm)
                        Log.i(TAG, "test print: ${app.controller.testPrint(width)}")
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    /** Aplica solo los valores presentes en el intent. */
    private fun Settings.with(intent: Intent) = copy(
        serverEnabled = intent.getBooleanExtra("enabled", serverEnabled),
        port = intent.getIntExtra("port", port),
        bindAll = intent.getBooleanExtra("bind_all", bindAll),
        httpsEnabled = intent.getBooleanExtra("https", httpsEnabled),
        httpsPort = intent.getIntExtra("https_port", httpsPort)
    )

    private companion object {
        const val TAG = "DebugConfig"
    }
}
