// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.woow.eposproxy.printer.PrinterConfig
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Prueba la app entera en un dispositivo: arranca el servicio real con una
 * impresora TCP de mentira, le envía los fixtures con OkHttp como haría Chrome
 * y compara lo que llega a la impresora con los ficheros golden.
 */
@RunWith(AndroidJUnit4::class)
class ProxyEndToEndTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = ProxyApp.from(instrumentation.targetContext)
    private val assets = instrumentation.context.assets
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()

    private val printer = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    private val tickets = LinkedBlockingQueue<ByteArray>()

    @Before
    fun startProxy() {
        thread(isDaemon = true) {
            try {
                while (true) printer.accept().use { tickets += it.getInputStream().readBytes() }
            } catch (_: SocketException) {
                // Cerrada al acabar el test.
            }
        }
        val target = PrinterConfig.Tcp("127.0.0.1", printer.localPort)
        configure { Settings(port = PORT, httpsPort = HTTPS_PORT, httpsEnabled = true, printer = target) }
        ProxyService.start(app)
        waitForState { it.port == PORT && it.httpsPort == HTTPS_PORT && it.printer == target }
        app.controller.clearJobs()
    }

    @After
    fun stopProxy() {
        configure { Settings(serverEnabled = false) }
        ProxyService.stop(app)
        waitForState { !it.running }
        printer.close()
    }

    private fun configure(change: (Settings) -> Settings) = runBlocking { app.settings.update(change) }

    /** Si no llega al estado esperado, el error incluye qué estaba haciendo cada hilo. */
    private fun waitForState(condition: (ProxyState) -> Boolean) = runBlocking {
        withTimeoutOrNull(15_000) { app.controller.state.first(condition) }
            ?: throw AssertionError("stuck in ${app.controller.state.value}\n${threadDump()}")
    }

    private fun threadDump() = Thread.getAllStackTraces().entries
        .filter { (_, stack) -> stack.any { "eposproxy" in it.className || "datastore" in it.className } }
        .joinToString("\n") { (thread, stack) -> thread.name + stack.joinToString("") { "\n  $it" } }

    private fun post(body: ByteArray, base: String = "http://127.0.0.1:$PORT", http: OkHttpClient = client): String {
        val request = Request.Builder()
            .url("$base/cgi-bin/epos/service.cgi?devid=local_printer&timeout=15000")
            .header("Origin", "https://example.odoo.com")
            .post(body.toRequestBody("text/plain;charset=UTF-8".toMediaType()))
            .build()
        return http.newCall(request).execute().use {
            assertEquals(200, it.code)
            assertEquals("*", it.header("Access-Control-Allow-Origin"))
            it.body!!.string()
        }
    }

    private fun asset(path: String) = assets.open(path).use { it.readBytes() }

    private fun nextTicket() = tickets.poll(10, TimeUnit.SECONDS) ?: throw AssertionError("nothing was printed")

    @Test
    fun fixturesReachThePrinterByteForByte() {
        val golden = assets.list("golden").orEmpty().toSet()
        val names = assets.list("fixtures").orEmpty().map { it.removeSuffix(".xml") }
        assertTrue("$names", names.size >= 7)
        for (name in names) {
            val reply = post(asset("fixtures/$name.xml"))
            if ("$name.bin" in golden) {
                assertTrue("$name: $reply", "success=\"true\" code=\"\"" in reply)
                assertArrayEquals(name, asset("golden/$name.bin"), nextTicket())
            } else {
                assertTrue("$name: $reply", "success=\"false\" code=\"SchemaError\"" in reply)
            }
        }
        assertTrue("rejected documents must not print", tickets.isEmpty())
        assertEquals(names.size, app.controller.state.value.jobs.size)
    }

    @Test
    fun unreachablePrinterIsReported() {
        printer.close()
        val reply = post(asset("fixtures/odoo-cashdrawer.xml"))
        assertTrue(reply, "success=\"false\" code=\"EX_BADPORT\"" in reply)
    }

    @Test
    fun httpsWorksForClientsThatTrustTheExportedCa() {
        val file = app.controller.authorityCertificate ?: throw AssertionError("no CA certificate")
        val reply = post(
            asset("fixtures/odoo-cashdrawer.xml"),
            base = "https://127.0.0.1:$HTTPS_PORT",
            http = clientTrusting(file)
        )
        assertTrue(reply, "success=\"true\"" in reply)
        assertArrayEquals(asset("golden/odoo-cashdrawer.bin"), nextTicket())
    }

    private fun clientTrusting(certificate: File): OkHttpClient {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            val ca = certificate.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
            setCertificateEntry("ca", ca)
        }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(store) }.trustManagers.first() as X509TrustManager
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        return client.newBuilder().sslSocketFactory(context.socketFactory, trust).build()
    }

    private companion object {
        // Distintos de los de serie, por si la app publicada está en marcha.
        const val PORT = 18080
        const val HTTPS_PORT = 18043
    }
}
