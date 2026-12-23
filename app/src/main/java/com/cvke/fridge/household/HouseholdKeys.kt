// Keep the private signing key in Android Keystore and the approved peer outside backups.
package com.cvke.fridge.household

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import javax.security.auth.x500.X500Principal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class PairingLost : IOException()

internal class PairedPhone(
    val identity: PhoneIdentity,
    val peer: X509Certificate,
    val wifi: WifiApproval,
    val address: String,
    val paused: Boolean = false,
) {
    fun approved(current: WifiApproval) = current.gateway != null && wifi.gateway == current.gateway &&
        wifi.local == current.local && wifi.prefix == current.prefix

    fun pause() = PairedPhone(identity, peer, wifi, address, paused = true)
}

private const val LEGACY_PAIRING = 0x46535902
private const val PAIRING_FILE = 0x46504801

internal class PairingFile(private val file: File) {
    private val pending = File(file.path + ".new")

    fun exists() = !Files.notExists(file.toPath())

    fun read(identity: PhoneIdentity): PairedPhone {
        if (file.length() !in 1L..MAX_CERTIFICATE_BYTES + 128L) throw PairingLost()
        return DataInputStream(file.inputStream().buffered()).use { input ->
            val format = input.readInt()
            if (format != PAIRING_FILE && format != LEGACY_PAIRING) throw PairingLost()
            val pin = ByteArray(32).also(input::readFully)
            if (!pin.contentEquals(identity.certificate.fingerprint())) throw PairingLost()
            val size = input.readInt()
            if (size !in 1..MAX_CERTIFICATE_BYTES) throw PairingLost()
            val peer = readCertificate(ByteArray(size).also(input::readFully))
            val wifi = WifiApproval(
                input.readInt(), input.readLong(), input.readUTF(), input.readInt(),
                if (format == LEGACY_PAIRING) null else input.readUTF(),
            )
            val address = input.readUTF()
            val paused = input.readUnsignedByte()
            if (paused !in 0..1) throw PairingLost()
            if (peer == identity.certificate || input.read() != -1) throw PairingLost()
            val local = WifiAddress.parse(wifi.local) ?: throw PairingLost()
            val other = WifiAddress.parse(address) ?: throw PairingLost()
            if (!WifiAddress(local, wifi.prefix).accepts(other)) throw PairingLost()
            PairedPhone(identity, peer, wifi, address, paused == 1)
        }
    }

    fun save(phone: PairedPhone, session: ShareSession) {
        try {
            pending.outputStream().use { stream ->
                val output = DataOutputStream(stream.buffered())
                val gateway = phone.wifi.gateway
                output.writeInt(if (gateway == null) LEGACY_PAIRING else PAIRING_FILE)
                output.write(phone.identity.certificate.fingerprint())
                val peer = phone.peer.encoded
                output.writeInt(peer.size)
                output.write(peer)
                output.writeInt(phone.wifi.boot)
                output.writeLong(phone.wifi.handle)
                output.writeUTF(phone.wifi.local)
                output.writeInt(phone.wifi.prefix)
                if (gateway != null) output.writeUTF(gateway)
                output.writeUTF(phone.address)
                output.writeBoolean(phone.paused)
                output.flush()
                stream.fd.sync()
            }
            session.commit { Files.move(pending.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING) }
        } finally {
            pending.delete()
        }
    }

    fun erase() {
        Files.deleteIfExists(file.toPath())
        Files.deleteIfExists(pending.toPath())
    }
}

internal class HouseholdKeys(
    private val signing: SigningKeys = AndroidSigningKeys(),
    file: () -> File,
) {
    private val settings by lazy { PairingFile(file()) }
    private val operations = Mutex()
    private var active: ShareSession? = null

    @Synchronized
    fun begin(allowed: () -> Boolean): ShareSession {
        active?.stop()
        return ShareSession(allowed).also { active = it }
    }

    @Synchronized
    private fun revoke(): Boolean {
        val previous = active
        previous?.stop()
        active = null
        return previous != null
    }

    private suspend fun <T> serialized(block: () -> T): T = withContext(Dispatchers.IO) { operations.withLock { block() } }

    suspend fun load(): PairedPhone? = serialized {
        if (!settings.exists()) return@serialized null
        try {
            settings.read(signing.identity())
        } catch (_: GeneralSecurityException) {
            throw PairingLost()
        } catch (_: IOException) {
            throw PairingLost()
        } catch (_: IllegalArgumentException) {
            throw PairingLost()
        }
    }

    suspend fun generate(session: ShareSession): PhoneIdentity = serialized {
        session.check()
        if (settings.exists()) throw PairingLost()
        signing.generate()
    }

    suspend fun checkPairing(phone: PairedPhone) {
        val saved = load() ?: throw PairingLost()
        if (saved.paused || saved.peer != phone.peer || saved.identity.certificate != phone.identity.certificate ||
            saved.wifi != phone.wifi || saved.address != phone.address
        ) throw PairingLost()
    }

    suspend fun save(phone: PairedPhone, session: ShareSession) = serialized {
        session.check()
        if (signing.identity().certificate != phone.identity.certificate) throw PairingLost()
        if (phone.paused) revoke()
        settings.save(phone, session)
    }

    suspend fun erase() = serialized {
        val hadSession = revoke()
        val paired = settings.exists()
        try {
            settings.erase()
        } finally {
            if (paired || hadSession) signing.erase()
        }
    }
}

internal interface SigningKeys {
    fun identity(): PhoneIdentity
    fun generate(): PhoneIdentity
    fun erase()
}

internal class AndroidSigningKeys(private val alias: String = "com.cvke.fridge.household") : SigningKeys {
    private val provider = "AndroidKeyStore"

    private fun keystore() = KeyStore.getInstance(provider).apply { load(null) }

    override fun generate(): PhoneIdentity {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setCertificateSubject(X500Principal("CN=Phone"))
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_NONE)
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, provider).apply {
            initialize(spec)
            generateKeyPair()
        }
        return identity()
    }

    override fun identity(): PhoneIdentity {
        val store = keystore()
        val privateKey = store.getKey(alias, null) as? PrivateKey ?: throw PairingLost()
        val certificate = store.getCertificate(alias) as? X509Certificate ?: throw PairingLost()
        return PhoneIdentity(privateKey, certificate)
    }

    override fun erase() = keystore().deleteEntry(alias)
}
