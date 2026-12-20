// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app

import android.app.Application
import android.content.Context
import es.woow.eposproxy.printer.PrinterFactory
import es.woow.eposproxy.printer.sunmi.SunmiPrinterProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Objetos que viven tanto como el proceso. */
class ProxyApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var settings: SettingsStore
        private set
    lateinit var printers: PrinterFactory
        private set
    lateinit var log: AppLog
        private set
    lateinit var controller: ProxyController
        private set

    override fun onCreate() {
        super.onCreate()
        log = AppLog(File(filesDir, "logs"))
        settings = SettingsStore(this)
        printers = PrinterFactory(this, listOf(SunmiPrinterProvider))
        controller = ProxyController(this, settings, printers, log, scope)
        ProxyService.createNotificationChannel(this)
    }

    companion object {
        fun from(context: Context) = context.applicationContext as ProxyApp
    }
}
