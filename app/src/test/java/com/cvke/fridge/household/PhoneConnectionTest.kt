// Exercise pairing, certificate checks, interrupted commits and repeated sync over real TLS.
package com.cvke.fridge.household

import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ChangeCodec
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.Product
import com.cvke.fridge.data.ChangeLogStore
import com.cvke.fridge.data.InventoryChanged
import com.cvke.fridge.household.PhoneFixtures.first
import com.cvke.fridge.household.PhoneFixtures.loopback
import com.cvke.fridge.household.PhoneFixtures.second
import com.cvke.fridge.inventory.InventoryAction
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PhoneConnectionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val today = CalendarDate.parse("2026-12-18")!!
    private val food = Product("rice", "Rice", Category.GRAINS, MeasureUnit.CUP, null, null, "A \"note\" with [brackets] {here}")
    private val batch = Batch("bowl", food.id, 6000, "fridge", today, null)
    private val initial = listOf(
        Change("one", 1, "phone", ChangeBody.ProductSaved(food)),
        Change("two", 2, "phone", ChangeBody.BatchAdded(batch)),
    )
    private val take = Change("take", 3, "first", ChangeBody.BatchUsed(batch.id, 4000, today))
    private val extra = Change("extra", 3, "second", ChangeBody.BatchAdded(batch.copy(id = "cup", quantity = 2000)))

    private inner class Phone(val file: File, start: List<Change>) {
        val session = ShareSession()
        val store = ChangeLogStore(file)
        var beforeMove: suspend () -> Unit = {}
        var atMove: () -> Unit = {}
        val writes = AtomicInteger()
        val reads = AtomicInteger()

        @Volatile
        var changes = start
        val stock = SharedInventory(
            read = {
                reads.incrementAndGet()
                changes
            },
            install = { expected, log, session ->
                beforeMove()
                store.installMerge(expected, log.changes) { move ->
                    atMove()
                    session.commit(move)
                }
                changes = log.changes
                writes.incrementAndGet()
            },
        )
    }

    private suspend fun phone(log: List<Change>) =
        Phone(File(folder.newFolder(), "changes.jsonl"), log).also { it.store.replace(log) }

    private suspend fun Phone.edit(action: InventoryAction, origin: String, at: Long) {
        changes = changes.after(action, origin, at)
        store.replace(changes)
    }

    private suspend fun sync(a: Phone, b: Phone, client: PhoneIdentity = second) = loopback(
        { socket -> PhoneConnection(first, false, a.session).sync(socket, second.certificate, a.stock) },
        { socket -> PhoneConnection(client, true, b.session).sync(socket, first.certificate, b.stock) },
    )

    private fun Pair<Throwable?, Throwable?>.succeeded() {
        first?.let { throw it }
        second?.let { throw it }
    }

    @Test
    fun bothPeopleSeeTheSameCodeAndMustApproveBeforeEitherCredentialIsSaved() = runBlocking {
        val code = CompletableDeferred<String>()
        val onFirst = CompletableDeferred<X509Certificate>()
        val onSecond = CompletableDeferred<X509Certificate>()
        val host = PhoneConnection(first, false, ShareSession())
        val guest = PhoneConnection(second, true, ShareSession())
        loopback(
            { socket -> host.pair(socket, { code.complete(it) }, { onFirst.complete(it) }) },
            { socket ->
                guest.pair(socket, {
                    assertEquals(64, it.length)
                    assertEquals(code.await(), it)
                    assertFalse(onFirst.isCompleted || onSecond.isCompleted)
                    true
                }, { onSecond.complete(it) })
            },
        ).succeeded()
        assertEquals(second.certificate, onFirst.await())
        assertEquals(first.certificate, onSecond.await())
        var saved = false
        val refused = loopback(
            { socket -> host.pair(socket, { true }, { saved = true }) },
            { socket -> guest.pair(socket, { false }, { saved = true }) },
        )
        assertFalse(saved)
        assertTrue(refused.first is IOException && refused.second is VerificationCancelled)
    }

    @Test
    fun aLostConnectionBetweenSavingAndAcknowledgingCannotReportAPairedSession() = runBlocking {
        for (saveBoth in listOf(false, true)) {
            val stored = CompletableDeferred<X509Certificate>()
            var alsoSaved: X509Certificate? = null
            val result = loopback(
                { socket ->
                    PhoneConnection(first, false, ShareSession()).pair(socket, { true }) { stored.complete(it) }
                },
                { socket ->
                    PhoneConnection(second, true, ShareSession()).pair(socket, { true }) {
                        stored.await()
                        if (saveBoth) alsoSaved = it
                        throw IOException()
                    }
                },
            )
            assertNotNull(result.first)
            assertNotNull(result.second)
            assertEquals(second.certificate, stored.await())
            assertEquals(if (saveBoth) first.certificate else null, alsoSaved)
        }
    }

    @Test
    fun unpairedKeysAndWrongProtocolCannotReadInventory() = runBlocking {
        val a = phone(initial)
        val b = phone(emptyList())
        val failed = sync(a, b, PhoneFixtures.stranger)
        assertNotNull(failed.first)
        assertNotNull(failed.second)
        assertEquals(0, a.reads.get() + b.reads.get())
        val wrong = loopback(
            { socket -> PhoneConnection(first, false, a.session).sync(socket, second.certificate, a.stock) },
            { socket ->
                second.connect(socket, true, first.certificate).use { tls ->
                    DataOutputStream(tls.outputStream).writeInt(PhoneConnection.SYNC + 1)
                    DataInputStream(tls.inputStream).readInt()
                }
            },
        )
        assertTrue(wrong.first is IncompatiblePhone)
        assertEquals(0, a.reads.get())
        assertEquals(initial, a.store.read())
        assertEquals(emptyList<Change>(), b.store.read())
    }

    @Test
    fun initialCopyAnUnchangedRetryAndIndependentOfflineChangesConvergeOnce() = runBlocking {
        val a = phone(initial)
        val b = phone(emptyList())
        sync(a, b).succeeded()
        assertEquals(initial, b.store.read())
        repeat(3) { sync(a, b).succeeded() }
        assertEquals(0, a.writes.get())
        assertEquals(1, b.writes.get())
        a.changes += take
        b.changes += extra
        a.store.replace(a.changes)
        b.store.replace(b.changes)
        sync(a, b).succeeded()
        val merged = a.store.read()
        assertEquals(4, merged.size)
        assertEquals(merged, b.store.read())
        assertEquals(4000L, Inventory.replay(merged).activeBatches.sumOf { it.quantity })
        assertEquals(merged, BackupLog.read(a.file).changes)
        val used = take.copy(id = "used", at = 8, body = ChangeBody.BatchUsed("cup", 500, today))
        b.changes += used
        b.store.replace(b.changes)
        sync(a, b).succeeded()
        sync(a, b).succeeded()
        assertEquals(merged + used, a.store.read())
        assertEquals(2, a.writes.get())
        assertEquals(2, b.writes.get())
    }

    @Test
    fun undoOfAnOfflineSplitResolvesTheConflictOnEitherPhoneAndSurvivesRestart() = runBlocking {
        for (firstCancels in listOf(true, false)) {
            val a = phone(initial)
            val b = phone(initial)
            sync(a, b).succeeded()
            val later = if (firstCancels) a else b
            val earlier = if (firstCancels) b else a
            later.edit(InventoryAction.SplitBatch(batch, 4000, null), "later", 100)
            earlier.edit(InventoryAction.SplitBatch(batch, 3000, null), "earlier", 50)
            val expected = Inventory.replay(earlier.changes)
            val failed = sync(a, b)
            assertEquals(Conflict.STOCK, (failed.first as LogConflict).reason)
            assertEquals(Conflict.STOCK, (failed.second as LogConflict).reason)
            assertEquals(a.changes, a.store.read())
            assertEquals(b.changes, b.store.read())
            assertEquals(0, a.writes.get() + b.writes.get())
            later.edit(InventoryAction.Undo(later.changes.takeLast(2).map { it.id }), "later", 110)
            sync(a, b).succeeded()
            assertEquals(8, a.changes.size)
            assertEquals(a.store.read(), b.store.read())
            for (phone in listOf(a, b)) {
                val saved = BackupLog.read(phone.file)
                assertEquals(expected, saved.inventory)
                phone.stock.forget()
                phone.changes = saved.changes
            }
            repeat(2) { sync(a, b).succeeded() }
            assertEquals(1, a.writes.get())
            assertEquals(1, b.writes.get())
            val use = InventoryAction.Take(food.id, listOf(batch.id), 1000, Outcome.USED)
            later.edit(use, "later", 150)
            earlier.edit(use, "earlier", 150)
            sync(a, b).succeeded()
            assertEquals(a.store.read(), b.store.read())
            val after = BackupLog.read(a.file).inventory
            assertEquals(4000L, after.activeBatches.sumOf { it.quantity })
            assertEquals(listOf(1000L, 1000L), after.history.map { it.quantity })
        }
    }

    @Test
    fun aPrefixTransferCannotCancelASharedSplitAfterAnEditToTheRemainder() = runBlocking {
        val split = initial.after(InventoryAction.SplitBatch(batch, 4000, null), "first", 100)
        val changed = split.after(InventoryAction.OpenBatch(batch.id), "second", 105)
        val undo = InventoryAction.Undo(split.takeLast(2).map { it.id })
        val a = phone(changed)
        val b = phone(changed.after(undo, "first", 110))
        val failed = sync(a, b)
        assertEquals(Conflict.STOCK, (failed.first as LogConflict).reason)
        assertEquals(Conflict.STOCK, (failed.second as LogConflict).reason)
        assertEquals(a.changes, a.store.read())
        assertEquals(b.changes, b.store.read())
        assertEquals(0, a.writes.get() + b.writes.get())
    }

    @Test
    fun connectingInBothDirectionsAtOnceCannotRaceTwoFileMoves() = runBlocking {
        val a = phone(initial + take)
        val b = phone(initial + extra)
        a.beforeMove = { delay(100) }
        b.beforeMove = { delay(100) }
        val forward = async { sync(a, b) }
        val reverse = async {
            loopback(
                { PhoneConnection(second, false, b.session).sync(it, first.certificate, b.stock) },
                { PhoneConnection(first, true, a.session).sync(it, second.certificate, a.stock) },
            )
        }
        forward.await().succeeded()
        reverse.await().succeeded()
        assertEquals(a.changes, b.changes)
        assertEquals(4, a.changes.size)
        assertEquals(1, a.writes.get())
        assertEquals(1, b.writes.get())
    }

    @Test
    fun cancellationAndStorageFailureLeaveNoPendingFileAndCanRetry() = runBlocking {
        val a = phone(initial)
        val b = phone(initial + extra)
        a.atMove = { throw CancellationException() }
        assertTrue(sync(a, b).first is CancellationException)
        assertFalse(File(a.file.path + ".new").exists())
        assertEquals(initial, a.store.read())
        a.atMove = { throw IOException() }
        assertTrue(sync(a, b).first is InstallFailed)
        assertFalse(File(a.file.path + ".new").exists())
        assertEquals(initial, a.store.read())
        a.atMove = {}
        sync(a, b).succeeded()
        assertEquals(b.changes, a.store.read())
    }

    @Test
    fun aRetryFinishesAnInterruptedTwoPhoneSaveWithoutAnotherWriteOnTheFirstPhone() = runBlocking {
        val a = phone(initial + take)
        val b = phone(initial + extra)
        val firstCommit = CompletableDeferred<Unit>()
        a.atMove = { firstCommit.complete(Unit) }
        b.beforeMove = {
            withTimeout(5000) { firstCommit.await() }
            throw IOException()
        }
        val interrupted = sync(a, b)
        assertNotNull(interrupted.first)
        assertTrue(interrupted.second is InstallFailed)
        assertEquals(4, a.store.read().size)
        assertEquals(initial + extra, b.store.read())
        b.beforeMove = {}
        sync(a, b).succeeded()
        sync(a, b).succeeded()
        assertEquals(a.store.read(), b.store.read())
        assertEquals(1, a.writes.get())
        assertEquals(1, b.writes.get())
    }

    private suspend fun pending(a: Phone, b: Phone): Pair<StockReview, StockReview> {
        val (one, two) = sync(a, b)
        return checkNotNull((one as LogConflict).review) to checkNotNull((two as LogConflict).review)
    }

    private suspend fun disputed() = phone(initial + take) to phone(
        initial + take.copy(id = "second", at = 4, origin = "second", body = ChangeBody.BatchUsed(batch.id, 5000, today)),
    )

    @Test
    fun aChoiceNeedsTwoMatchingPreviewsBoundToTheseExactInputs() = runBlocking {
        val (a, b) = disputed()
        val (left, right) = pending(a, b)
        val one = mapOf(food.id to left.local.summary.digest)
        val other = mapOf(food.id to right.local.summary.digest)
        a.stock.approved = left.preview(one)
        pending(a, b)
        assertNotNull(a.stock.approved)
        b.stock.approved = right.preview(other)
        val disagreement = sync(a, b)
        assertTrue((disagreement.first as LogConflict).different)
        assertTrue((disagreement.second as LogConflict).different)
        assertNull(a.stock.approved)
        assertNull(b.stock.approved)
        assertEquals(a.changes, a.store.read())
        assertEquals(b.changes, b.store.read())
        assertEquals(0, a.writes.get() + b.writes.get())
        a.stock.approved = left.preview(one)
        b.stock.approved = right.preview(one)
        b.changes += extra.copy(at = 6)
        b.store.replace(b.changes)
        val (newLeft, newRight) = pending(a, b)
        assertNull(a.stock.approved)
        assertNull(b.stock.approved)
        assertEquals(0, a.writes.get() + b.writes.get())
        val preview = newLeft.preview(one)
        a.stock.approved = preview
        b.stock.approved = newRight.preview(one)
        sync(b, a).succeeded()
        sync(a, b).succeeded()
        assertEquals(preview.result.changes, a.store.read())
        assertEquals(preview.result.changes, b.store.read())
        assertEquals(1, a.writes.get())
        assertEquals(1, b.writes.get())
        assertNull(a.stock.approved)
        assertNull(b.stock.approved)
    }

    @Test
    fun aHalfInstalledDecisionCanFinishAfterRestartAndAnotherPurchase() = runBlocking {
        val (a, b) = disputed()
        val (left, right) = pending(a, b)
        val selections = mapOf(food.id to StockReview.EMPTY)
        val accepted = left.preview(selections)
        a.stock.approved = accepted
        b.stock.approved = right.preview(selections)
        val moved = CompletableDeferred<Unit>()
        a.atMove = { moved.complete(Unit) }
        b.beforeMove = {
            withTimeout(5000) { moved.await() }
            throw IOException()
        }
        assertTrue(sync(a, b).second is InstallFailed)
        assertEquals(accepted.result.changes, a.store.read())
        assertEquals(right.local.changes, b.store.read())
        b.beforeMove = {}
        b.changes += extra.copy(at = 22)
        b.store.replace(b.changes)
        a.stock.forget()
        b.stock.forget()
        sync(a, b).succeeded()
        sync(b, a).succeeded()
        assertEquals(a.store.read(), b.store.read())
        val inventory = HouseholdLog.check(a.changes).inventory
        assertEquals(0L, inventory.batch(batch.id)?.quantity)
        assertEquals(2000L, inventory.batch("cup")?.quantity)
        assertTrue(inventory.rejected.isEmpty())
    }

    @Test
    fun changingAnAgreedRecordOrRestartingCannotHideAConflictBehindTheLastDigest() = runBlocking {
        val a = phone(initial)
        val b = phone(initial)
        sync(a, b).succeeded()
        val other = initial.first().copy(body = ChangeBody.ProductSaved(food.copy(name = "Grain")))
        a.changes = listOf(other, initial.last(), take)
        b.changes += extra
        a.store.replace(a.changes)
        b.store.replace(b.changes)
        repeat(2) {
            val failures = sync(a, b)
            assertEquals(Conflict.ID, (failures.first as LogConflict).reason)
            assertEquals(Conflict.ID, (failures.second as LogConflict).reason)
            assertEquals(a.changes, a.store.read())
            assertEquals(b.changes, b.store.read())
            a.stock.forget()
            b.stock.forget()
        }
    }

    @Test
    fun aRestartFindsTheCommonPrefixAndStillChecksEveryEarlierRecord() = runBlocking {
        val shared = initial + List(150) { i ->
            Change("purchase-$i", i + 3L, "original", ChangeBody.BatchAdded(batch.copy(id = "bowl-$i")))
        }
        val a = phone(shared + take.copy(at = 160))
        val more = extra.copy(id = "more", at = 161, body = ChangeBody.BatchAdded(batch.copy(id = "more")))
        val b = phone(shared + extra.copy(at = 160) + more)
        sync(a, b).succeeded()
        assertEquals(shared.size + 3, a.changes.size)
        assertEquals(a.changes, b.changes)
        a.stock.forget()
        b.stock.forget()
        val other = initial.first().copy(body = ChangeBody.ProductSaved(food.copy(name = "Another name")))
        a.changes = listOf(other) + a.changes.drop(1)
        a.store.replace(a.changes)
        val failures = sync(a, b)
        assertEquals(Conflict.ID, (failures.first as LogConflict).reason)
        assertEquals(Conflict.ID, (failures.second as LogConflict).reason)
        assertEquals(a.changes, a.store.read())
        assertEquals(b.changes, b.store.read())
    }

    @Test
    fun overdrawAndMalformedChangesCannotReachEitherFile() = runBlocking {
        val a = phone(initial + take)
        val b = phone(initial + take.copy(id = "other", origin = "second"))
        val failed = sync(a, b)
        assertEquals(Conflict.STOCK, (failed.first as LogConflict).reason)
        assertEquals(Conflict.STOCK, (failed.second as LogConflict).reason)
        assertEquals(a.changes, a.store.read())
        assertEquals(b.changes, b.store.read())
        val bad = phone(initial + extra.copy(id = "wrong/id"))
        val invalid = sync(a, bad)
        assertEquals(Conflict.INVALID, (invalid.first as LogConflict).reason)
        assertEquals(Conflict.INVALID, (invalid.second as LogConflict).reason)
        assertEquals(0, a.writes.get() + b.writes.get() + bad.writes.get())
    }

    @Test
    fun staleSessionOrDiskChangeAtCommitCannotOverwriteStockAndRetryIsSafe() = runBlocking {
        val a = phone(initial)
        val b = phone(initial + extra)
        val original = a.file.readBytes()
        a.atMove = a.session::stop
        val stopped = sync(a, b)
        assertTrue(stopped.first is SessionEnded)
        assertArrayEquals(original, a.file.readBytes())
        assertFalse(File(a.file.path + ".new").exists())
        val changed = phone(initial)
        changed.beforeMove = { changed.store.replace(initial + take) }
        val stale = sync(changed, b)
        assertTrue(stale.first is InventoryChanged)
        assertEquals(initial + take, changed.store.read())
        changed.changes = changed.store.read()
        changed.beforeMove = {}
        sync(changed, b).succeeded()
        assertEquals(changed.store.read(), b.store.read())
        assertEquals(4, changed.store.read().size)
    }

    @Test
    fun oversizedAndTruncatedFramesStopBeforeEitherInventoryIsChanged() = runBlocking {
        for ((count, bytes, length) in listOf(
            Triple(1, BackupLog.MAX_BYTES + 1, 100),
            Triple(BackupLog.MAX_CHANGES + 1, 100_000, 100),
            Triple(1, BackupLog.MAX_BYTES, Int.MAX_VALUE),
            Triple(1, 100, 99),
        )) {
            val a = phone(emptyList())
            val failure = loopback(
                { socket -> PhoneConnection(first, false, a.session).sync(socket, second.certificate, a.stock) },
                { socket ->
                    second.connect(socket, true, first.certificate).use { tls ->
                        DataOutputStream(tls.outputStream).apply {
                            writeInt(PhoneConnection.SYNC)
                            writeInt(0)
                            writeInt(count)
                            writeInt(bytes)
                            write(ByteArray(32))
                            writeInt(length)
                            flush()
                        }
                    }
                },
            )
            assertTrue(failure.first is IOException)
            assertEquals(0, a.writes.get())
            assertFalse(a.file.exists())
        }
    }

    @Test
    fun aBlockedReadEndsWhenTheSessionTimesOut() = runBlocking {
        val result = withTimeout(5000) {
            loopback(
                { socket -> socket.bounded(100) { socket.getInputStream().read() } },
                { socket -> assertEquals(-1, socket.getInputStream().read()) },
            )
        }
        assertTrue(result.first is TimeoutCancellationException || result.first is IOException)
        assertEquals(null, result.second)
    }

    @Test
    fun onlyCanonicalUtf8RecordsWithALimitedStructureAreAccepted() {
        val encoded = ChangeCodec.encode(initial.first())
        val bytes = encoded.encodeToByteArray()
        assertEquals(initial.first(), decodeRecord(bytes, bytes.size))
        for (bad in listOf(
            " $encoded".encodeToByteArray(), (encoded + "\n").encodeToByteArray(),
            encoded.replace("rice", "r\uFFFDice").encodeToByteArray().apply { this[0] = -1 },
            ("{".repeat(60_000) + "}".repeat(60_000)).encodeToByteArray(),
            ("[".repeat(60_000) + "]".repeat(60_000)).encodeToByteArray(),
            ByteArray(BackupLog.MAX_LINE_BYTES + 1),
        )) assertThrows(LogConflict::class.java) { decodeRecord(bad, bad.size) }
    }
}
