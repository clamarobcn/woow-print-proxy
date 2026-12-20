// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.TimeUnit
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.GeneralSubtree
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.asn1.x509.NameConstraints
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/** Un certificado con su clave privada. */
internal class Identity(val privateKey: PrivateKey, val certificate: X509Certificate)

/** Genera la CA del terminal y los certificados de servidor que firma. */
internal class CertificateIssuer(private val now: () -> Date = ::Date) {
    private val random = SecureRandom()

    /**
     * CA válida solo para `localhost` y direcciones privadas. El usuario la
     * instala como CA de confianza: aunque alguien extrajera su clave, no
     * serviría para suplantar sitios de Internet en los clientes que aplican
     * la restricción de nombres.
     */
    fun createAuthority(): Identity {
        val keys = newKeyPair()
        // El sufijo distingue las CA de varios terminales en el mismo almacén.
        val name = X500Name("CN=ePOS Print Proxy CA ${randomHex(3)},O=ePOS Print Proxy")
        val builder = builder(name, name, keys, AUTHORITY_DAYS)
            .addExtension(Extension.basicConstraints, true, BasicConstraints(0))
            .addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign))
            .addExtension(Extension.nameConstraints, true, privateNamesOnly())
            .addExtension(
                Extension.subjectKeyIdentifier,
                false,
                JcaX509ExtensionUtils().createSubjectKeyIdentifier(keys.public)
            )
        return Identity(keys.private, sign(builder, keys.private))
    }

    fun createServer(authority: Identity, ipAddresses: Collection<String>): Identity {
        val keys = newKeyPair()
        val names = listOf(GeneralName(GeneralName.dNSName, "localhost")) +
            ipAddresses.map { GeneralName(GeneralName.iPAddress, it) }
        val issuer = X500Name.getInstance(authority.certificate.subjectX500Principal.encoded)
        val extensions = JcaX509ExtensionUtils()
        val builder = builder(issuer, X500Name("CN=ePOS Print Proxy"), keys, SERVER_DAYS)
            .addExtension(Extension.basicConstraints, true, BasicConstraints(false))
            .addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.digitalSignature))
            .addExtension(Extension.extendedKeyUsage, false, ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth))
            .addExtension(Extension.subjectAlternativeName, false, GeneralNames(names.toTypedArray()))
            .addExtension(
                Extension.authorityKeyIdentifier,
                false,
                extensions.createAuthorityKeyIdentifier(authority.certificate.publicKey)
            )
        return Identity(keys.private, sign(builder, authority.privateKey))
    }

    private fun builder(issuer: X500Name, subject: X500Name, keys: KeyPair, days: Long): X509v3CertificateBuilder {
        val start = now().time - TimeUnit.DAYS.toMillis(1) // margen para relojes desajustados
        val end = now().time + TimeUnit.DAYS.toMillis(days)
        return JcaX509v3CertificateBuilder(issuer, serial(), Date(start), Date(end), subject, keys.public)
    }

    private fun sign(builder: X509v3CertificateBuilder, key: PrivateKey): X509Certificate {
        val encoded = builder.build(JcaContentSignerBuilder("SHA256withECDSA").build(key)).encoded
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(encoded)) as X509Certificate
    }

    private fun privateNamesOnly(): NameConstraints {
        val networks = listOf("127.0.0.0/8", "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16")
        val names = listOf(GeneralName(GeneralName.dNSName, "localhost")) +
            networks.map { GeneralName(GeneralName.iPAddress, it) }
        return NameConstraints(names.map(::GeneralSubtree).toTypedArray(), null)
    }

    /** P-256: lo admiten todos los Chrome y se genera al instante en terminales lentos. */
    private fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").run {
        initialize(256, random)
        generateKeyPair()
    }

    private fun serial() = BigInteger(127, random).setBit(0)

    private fun randomHex(bytes: Int) = ByteArray(bytes).also(random::nextBytes).joinToString("") { "%02X".format(it) }

    private companion object {
        const val AUTHORITY_DAYS = 3650L

        /** Máximo que aceptan los navegadores para certificados de servidor. */
        const val SERVER_DAYS = 397L
    }
}
