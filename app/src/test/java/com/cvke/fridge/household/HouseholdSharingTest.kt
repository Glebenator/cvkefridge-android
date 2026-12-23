// Check disclosure, access changes, foreground work, key loss and recovery without a LAN.
package com.cvke.fridge.household

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.Product
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HouseholdSharingTest {
    @get:Rule
    val files = TemporaryFolder()

    private val wifi = WifiApproval(15, 120, "192.168.4.20", 24, "192.168.4.1")
    private val wifiReady = CompletableDeferred<Unit>()
    private val address = "192.168.4.21"
    private val access = AtomicBoolean(false)
    private val routeReads = AtomicInteger()
    private val link = TestLink()
    private val file by lazy { File(files.root, "household") }
    private val signing = TestSigningKeys()
    private val keys by lazy { HouseholdKeys(signing) { file } }
    private val product = Product("carrots", "Carrots", Category.PRODUCE, null, null, null)
    private val entry = Change("purchase", 2, "other", ChangeBody.ProductSaved(product))

    @Volatile
    private var changes = emptyList<Change>()
    private val stock = SharedInventory({ changes }) { _, log, session -> session.commit { changes = log.changes } }

    private class TestSigningKeys : SigningKeys {
        var key: PhoneIdentity? = null
        override fun identity() = key ?: throw PairingLost()
        override fun generate() = PhoneFixtures.first.also { key = it }
        override fun erase() {
            key = null
        }
    }

    private inner class TestLink : PhoneLink {
        override var approval = wifi
        val attempts = AtomicInteger()
        val listening = AtomicInteger()
        val watched = AtomicInteger()
        var readyToApply = CompletableDeferred<Unit>()
        var waitAtApply: CompletableDeferred<Unit>? = null

        @Volatile
        var lost: (() -> Unit)? = null
        val peerOffline = AtomicBoolean(false)
        val connected = AtomicBoolean(true)
        override fun active() = access.get() && connected.get()
        override fun observe(lost: () -> Unit): Closeable {
            watched.incrementAndGet()
            this.lost = lost
            return Closeable {
                this.lost = null
                watched.decrementAndGet()
            }
        }

        override fun peer(text: String): Inet4Address = WifiAddress.parse(text)?.takeIf {
            WifiAddress(WifiAddress.parse(approval.local)!!, approval.prefix).accepts(it)
        } ?: throw InvalidAddress()

        override suspend fun connect(peer: Inet4Address, session: ShareSession, action: suspend (Socket) -> Unit) {
            assertEquals(address, peer.hostAddress)
            attempts.incrementAndGet()
            if (peerOffline.get()) throw IOException()
            val source = listOf(entry)
            val remote = SharedInventory({
                readyToApply.complete(Unit)
                waitAtApply?.await()
                source
            }) { _, _, _ -> error("The peer already has the only change") }
            val result = PhoneFixtures.loopback(
                { PhoneConnection(PhoneFixtures.second, false, ShareSession()).sync(it, PhoneFixtures.first.certificate, remote) },
                action,
            )
            result.second?.let { throw it }
            result.first?.let { throw it }
        }

        override suspend fun listen(
            peer: Inet4Address?,
            session: ShareSession,
            ready: () -> Unit,
            action: suspend (Socket) -> Unit,
        ) {
            listening.incrementAndGet()
            try {
                ready()
                awaitCancellation()
            } finally {
                listening.decrementAndGet()
            }
        }
    }

    private suspend fun paired() {
        val identity = keys.generate(ShareSession())
        keys.save(PairedPhone(identity, PhoneFixtures.second.certificate, wifi, address), ShareSession())
    }

    private fun CoroutineScope.controller() = HouseholdSharing(this, keys, access::get, {
        routeReads.incrementAndGet()
        link
    }, stock) { wifiReady.await() }

    private suspend fun HouseholdSharing.waitFor(status: SharingStatus) = withTimeout(10_000) {
        state.first { it.status == status }
    }

    private suspend fun stopped() = withTimeout(3000) {
        while (link.watched.get() != 0 || link.listening.get() != 0) delay(5)
    }

    @Test
    fun onlyDifferentPrivateHostsOnThisSubnetAreEligible() {
        val local = WifiAddress(WifiAddress.parse(wifi.local)!!, wifi.prefix)
        assertTrue(local.accepts(WifiAddress.parse(address)!!))
        for (text in listOf("192.168.4.0", "192.168.4.255", "192.168.4.20", "192.168.5.20", "10.0.2.16")) {
            assertFalse(local.accepts(WifiAddress.parse(text)!!))
        }
        for (text in listOf(
            "127.0.0.1", "169.254.3.4", "0.0.0.0", "8.8.8.8", "224.0.0.1", "::1", "phone.local", "10.1", "10.0.0.256",
            "010.0.0.1", "10.0.0.1:80", "172.32.0.1", "10.0.0.-1", "192.168.1.1/24",
        )) assertNull(WifiAddress.parse(text))
        assertFalse(local.accepts(InetAddress.getLoopbackAddress()))
    }

    @Test
    fun soloUseAndPermissionDenialNeverOpenASocketOrReadTheRoute() = runBlocking {
        val app = controller()
        try {
            app.open()
            app.waitFor(SharingStatus.OFF)
            app.setup()
            app.waitFor(SharingStatus.ACCESS)
            assertEquals(0, routeReads.get())
            assertEquals(0, link.attempts.get())
            assertFalse(file.exists())
            access.set(true)
            app.setup()
            app.waitFor(SharingStatus.SETUP)
            assertEquals(0, link.watched.get())
            app.join("wrong")
            app.waitFor(SharingStatus.ADDRESS)
            app.host()
            app.waitFor(SharingStatus.LISTENING)
            assertEquals(1, link.listening.get())
            app.cancel()
            app.waitFor(SharingStatus.OFF)
            stopped()
            assertFalse(file.exists())
            assertNull(signing.key)
        } finally {
            app.close()
        }
    }

    @Test
    fun openingAndEditsWaitForTheUndoOfferToEndBeforeTheFirstTransfer() = runBlocking {
        paired()
        access.set(true)
        val app = controller()
        try {
            app.holdForUndo(true)
            app.open()
            app.waitFor(SharingStatus.WAITING)
            repeat(8) { app.changed() }
            delay(1100)
            assertEquals(0, link.attempts.get())
            assertTrue(changes.isEmpty())
            app.holdForUndo(false)
            app.waitFor(SharingStatus.SYNCED)
            assertEquals(listOf(entry), changes)
            assertEquals(1, link.attempts.get())
            app.holdForUndo(true)
            app.changed()
            app.pause()
            app.waitFor(SharingStatus.PAUSED)
            app.holdForUndo(false)
            delay(550)
            assertEquals(1, link.attempts.get())
        } finally {
            app.close()
        }
    }

    @Test
    fun editsAndResumeTriggerSyncButIdleAndBackgroundDoNotPoll() = runBlocking {
        paired()
        access.set(true)
        val app = controller()
        try {
            app.open()
            app.waitFor(SharingStatus.SYNCED)
            assertEquals(listOf(entry), changes)
            repeat(8) { app.changed() }
            app.waitFor(SharingStatus.SYNCING)
            app.waitFor(SharingStatus.SYNCED)
            delay(950)
            assertEquals(2, link.attempts.get())
            app.protectEdits(true)
            stopped()
            app.changed()
            app.protectEdits(false)
            app.waitFor(SharingStatus.SYNCED)
            assertEquals(3, link.attempts.get())
            app.pause()
            app.waitFor(SharingStatus.PAUSED)
            stopped()
            app.close()
            app.open()
            app.waitFor(SharingStatus.PAUSED)
            assertTrue(keys.load()!!.paused)
            app.retry()
            app.waitFor(SharingStatus.SYNCED)
            app.close()
            stopped()
            app.changed()
            delay(550)
            assertEquals(4, link.attempts.get())
            app.open()
            app.waitFor(SharingStatus.SYNCED)
            app.unpair()
            app.waitFor(SharingStatus.OFF)
            stopped()
            assertNull(keys.load())
            assertNull(signing.key)
            assertEquals(listOf(entry), changes)
        } finally {
            app.close()
        }
    }

    @Test
    fun anApprovedRouteIsStillAvailableAfterReconnectionOrRestart() = runBlocking {
        paired()
        val phone = checkNotNull(keys.load())
        assertTrue(phone.approved(wifi.copy(handle = 121)))
        assertTrue(phone.approved(wifi.copy(boot = 16, handle = 122)))
        assertFalse(phone.approved(wifi.copy(gateway = "192.168.4.2")))
        assertFalse(phone.approved(wifi.copy(gateway = "")))
        assertFalse(phone.approved(wifi.copy(prefix = 25)))
        assertFalse(phone.approved(wifi.copy(local = "192.168.4.42")))
    }

    @Test
    fun aSavedPairFromBeforeRouteChecksKeepsBothKeysAndAsksOnlyOnce() = runBlocking {
        access.set(true)
        val identity = keys.generate(ShareSession())
        keys.save(PairedPhone(identity, PhoneFixtures.second.certificate, wifi.copy(gateway = null), address), ShareSession())
        val app = controller()
        try {
            app.open()
            app.waitFor(SharingStatus.REVIEW_WIFI)
            assertEquals(0, link.attempts.get())
            app.approveWifi(address)
            app.waitFor(SharingStatus.SYNCED)
            app.close()
            stopped()
            link.approval = wifi.copy(boot = 16, handle = 125)
            app.open()
            app.waitFor(SharingStatus.SYNCED)
            val saved = checkNotNull(keys.load())
            assertEquals(PhoneFixtures.second.certificate, saved.peer)
            assertEquals(identity.certificate, saved.identity.certificate)
            assertEquals(2, link.attempts.get())
        } finally {
            app.close()
        }
    }

    @Test
    fun tappingSyncWhileOfflineStillWaitsForWifiToReturn() = runBlocking {
        paired()
        access.set(true)
        val offline = AtomicBoolean(true)
        val app = HouseholdSharing(this, keys, access::get, {
            if (offline.get()) throw NoWifi()
            link
        }, stock) { wifiReady.await() }
        try {
            app.open()
            app.waitFor(SharingStatus.WIFI)
            app.retry()
            app.waitFor(SharingStatus.WIFI)
            assertEquals(0, link.attempts.get())
            offline.set(false)
            wifiReady.complete(Unit)
            app.waitFor(SharingStatus.SYNCED)
            assertEquals(1, link.attempts.get())
        } finally {
            app.close()
        }
    }

    @Test
    fun theOfflineNoticeStaysUntilTheNextConnectionSucceeds() = runBlocking {
        paired()
        access.set(true)
        link.peerOffline.set(true)
        val app = controller()
        val finish = CompletableDeferred<Unit>()
        try {
            app.open()
            withTimeout(10_000) { app.state.first { it.notice == SharingStatus.WAITING } }
            app.protectEdits(true)
            link.peerOffline.set(false)
            link.waitAtApply = finish
            app.protectEdits(false)
            assertEquals(SharingStatus.WAITING, app.state.value.notice)
            assertEquals(SharingStatus.WAITING, app.waitFor(SharingStatus.WAITING).notice)
            withTimeout(10_000) { link.readyToApply.await() }
            assertEquals(SharingStatus.WAITING, app.state.value.notice)
            finish.complete(Unit)
            assertNull(app.waitFor(SharingStatus.SYNCED).notice)
        } finally {
            finish.complete(Unit)
            app.close()
        }
    }

    @Test
    fun routeRecoveryOnlyResumesInTheForegroundAfterRecheckingTheNetwork() = runBlocking {
        for (scenario in listOf("resume", "changed", "background", "pause", "beforeObserve", "beforeCallback")) {
            val ready = CompletableDeferred<Unit>()
            val app = HouseholdSharing(this, keys, access::get, { link }, stock) { ready.await() }
            access.set(true)
            if (file.exists()) keys.erase()
            link.approval = wifi
            paired()
            try {
                link.connected.set(scenario != "beforeObserve")
                app.open()
                if (scenario != "beforeObserve") {
                    app.waitFor(SharingStatus.SYNCED)
                    if (scenario == "beforeCallback") {
                        link.connected.set(false)
                        app.changed()
                    } else link.lost!!.invoke()
                }
                app.waitFor(SharingStatus.WIFI)
                stopped()
                val attempts = link.attempts.get()
                link.connected.set(true)
                link.approval = if (scenario == "changed") wifi.copy(gateway = "192.168.4.2") else wifi.copy(handle = 121)
                if (scenario == "background") app.close()
                if (scenario == "pause") {
                    app.pause()
                    app.waitFor(SharingStatus.PAUSED)
                }
                ready.complete(Unit)
                when (scenario) {
                    "resume", "beforeObserve", "beforeCallback" -> app.waitFor(SharingStatus.SYNCED)
                    "changed" -> app.waitFor(SharingStatus.REVIEW_WIFI)
                    else -> delay(50)
                }
                val resumed = scenario in listOf("resume", "beforeObserve", "beforeCallback")
                assertEquals(attempts + if (resumed) 1 else 0, link.attempts.get())
            } finally {
                app.close()
                stopped()
            }
        }
    }

    @Test
    fun aChangedAddressAndPermissionNeedReviewAndAStaleTapDoesNotApproveAnotherNetwork() = runBlocking {
        paired()
        val app = controller()
        try {
            app.open()
            assertTrue(app.waitFor(SharingStatus.ACCESS).paired)
            access.set(true)
            link.approval = wifi.copy(boot = 16, local = "192.168.4.42")
            app.retry()
            app.waitFor(SharingStatus.REVIEW_WIFI)
            assertEquals(0, link.attempts.get())
            link.approval = link.approval.copy(handle = 121)
            app.approveWifi(address)
            app.waitFor(SharingStatus.REVIEW_WIFI)
            assertEquals(0, link.attempts.get())
            app.approveWifi(address)
            app.waitFor(SharingStatus.SYNCED)
            assertEquals(1, link.attempts.get())
            access.set(false)
            app.open()
            app.waitFor(SharingStatus.ACCESS)
            stopped()
            app.changed()
            assertEquals(1, link.attempts.get())
        } finally {
            app.close()
        }
    }

    @Test
    fun restoreUnpairAndNetworkLossEachCancelAnInFlightTransfer() = runBlocking {
        for (reason in listOf("restore", "unpair", "lost")) {
            paired()
            access.set(true)
            val started = link.attempts.get()
            val release = CompletableDeferred<Unit>()
            link.readyToApply = CompletableDeferred()
            link.waitAtApply = release
            val app = controller()
            try {
                app.open()
                withTimeout(5000) {
                    while (link.attempts.get() == started) delay(5)
                    link.readyToApply.await()
                }
                when (reason) {
                    "restore" -> app.beforeRestore()
                    "unpair" -> app.unpair()
                    else -> link.lost!!.invoke()
                }
                release.complete(Unit)
                app.waitFor(if (reason == "lost") SharingStatus.WIFI else SharingStatus.OFF)
                stopped()
                assertEquals(emptyList<Change>(), changes)
                if (reason == "lost") assertNotNull(keys.load()) else assertNull(keys.load())
            } finally {
                app.close()
            }
        }
    }

    @Test
    fun ifThePhoneCannotSaveAPauseItStaysOfflineUntilThePersonUnpairs() = runBlocking {
        paired()
        access.set(true)
        val app = controller()
        try {
            app.open()
            app.waitFor(SharingStatus.SYNCED)
            val pending = File(file.path + ".new")
            assertTrue(pending.mkdir())
            val block = File(pending, "block")
            assertTrue(block.createNewFile())
            app.pause()
            app.waitFor(SharingStatus.OFF_FAILED)
            stopped()
            app.close()
            app.open()
            app.protectEdits(true)
            app.protectEdits(false)
            app.retry()
            delay(600)
            assertEquals(SharingStatus.OFF_FAILED, app.state.value.status)
            assertEquals(1, link.attempts.get())
            assertEquals(0, link.listening.get())
            app.unpair()
            app.waitFor(SharingStatus.OFF_FAILED)
            assertNull(signing.key)
            assertTrue(block.delete())
            app.unpair()
            app.waitFor(SharingStatus.OFF)
            assertNull(keys.load())
        } finally {
            app.close()
        }
    }

    @Test
    fun losingSavedKeysWhileOpenStopsTheListenerBeforeTheNextConnection() = runBlocking {
        access.set(true)
        for (loseFile in listOf(false, true)) {
            paired()
            val app = controller()
            try {
                app.open()
                app.waitFor(SharingStatus.SYNCED)
                val started = link.attempts.get()
                if (loseFile) assertTrue(file.delete()) else signing.key = PhoneFixtures.stranger
                app.changed()
                app.waitFor(SharingStatus.PAIR_AGAIN)
                stopped()
                assertEquals(started, link.attempts.get())
                assertEquals(listOf(entry), changes)
                app.unpair()
                app.waitFor(SharingStatus.OFF)
                assertNull(signing.key)
            } finally {
                app.close()
            }
        }
    }

    @Test
    fun aDifferentSigningKeyOrDamagedSettingsCannotResumeTheOldPairing() = runBlocking {
        paired()
        val valid = file.readBytes()
        signing.key = PhoneFixtures.stranger
        assertThrows(PairingLost::class.java) { runBlocking { keys.load() } }
        signing.key = PhoneFixtures.first
        for (damaged in listOf(valid.copyOf(valid.size - 1), valid + 1.toByte(), ByteArray(8192))) {
            file.writeBytes(damaged)
            assertThrows(PairingLost::class.java) { runBlocking { keys.load() } }
        }
        val app = controller()
        try {
            app.open()
            app.waitFor(SharingStatus.PAIR_AGAIN)
            assertEquals(0, routeReads.get())
            app.unpair()
            app.waitFor(SharingStatus.OFF)
            assertNull(keys.load())
        } finally {
            app.close()
        }
    }
}
