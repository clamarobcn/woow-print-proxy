// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager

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
 * seguridad: contiene la clave de la CA sin cifrar. No se usa PKCS#12 porque
 * en Android abrirlo tarda varios segundos, y con una contraseña fija dentro
 * de la propia app tampoco la protegería.
 */
class CertificateStore(private val directory: File, private val now: () -> Date = ::Date) {
    private val issuer = CertificateIssuer(now)
    private val authorityFile = File(directory, "authority.identity")
    private val serverFile = File(directory, "server.identity")

    /** Certificado público de la CA en PEM, para exportarlo. Existe tras [prepare]. */
    val authorityCertificate = File(directory, "ca.crt")

    /** Crea o renueva lo que haga falta para atender en [localAddresses]. */
    @Synchronized
    @Throws(IOException::class, GeneralSecurityException::class)
    fun prepare(localAddresses: List<String>): TlsSetup {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("cannot create $directory")
        val addresses = (listOf("127.0.0.1") + localAddresses.filter(::isPrivateIpv4)).distinct()

        val authority = load(authorityFile)?.takeIf { isFresh(it.certificate) }
            ?: issuer.createAuthority().also { save(authorityFile, it) }
        val exported = pem(authority.certificate)
        if (!authorityCertificate.exists() || authorityCertificate.readText() != exported) {
            authorityCertificate.writeText(exported)
        }

        val server = load(serverFile)?.takeIf { isUsable(it.certificate, authority, addresses) }
            ?: issuer.createServer(authority, addresses).also { save(serverFile, it) }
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
        val keyManager = SingleKeyManager(server.privateKey, arrayOf(server.certificate, authority))
        return SSLContext.getInstance("TLS").apply { init(arrayOf(keyManager), null, SecureRandom()) }
    }

    private fun load(file: File): Identity? {
        if (!file.exists()) return null
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(input.readBlock()))
                val certificate = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(input.readBlock())) as X509Certificate
                Identity(key, certificate)
            }
        } catch (_: IOException) {
            null // fichero dañado: se vuelve a generar
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    /** Escribe en un temporal y lo renombra: un corte de luz no deja el fichero a medias. */
    private fun save(file: File, identity: Identity) {
        val temporary = File(directory, file.name + ".tmp")
        DataOutputStream(temporary.outputStream().buffered()).use { output ->
            for (block in listOf(identity.privateKey.encoded, identity.certificate.encoded)) {
                output.writeInt(block.size)
                output.write(block)
            }
        }
        if (!temporary.renameTo(file)) throw IOException("cannot write $file")
    }

    private fun DataInputStream.readBlock(): ByteArray {
        val size = readInt()
        if (size !in 1..MAX_BLOCK_BYTES) throw IOException("bad block size $size")
        return ByteArray(size).also(::readFully)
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
        const val MAX_BLOCK_BYTES = 64 * 1024
        val RENEWAL_MARGIN_MS = TimeUnit.DAYS.toMillis(30)
        val IPV4 = Regex("\\d{1,3}(\\.\\d{1,3}){3}")
    }
}

/** Ofrece siempre el mismo certificado de servidor, sin pasar por un `KeyStore`. */
private class SingleKeyManager(private val key: PrivateKey, private val chain: Array<X509Certificate>) :
    X509ExtendedKeyManager() {
    private fun alias(keyType: String?) = if (keyType != null && keyType.startsWith(key.algorithm)) ALIAS else null

    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = alias(keyType)

    override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) =
        alias(keyType)

    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) =
        alias(keyType)?.let { arrayOf(it) }

    override fun getCertificateChain(alias: String?) = chain

    override fun getPrivateKey(alias: String?) = key

    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null

    override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = null

    private companion object {
        const val ALIAS = "server"
    }
}
