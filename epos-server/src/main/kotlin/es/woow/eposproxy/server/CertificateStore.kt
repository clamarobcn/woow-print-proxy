// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/** Todo lo necesario para servir HTTPS. Dos valores iguales no exigen reiniciar el servidor. */
class TlsSetup internal constructor(val sslContext: SSLContext, private val certificate: X509Certificate) {
    override fun equals(other: Any?) = other is TlsSetup && other.certificate == certificate

    override fun hashCode() = certificate.hashCode()
}

/**
 * Certificados de este terminal, guardados en [directory]: una CA que el
 * usuario exporta e instala, y un certificado de servidor que se renueva solo
 * cuando va a caducar o cambia la IP.
 *
 * La carpeta debe ser privada de la app y quedar fuera de las copias de
 * seguridad: contiene la clave de la CA. La contraseña de los PKCS#12 es fija
 * porque el formato la exige, no porque proteja nada.
 */
class CertificateStore(private val directory: File, private val now: () -> Date = ::Date) {
    private val issuer = CertificateIssuer(now)
    private val authorityStore = File(directory, "authority.p12")
    private val serverStore = File(directory, "server.p12")

    /** Certificado público de la CA en PEM, para exportarlo. Existe tras [prepare]. */
    val authorityCertificate = File(directory, "ca.crt")

    /** Crea o renueva lo que haga falta para atender en [localAddresses]. */
    @Synchronized
    @Throws(IOException::class, GeneralSecurityException::class)
    fun prepare(localAddresses: List<String>): TlsSetup {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("cannot create $directory")
        val addresses = (listOf("127.0.0.1") + localAddresses.filter(::isPrivateIpv4)).distinct()

        var authority = load(authorityStore)?.takeIf { isFresh(it.certificate) }
        if (authority == null) {
            authority = issuer.createAuthority()
            save(authorityStore, authority)
        }
        if (!authorityCertificate.exists() || serverStore.lastModified() < authorityStore.lastModified()) {
            authorityCertificate.writeText(pem(authority.certificate))
        }

        val server = load(serverStore)?.takeIf { isUsable(it.certificate, authority, addresses) }
            ?: issuer.createServer(authority, addresses).also { save(serverStore, it, authority.certificate) }
        return TlsSetup(sslContext(server, authority.certificate), server.certificate)
    }

    private fun isFresh(certificate: X509Certificate): Boolean {
        val time = now().time
        return certificate.notBefore.time <= time && certificate.notAfter.time - time > RENEWAL_MARGIN_MS
    }

    private fun isUsable(certificate: X509Certificate, authority: Identity, addresses: List<String>): Boolean {
        val signed = try {
            certificate.verify(authority.certificate.publicKey)
            true
        } catch (_: GeneralSecurityException) {
            false
        }
        val names = certificate.subjectAlternativeNames.orEmpty().map { it[1] }
        return signed && isFresh(certificate) && names.containsAll(addresses)
    }

    private fun sslContext(server: Identity, authority: X509Certificate): SSLContext {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry(ALIAS, server.privateKey, PASSWORD, arrayOf(server.certificate, authority))
        }
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(store, PASSWORD) }.keyManagers
        return SSLContext.getInstance("TLS").apply { init(keyManagers, null, SecureRandom()) }
    }

    private fun load(file: File): Identity? {
        if (!file.exists()) return null
        return try {
            val store = KeyStore.getInstance(STORE_TYPE)
            file.inputStream().use { store.load(it, PASSWORD) }
            val key = store.getKey(ALIAS, PASSWORD) as? PrivateKey ?: return null
            Identity(key, store.getCertificate(ALIAS) as X509Certificate)
        } catch (_: IOException) {
            null // fichero dañado: se vuelve a generar
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    /** Escribe en un temporal y lo renombra: un corte de luz no deja el almacén a medias. */
    private fun save(file: File, identity: Identity, vararg issuers: X509Certificate) {
        val store = KeyStore.getInstance(STORE_TYPE).apply {
            load(null, null)
            setKeyEntry(ALIAS, identity.privateKey, PASSWORD, arrayOf(identity.certificate, *issuers))
        }
        val temporary = File(directory, file.name + ".tmp")
        temporary.outputStream().use { store.store(it, PASSWORD) }
        if (!temporary.renameTo(file)) throw IOException("cannot write $file")
    }

    private fun isPrivateIpv4(address: String): Boolean {
        if (!IPV4.matches(address)) return false
        val ip = InetAddress.getByName(address)
        return ip is Inet4Address && (ip.isSiteLocalAddress || ip.isLinkLocalAddress)
    }

    private fun pem(certificate: X509Certificate): String {
        val base64 = kotlin.io.encoding.Base64.encode(certificate.encoded).chunked(64).joinToString("\n")
        return "-----BEGIN CERTIFICATE-----\n$base64\n-----END CERTIFICATE-----\n"
    }

    private companion object {
        const val STORE_TYPE = "PKCS12"
        const val ALIAS = "epos"
        val PASSWORD = "epos-print-proxy".toCharArray()
        val RENEWAL_MARGIN_MS = TimeUnit.DAYS.toMillis(30)
        val IPV4 = Regex("\\d{1,3}(\\.\\d{1,3}){3}")
    }
}
