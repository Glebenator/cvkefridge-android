// Pair two phones after a code check and limit the lifetime of each socket.
package com.cvke.fridge.household

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.X509Certificate
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal class IncompatiblePhone : IOException()
internal class VerificationCancelled : IOException()
internal class SessionEnded : IOException()

internal class ShareSession(private val allowed: () -> Boolean = { true }) {
    private val transfers = Mutex()

    @Volatile
    private var stopped = false

    @Synchronized
    fun stop() {
        stopped = true
    }

    fun check() {
        checkRunning()
        if (!allowed()) throw SessionEnded()
    }

    fun checkRunning() {
        if (stopped) throw SessionEnded()
    }

    suspend fun transfer(action: suspend () -> Unit) = transfers.withLock {
        check()
        action()
    }

    fun commit(action: () -> Unit) {
        check()
        synchronized(this) {
            if (stopped) throw SessionEnded()
            action()
        }
    }
}

internal class PhoneConnection(
    private val identity: PhoneIdentity,
    private val client: Boolean,
    private val session: ShareSession,
) {
    suspend fun pair(
        socket: Socket,
        confirm: suspend (String) -> Boolean,
        remember: suspend (X509Certificate) -> Unit,
    ) = socket.bounded(PAIR_TIMEOUT) {
        session.check()
        val output = DataOutputStream(socket.getOutputStream())
        val input = DataInputStream(socket.getInputStream())
        output.writeInt(PAIR)
        val encoded = identity.certificate.encoded
        output.writeInt(encoded.size)
        output.write(encoded)
        output.flush()
        if (input.readInt() != PAIR) throw IncompatiblePhone()
        val size = input.readInt()
        if (size !in 1..MAX_CERTIFICATE_BYTES) throw IncompatiblePhone()
        val peer = readCertificate(ByteArray(size).also(input::readFully))
        if (peer == identity.certificate) throw PeerChanged()
        val hostKey = if (client) peer else identity.certificate
        val guestKey = if (client) identity.certificate else peer
        val fingerprint = MessageDigest.getInstance("SHA-256").apply {
            update(hostKey.fingerprint())
            update(guestKey.fingerprint())
        }.digest().toHexString().uppercase()
        if (!confirm(fingerprint)) throw VerificationCancelled()
        session.check()
        socket.soTimeout = PAIR_TIMEOUT.toInt()
        exchange(PAIR, input, output)
        socket.soTimeout = READ_TIMEOUT
        identity.connect(socket, client, peer).use { tls ->
            val securedInput = DataInputStream(tls.inputStream)
            val securedOutput = DataOutputStream(tls.outputStream)
            exchange(PAIR, securedInput, securedOutput)
            session.check()
            remember(peer)
            session.check()
            exchange(SAVED, securedInput, securedOutput)
        }
    }

    suspend fun sync(socket: Socket, peer: X509Certificate, stock: SharedInventory) = socket.bounded(SYNC_TIMEOUT) {
        session.check()
        identity.connect(socket, client, peer).use { tls ->
            val input = DataInputStream(tls.inputStream.buffered())
            val output = DataOutputStream(tls.outputStream.buffered())
            val takesTurnFirst = identity.certificate.fingerprint().toHexString() < peer.fingerprint().toHexString()
            if (!takesTurnFirst) exchange(SYNC, input, output)
            session.transfer {
                if (takesTurnFirst) exchange(SYNC, input, output)
                LogExchange(input, output, client, session).sync(stock)
            }
        }
    }

    private fun exchange(code: Int, input: DataInputStream, output: DataOutputStream) {
        output.writeInt(code)
        output.flush()
        if (input.readInt() != code) throw IncompatiblePhone()
    }

    companion object {
        const val PAIR = 0x46504102
        const val SYNC = 0x46535902
        private const val SAVED = 0x464f4b02
        private const val PAIR_TIMEOUT = 150_000L
        private const val SYNC_TIMEOUT = 60_000L
    }
}

private const val READ_TIMEOUT = 12_000

internal suspend fun <T> Socket.bounded(timeout: Long, action: suspend () -> T): T = withContext(Dispatchers.IO) {
    use {
        soTimeout = READ_TIMEOUT
        tcpNoDelay = true
        withTimeout(timeout) {
            coroutineScope {
                val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        runCatching { close() }
                    }
                }
                try {
                    action().also { currentCoroutineContext().ensureActive() }
                } finally {
                    closer.cancel()
                }
            }
        }
    }
}
