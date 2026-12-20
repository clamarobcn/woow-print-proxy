// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app

import android.content.Context
import es.woow.eposproxy.core.BuiltInJobs
import es.woow.eposproxy.core.PrinterStatus
import es.woow.eposproxy.printer.PrinterConfig
import es.woow.eposproxy.printer.PrinterFactory
import es.woow.eposproxy.server.CertificateStore
import es.woow.eposproxy.server.EposRouter
import es.woow.eposproxy.server.HttpServer
import es.woow.eposproxy.server.JobPrinter
import es.woow.eposproxy.server.JournalEntry
import es.woow.eposproxy.server.PrintQueue
import es.woow.eposproxy.server.PrintResult
import es.woow.eposproxy.server.RequestJournal
import es.woow.eposproxy.server.TlsSetup
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lo que muestran la pantalla y la notificación. Un puerto 0 es un servidor parado. */
data class ProxyState(
    val port: Int = 0,
    val httpsPort: Int = 0,
    val printer: PrinterConfig = PrinterConfig.None,
    val printerStatus: PrinterStatus? = null,
    val localAddresses: List<String> = emptyList(),
    val jobs: List<JournalEntry> = emptyList(),
    val error: String? = null
) {
    val running: Boolean get() = port > 0
}

/**
 * Mantiene los servidores y la impresora acordes con los ajustes. Los puertos
 * solo se abren mientras el servicio en primer plano está activo; la impresora
 * está disponible siempre, para poder hacer el ticket de prueba.
 */
class ProxyController(
    context: Context,
    private val settings: SettingsStore,
    private val printers: PrinterFactory,
    private val log: AppLog,
    private val scope: CoroutineScope
) {
    private class Binding(val port: Int, val allInterfaces: Boolean, val tls: TlsSetup?, val server: HttpServer)

    private val mutableState = MutableStateFlow(ProxyState())
    val state: StateFlow<ProxyState> = mutableState.asStateFlow()

    private val journal = RequestJournal { entries -> mutableState.update { it.copy(jobs = entries) } }
    private val certificates = CertificateStore(File(context.filesDir, "certs"))
    private val router = EposRouter(JobPrinter(::print), journal, log)

    private val serviceActive = MutableStateFlow(false)
    private val recheck = MutableStateFlow(0)
    private var retry: Job? = null

    @Volatile
    private var queue: PrintQueue? = null
    private var http: Binding? = null
    private var https: Binding? = null

    /** Certificado de la CA para exportar, si ya se ha generado. */
    val authorityCertificate: File? get() = certificates.authorityCertificate.takeIf { it.exists() }

    val logDirectory: File get() = log.directory

    init {
        scope.launch(Dispatchers.IO) {
            combine(settings.settings, serviceActive, recheck) { wanted, active, _ -> wanted to active }
                .collect { (wanted, active) -> reconcile(wanted, active && wanted.serverEnabled) }
        }
    }

    fun setServiceActive(active: Boolean) {
        serviceActive.value = active
    }

    /** Ha cambiado la red: puede haber otra IP que anunciar y certificar. */
    fun onNetworkChanged() = recheck.update { it + 1 }

    private fun reconcile(wanted: Settings, serve: Boolean) {
        log.detailed = wanted.debugLog
        if (wanted.printer != state.value.printer) applyPrinter(wanted.printer)

        val addresses = localAddresses()
        val errors = mutableListOf<String>()
        http = reconcileServer(http, serve, wanted.port, wanted.bindAll, errors) { null }
        // HTTP se anuncia ya: preparar los certificados puede tardar en terminales lentos.
        mutableState.update { it.copy(port = http?.port ?: 0, localAddresses = addresses) }
        https = reconcileServer(https, serve && wanted.httpsEnabled, wanted.httpsPort, wanted.bindAll, errors) {
            certificates.prepare(if (wanted.bindAll) addresses else emptyList())
        }
        mutableState.update {
            it.copy(
                httpsPort = https?.port ?: 0,
                error = errors.joinToString("\n").ifEmpty { null }
            )
        }
        // El puerto puede quedar libre más tarde, por ejemplo al cerrarse otra app.
        retry?.cancel()
        if (errors.isNotEmpty()) {
            retry = scope.launch {
                delay(RETRY_MS)
                recheck.update { it + 1 }
            }
        }
    }

    private fun reconcileServer(
        current: Binding?,
        serve: Boolean,
        port: Int,
        allInterfaces: Boolean,
        errors: MutableList<String>,
        tls: () -> TlsSetup?
    ): Binding? {
        if (!serve) {
            current?.server?.close()
            return null
        }
        return try {
            val setup = tls()
            val upToDate = current != null &&
                current.server.isRunning &&
                current.port == port &&
                current.allInterfaces == allInterfaces &&
                current.tls == setup
            if (upToDate) return current
            current?.server?.close()
            val server = HttpServer.start(port, allInterfaces, setup?.sslContext, log, handler = router)
            Binding(port, allInterfaces, setup, server)
        } catch (e: Exception) {
            current?.server?.close()
            log.warning("cannot serve on port $port", e)
            errors += e.message ?: e.toString()
            null
        }
    }

    private fun applyPrinter(config: PrinterConfig) {
        queue?.close()
        queue = printers.create(config)?.let { PrintQueue(it, log) }
        log.info("printer: ${config.describe().ifEmpty { "none" }}")
        mutableState.update { it.copy(printer = config, printerStatus = null) }
    }

    private fun print(data: ByteArray): PrintResult = queue?.print(data) ?: PrintResult.Failed("no printer configured")

    suspend fun testPrint(paperWidthMm: Int): PrintResult =
        printOwn(BuiltInJobs.testTicket(paperWidthMm, state.value.printer.describe()))

    suspend fun openDrawer(): PrintResult = printOwn(BuiltInJobs.openDrawer())

    private suspend fun printOwn(job: ByteArray) = withContext(Dispatchers.IO) { print(job).also { refresh() } }

    fun refresh() = mutableState.update { it.copy(printerStatus = queue?.lastStatus) }

    fun clearJobs() = journal.clear()

    private fun localAddresses(): List<String> = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
    } catch (_: SocketException) {
        emptyList()
    }

    private companion object {
        const val RETRY_MS = 10_000L
    }
}
