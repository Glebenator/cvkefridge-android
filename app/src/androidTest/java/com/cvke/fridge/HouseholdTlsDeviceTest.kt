// Check Android Keystore and the platform TLS provider on a disposable emulator.
package com.cvke.fridge

import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.Product
import com.cvke.fridge.household.AndroidSigningKeys
import com.cvke.fridge.household.PhoneConnection
import com.cvke.fridge.household.ShareSession
import com.cvke.fridge.household.SharedInventory
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class HouseholdTlsDeviceTest {
    @Test
    fun confirmCertificatesAndSyncWithNonExportableKeys() = runBlocking(Dispatchers.IO) {
        assumeTrue(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
        check(ApplicationProvider.getApplicationContext<FridgeApplication>() is DeviceTestApplication)
        val first = AndroidSigningKeys("household.test." + UUID.randomUUID())
        val second = AndroidSigningKeys("household.test." + UUID.randomUUID())
        try {
            val host = PhoneConnection(first.generate(), false, ShareSession())
            val guest = PhoneConnection(second.generate(), true, ShareSession())
            val code = CompletableDeferred<String>()
            val one = first.identity().certificate
            val two = second.identity().certificate
            loopback(
                { host.pair(it, { value -> code.complete(value) }, { cert -> assertEquals(two, cert) }) },
                { guest.pair(it, { value -> value == code.await() }, { cert -> assertEquals(one, cert) }) },
            )
            val soup = Product("soup", "Soup", Category.MEALS, null, null, null)
            val changes = listOf(Change("save", 1, "one", ChangeBody.ProductSaved(soup)))
            val source = SharedInventory({ changes }) { _, _, _ -> error("Unexpected write") }
            var received = emptyList<Change>()
            val target = SharedInventory({ received }) { _, log, session -> session.commit { received = log.changes } }
            loopback(
                { host.sync(it, two, source) },
                { guest.sync(it, one, target) },
            )
            assertEquals(changes, received)
        } finally {
            first.erase()
            second.erase()
        }
    }

    private suspend fun loopback(host: suspend (Socket) -> Unit, guest: suspend (Socket) -> Unit) = withTimeout(30_000) {
        val local = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        ServerSocket(0, 1, local).use { server ->
            Socket(Proxy.NO_PROXY).use { client ->
                client.connect(InetSocketAddress(local, server.localPort), 2000)
                server.accept().use { accepted ->
                    coroutineScope {
                        val service = async { host(accepted) }
                        guest(client)
                        service.await()
                    }
                }
            }
        }
    }
}
