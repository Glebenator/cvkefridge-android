// Create disposable TLS identities and connect two sockets on the host loopback interface.
package com.cvke.fridge.household

import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

internal object PhoneFixtures {
    val first by lazy { createPhone() }
    val second by lazy { createPhone() }
    val stranger by lazy { createPhone() }

    private fun createPhone(): PhoneIdentity {
        val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
        val tool = File(System.getProperty("java.home"), if (windows) "bin/keytool.exe" else "bin/keytool")
        val folder = Files.createTempDirectory("household-test").toFile()
        val file = File(folder, "phone.p12")
        val password = UUID.randomUUID().toString()
        try {
            val builder = ProcessBuilder(
                tool.path, "-genkeypair", "-alias", "phone", "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", "CN=Phone", "-validity", "1", "-keystore", file.path, "-storetype", "PKCS12",
                "-storepass:env", "PHONE_TEST_PASS", "-noprompt",
            )
            builder.environment()["PHONE_TEST_PASS"] = password
            val process = builder.redirectErrorStream(true).start()
            process.inputStream.use { it.readBytes() }
            check(process.waitFor() == 0)
            val store = KeyStore.getInstance("PKCS12")
            file.inputStream().use { store.load(it, password.toCharArray()) }
            return PhoneIdentity(
                store.getKey("phone", password.toCharArray()) as PrivateKey,
                store.getCertificate("phone") as X509Certificate,
            )
        } finally {
            file.delete()
            folder.delete()
        }
    }

    suspend fun loopback(
        host: suspend (Socket) -> Unit,
        guest: suspend (Socket) -> Unit,
    ): Pair<Throwable?, Throwable?> = withContext(Dispatchers.IO) {
        val address = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        ServerSocket(0, 1, address).use { server ->
            Socket(Proxy.NO_PROXY).use { client ->
                client.connect(InetSocketAddress(address, server.localPort), 2000)
                server.accept().use { accepted ->
                    coroutineScope {
                        val service = async { runCatching { accepted.use { host(it) } }.exceptionOrNull() }
                        val join = async { runCatching { client.use { guest(it) } }.exceptionOrNull() }
                        service.await() to join.await()
                    }
                }
            }
        }
    }
}
