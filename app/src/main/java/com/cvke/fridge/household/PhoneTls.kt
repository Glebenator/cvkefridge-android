// Authenticate each TLS 1.3 connection with the two certificates that the household verified.
package com.cvke.fridge.household

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509KeyManager

internal class PeerChanged : IOException()

internal class PhoneIdentity(private val key: PrivateKey, val certificate: X509Certificate) : X509KeyManager {
    private val alias = "household"

    init {
        checkCertificate(certificate)
    }

    fun connect(socket: Socket, client: Boolean, peer: X509Certificate): SSLSocket {
        if (certificate == peer) throw PeerChanged()
        checkCertificate(peer)
        val anchors = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null)
            setCertificateEntry("peer", peer)
        }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(anchors) }
        val tls = SSLContext.getInstance("TLS").apply { init(arrayOf(this@PhoneIdentity), trust.trustManagers, null) }
        val secure = tls.socketFactory.createSocket(socket, socket.inetAddress.hostAddress, socket.port, true) as SSLSocket
        secure.useClientMode = client
        secure.enabledProtocols = arrayOf("TLSv1.3")
        if (!client) secure.needClientAuth = true
        try {
            secure.startHandshake()
        } catch (_: SSLHandshakeException) {
            throw PeerChanged()
        }
        if (secure.session.peerCertificates.singleOrNull() != peer) throw PeerChanged()
        return secure
    }

    override fun getCertificateChain(alias: String) = if (alias == this.alias) arrayOf(certificate) else null

    override fun getPrivateKey(alias: String) = key.takeIf { alias == this.alias }

    override fun getClientAliases(type: String, issuers: Array<out Principal>?) = aliases(type)

    override fun getServerAliases(type: String, issuers: Array<out Principal>?) = aliases(type)

    override fun chooseClientAlias(types: Array<out String>, issuers: Array<out Principal>?, socket: Socket?) =
        alias.takeIf { "EC" in types }

    override fun chooseServerAlias(type: String, issuers: Array<out Principal>?, socket: Socket?) = aliases(type)?.first()

    private fun aliases(type: String) = if (type == "EC") arrayOf(alias) else null
}

internal const val MAX_CERTIFICATE_BYTES = 4096

internal fun readCertificate(encoded: ByteArray): X509Certificate {
    if (encoded.size !in 1..MAX_CERTIFICATE_BYTES) throw PeerChanged()
    val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(encoded)) as X509Certificate
    if (!encoded.contentEquals(cert.encoded)) throw PeerChanged()
    checkCertificate(cert)
    return cert
}

private fun checkCertificate(cert: X509Certificate) {
    if (cert.publicKey.algorithm != "EC" || cert.subjectX500Principal != cert.issuerX500Principal ||
        cert.encoded.size > MAX_CERTIFICATE_BYTES
    ) throw PeerChanged()
    cert.checkValidity()
    cert.verify(cert.publicKey)
}

internal fun X509Certificate.fingerprint(): ByteArray = MessageDigest.getInstance("SHA-256").digest(encoded)
