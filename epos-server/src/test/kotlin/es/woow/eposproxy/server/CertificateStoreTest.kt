// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

import java.io.File
import java.net.URL
import java.security.KeyStore
import java.security.cert.CertPathValidator
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateFactory
import java.security.cert.PKIXParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.TrustManagerFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CertificateStoreTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val directory by lazy { File(folder.root, "certs") }

    private fun readCa(file: File) = file.inputStream().use {
        CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
    }

    private fun get(url: String, trusted: X509Certificate): String {
        val trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("ca", trusted)
        }
        val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(trust) }.trustManagers
        val context = SSLContext.getInstance("TLS").apply { init(null, managers, null) }
        val connection = URL(url).openConnection() as HttpsURLConnection
        connection.sslSocketFactory = context.socketFactory
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        return connection.inputStream.use { it.readBytes().decodeToString() }
    }

    @Test
    fun servesHttpsToClientsThatTrustTheExportedCa() {
        val store = CertificateStore(directory)
        val tls = store.prepare(listOf("192.168.1.20", "8.8.8.8", "fe80::1"))
        val router = EposRouter({ PrintResult.Printed })
        HttpServer.start(0, allInterfaces = false, tls = tls.sslContext, handler = router).use { server ->
            val ca = readCa(store.authorityCertificate)
            assertEquals("Hello from ePOS proxy", get("https://127.0.0.1:${server.port}/", ca))
            assertEquals("Hello from ePOS proxy", get("https://localhost:${server.port}/", ca))

            val other = CertificateIssuer().createAuthority().certificate
            assertThrows(SSLException::class.java) { get("https://127.0.0.1:${server.port}/", other) }
        }
    }

    @Test
    fun certificatesAreReusedUntilSomethingChanges() {
        var now = Date()
        val store = CertificateStore(directory) { now }
        val first = store.prepare(listOf("192.168.1.20"))
        val ca = store.authorityCertificate.readText()
        assertEquals(first, CertificateStore(directory) { now }.prepare(listOf("192.168.1.20")))

        val moved = store.prepare(listOf("192.168.1.21"))
        assertNotEquals("new IP", first, moved)

        now = Date(now.time + TimeUnit.DAYS.toMillis(380))
        assertNotEquals("about to expire", moved, store.prepare(listOf("192.168.1.21")))
        assertEquals("the CA must survive, users install it by hand", ca, store.authorityCertificate.readText())
    }

    @Test
    fun damagedFilesAreRegeneratedWithAMatchingExport() {
        val store = CertificateStore(directory)
        store.prepare(emptyList())
        File(directory, "authority.identity").writeText("garbage")
        val before = store.authorityCertificate.readText()
        val tls = store.prepare(emptyList())
        assertNotEquals(before, store.authorityCertificate.readText())
        HttpServer.start(0, false, tls.sslContext, handler = EposRouter({ PrintResult.Printed })).use { server ->
            assertTrue(get("https://127.0.0.1:${server.port}/", readCa(store.authorityCertificate)).isNotEmpty())
        }
    }

    @Test
    fun theCaCannotVouchForPublicAddresses() {
        val issuer = CertificateIssuer()
        val authority = issuer.createAuthority()
        validate(authority.certificate, issuer.createServer(authority, listOf("10.1.2.3")).certificate)
        assertThrows(CertPathValidatorException::class.java) {
            validate(authority.certificate, issuer.createServer(authority, listOf("93.184.216.34")).certificate)
        }
    }

    /** Java no aplica las restricciones del ancla, así que la CA va también dentro de la cadena. */
    private fun validate(ca: X509Certificate, leaf: X509Certificate) {
        val anchor = TrustAnchor(ca.subjectX500Principal, ca.publicKey, null)
        val parameters = PKIXParameters(setOf(anchor)).apply { isRevocationEnabled = false }
        val path = CertificateFactory.getInstance("X.509").generateCertPath(listOf(leaf, ca))
        CertPathValidator.getInstance("PKIX").validate(path, parameters)
    }
}
