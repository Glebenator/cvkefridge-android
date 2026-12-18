// Check which stock actions a notice can commit and validate the resulting files for backup and sharing.
package com.cvke.fridge.ui

import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.data.ChangeLogStore
import com.cvke.fridge.household.HouseholdLog
import com.cvke.fridge.inventory.AddFoodForm
import com.cvke.fridge.inventory.AddReceipt
import com.cvke.fridge.inventory.AgainValues
import com.cvke.fridge.inventory.BatchForm
import com.cvke.fridge.inventory.ExpiryInput
import com.cvke.fridge.inventory.FoodStock
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.InventoryActions
import com.cvke.fridge.inventory.NewChanges
import com.cvke.fridge.inventory.NoticeMessage
import com.cvke.fridge.inventory.Planned
import com.cvke.fridge.inventory.ProductForm
import com.cvke.fridge.inventory.ReceiptReview
import com.cvke.fridge.photo.RemovedPhoto
import com.cvke.fridge.scan.ReceiptParser
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StockUndoTest {
    @get:Rule val files = TemporaryFolder()

    private val day = CalendarDate.parse("2026-12-18")!!
    private val later = day.plusDays(4)!!
    private val foods by lazy { FoodTable.decode(File("../spec/foods.json").readText()) }
    private val food = Product("soup", "Soup", Category.MEALS, MeasureUnit.CUP, null, null)
    private val batch = Batch("pot", food.id, 6000, "fridge", day, null)
    private val base = listOf(
        Change("food", 1, "home", ChangeBody.ProductSaved(food)),
        Change("purchase", 2, "home", ChangeBody.BatchAdded(batch)),
    )
    private val split = InventoryAction.SplitBatch(batch, 4000, StorageArea.freezer)
    private val take = InventoryAction.Take(food.id, listOf(batch.id), 1000, Outcome.USED)
    private val add = InventoryAction.AddFood(food.id, food.name, food.category, food.unit, null, 2000, "fridge", null)
    private val note = InventoryAction.SaveProduct(food.copy(note = "For lunch"))

    private fun dated(source: Batch) = InventoryAction.EditBatch(
        ChangeBody.BatchEdited(source.id, source.quantity, source.storageAreaId, source.dateAdded,
            ExpiryDate(later, ExpirySource.CHOSEN), source.openedDate, source.frozenDate, source.thawedDate),
    )

    private fun receipt(): AddReceipt {
        val inventory = Inventory.replay(base)
        val stock = FoodStock.of(inventory)
        val items = ReceiptParser.read(listOf("CARROTS 2.50", "BUTTER 8.00", "CARROTS 2.50", "TOTAL 13.00"))
        val review = ReceiptReview.prepare(items, stock, foods, inventory.storageAreas, null, "fridge", '.')
        assertEquals(3, review.selectedCount)
        return AddReceipt(review, stock.products, inventory.storageAreas, day)
    }

    private inner class Phone {
        private val file = files.newFile()
        private var serial = 0
        private fun id() = "local-" + ++serial
        var failWrite = false
        private val store = ChangeLogStore(file) { if (failWrite) throw IOException() }
        var photoReleases = 0
        val notices = Notices { photoReleases++ }
        val notice get() = notices.visible.value
        var log = base
        val stock get() = Inventory.replay(log)

        suspend fun start(action: InventoryAction): Notice {
            store.replace(log)
            save(action)
            return checkNotNull(notice).also { assertEquals(log.drop(base.size).map { it.id }, it.undo?.changeIds) }
        }

        suspend fun save(action: InventoryAction, source: Notice? = null) {
            if (!notices.begin(action, source)) return
            val plan = InventoryActions.plan(action, stock, day, foods, ::id) as Planned.Changes
            val added = NewChanges.stamp(plan.bodies, log, 10, "local", ::id)
            try {
                check(store.appendIfUnchanged(log, added))
            } catch (error: IOException) {
                if (!failWrite) throw error
                notices.post(NoticeMessage.SaveFailed, retry = action)
                return
            }
            log = log + added
            notices.saved(plan, added)
            verify()
        }

        suspend fun verify() {
            assertEquals(log, store.read())
            val backup = BackupLog.read(file)
            assertEquals(log, backup.changes)
            val checked = HouseholdLog.check(backup.changes)
            assertEquals(stock, checked.inventory)
            assertEquals(checked.summary, HouseholdLog.check(emptyList()).merge(checked).summary)
        }

        suspend fun stale(source: Notice) {
            val before = log
            val newer = notice
            save(source.undo!!, source)
            save(source.undo, newer)
            assertFalse(notices.dismiss(source.id))
            assertSame(newer, notice)
            assertEquals(before, log)
            verify()
        }
    }

    @Test
    fun silentSavesEndUndoForUsesDatesOpenMovesPurchasesAndBothPartsOfASplit() = runBlocking {
        val actions = listOf(
            take, take.copy(outcome = Outcome.THROWN_AWAY), take.copy(openRest = true),
            InventoryAction.OpenBatch(batch.id), InventoryAction.FreezeBatch(batch.id, "freezer"),
            InventoryAction.MoveExpiry(batch.id, later), add, add.copy(note = "Extra"),
            split, split.copy(moveTo = null), receipt(),
        )
        for (action in actions) {
            val phone = Phone()
            val old = phone.start(action)
            val after = phone.stock
            for (batchToEdit in after.activeBatches) {
                val edit = Phone()
                val offer = edit.start(action)
                edit.save(dated(batchToEdit))
                assertNull(edit.notice)
                edit.stale(offer)
                assertEquals(later, edit.stock.batch(batchToEdit.id)!!.expiry!!.date)
                assertEquals(after.activeBatches.sumOf { it.quantity }, edit.stock.activeBatches.sumOf { it.quantity })
            }
            val affected = after.products.firstOrNull { it.id != food.id } ?: after.product(food.id)!!
            phone.save(InventoryAction.SaveProduct(affected.copy(note = "Keep")))
            assertNull(phone.notice)
            phone.stale(old)
            assertEquals(after.batches, phone.stock.batches)
            assertEquals(after.history, phone.stock.history)
            assertEquals("Keep", phone.stock.product(affected.id)!!.note)
        }
    }

    @Test
    fun undoRejectsEditsToChangedOrRemovedBatchesAndAllowsEditsToUnchangedRecords() = runBlocking {
        val actions = listOf(
            take, take.copy(openRest = true), InventoryAction.OpenBatch(batch.id),
            InventoryAction.FreezeBatch(batch.id, "freezer"), InventoryAction.MoveExpiry(batch.id, later),
            split, split.copy(moveTo = null), add, receipt(),
        )
        for (action in actions) {
            val phone = Phone()
            val offer = phone.start(action)
            val edited = phone.stock
            val edits = edited.activeBatches.map { source ->
                val product = edited.product(source.productId)!!
                val form = BatchForm.of(source, '.').withExpiry(ExpiryInput.Chosen(later.plusDays(1)!!))
                checkNotNull(form.action(source, product, edited.storageAreas, foods, day))
            }
            phone.save(offer.undo!!, offer)
            assertEquals(Inventory.replay(base), phone.stock)
            for (edit in edits) {
                val plan = InventoryActions.plan(edit, phone.stock, day, foods) { error("Unexpected new ID") }
                if (edited.batch(edit.edit.batchId) == batch) {
                    assertTrue(plan is Planned.Changes)
                } else {
                    assertEquals(Planned.StockChanged, plan)
                }
            }
            phone.save(note.copy(source = food))
            assertEquals("For lunch", phone.stock.product(food.id)!!.note)
            assertEquals(listOf(batch), phone.stock.batches)
        }
    }

    @Test
    fun undoRejectsOldProductEditsAndAnotherPurchaseDoesNotCopyTheUndoneNote() = runBlocking {
        val phone = Phone()
        val offer = phone.start(add.copy(note = "Extra"))
        val purchase = phone.stock
        val product = purchase.product(food.id)!!
        val form = ProductForm.of(product).copy(name = "Soup pot")
        val match = form.resolve(product, FoodStock.of(purchase).products, foods)
        val edit = checkNotNull(form.action(product, match))
        val again = AddFoodForm.again(product, AgainValues(null, null), "fridge", '.')
        assertEquals("Extra", again.note)
        phone.save(offer.undo!!, offer)
        for (action in listOf(edit, note.copy(source = product))) {
            assertEquals(Planned.StockChanged, InventoryActions.plan(action, phone.stock, day, foods) { error("Unexpected new ID") })
        }
        val products = FoodStock.of(phone.stock).products
        phone.save(checkNotNull(again.action(products, phone.stock.storageAreas, foods, day)))
        assertEquals(food, phone.stock.product(food.id))
        phone.save(checkNotNull(again.withNote("New").action(products, phone.stock.storageAreas, foods, day)))
        assertEquals("New", phone.stock.product(food.id)!!.note)
        assertEquals(8000L, phone.stock.activeBatches.sumOf { it.quantity })
    }

    @Test
    fun onlyTheWholeCurrentActionCanBeUndoneOnce() = runBlocking {
        for (action in listOf(take, take.copy(openRest = true), split, add.copy(note = "Two"), receipt(), InventoryAction.DeleteProduct(food.id))) {
            val phone = Phone()
            val original = phone.stock
            val offer = phone.start(action)
            val before = phone.log
            val undo = offer.undo!!
            phone.save(undo)
            phone.save(InventoryAction.Undo(undo.changeIds.dropLast(1)), offer)
            assertSame(offer, phone.notice)
            assertEquals(before, phone.log)
            phone.save(undo, offer)
            assertEquals(original, phone.stock)
            assertNull(phone.notice)
            phone.stale(offer)
        }
    }

    @Test
    fun undoAfterMovingEditingDeletingAndUsingSeveralBatchesRestoresTheLastSavedStock() = runBlocking {
        val freeze = InventoryAction.FreezeBatch(batch.id, "freezer")
        for (action in listOf(InventoryAction.ThawBatch(batch.id, "fridge"), InventoryAction.ChangeFrozenDate(batch.id, later))) {
            val phone = Phone()
            val previous = phone.start(freeze)
            val frozen = phone.stock
            phone.save(action)
            val latest = phone.notice!!
            phone.stale(previous)
            phone.save(latest.undo!!, latest)
            assertEquals(frozen, phone.stock)
        }
        for (delete in listOf(true, false)) {
            val phone = Phone()
            val first = phone.start(add)
            val purchased = phone.stock
            val ids = purchased.batches.map { it.id }
            phone.save(if (delete) InventoryAction.DeleteBatches(food.id, listOf(batch.id)) else {
                take.copy(batchIds = ids, quantity = 7000, openRest = true)
            })
            phone.stale(first)
            val latest = phone.notice!!
            phone.save(latest.undo!!, latest)
            assertEquals(purchased, phone.stock)
        }
        val phone = Phone()
        phone.start(take)
        phone.save(InventoryAction.SaveStorageArea(null, "Shelf", StorageKind.PANTRY))
        assertNull(phone.notice)
        val withShelf = phone.stock
        phone.save(InventoryAction.DeleteStorageArea(withShelf.storageAreas.single { !it.fixed }.id))
        val removal = phone.notice!!
        phone.save(removal.undo!!, removal)
        assertEquals(withShelf, phone.stock)
    }

    @Test
    fun aQueuedTapAndAnOldDismissalCannotRemoveANewerAction() = runBlocking {
        val phone = Phone()
        val previous = phone.start(split)
        val divided = phone.stock
        phone.save(take)
        val latest = phone.notice!!
        phone.stale(previous)
        phone.save(latest.undo!!, latest)
        assertEquals(divided, phone.stock)
        phone.stale(latest)
    }

    @Test
    fun anUndoWriteFailureAllowsOneRetryUntilTheNextSave() = runBlocking {
        for (changeFirst in listOf(false, true)) {
            val phone = Phone()
            val offer = phone.start(split)
            val divided = phone.stock
            phone.failWrite = true
            phone.save(offer.undo!!, offer)
            phone.failWrite = false
            val retry = phone.notice!!
            assertEquals(NoticeMessage.SaveFailed, retry.message)
            assertEquals(offer.undo, retry.retry)
            phone.save(offer.undo, offer)
            assertSame(retry, phone.notice)
            assertEquals(divided, phone.stock)
            phone.verify()
            if (changeFirst) phone.save(note)
            phone.save(retry.retry!!, retry)
            phone.save(retry.retry, retry)
            assertNull(phone.notice)
            assertEquals(if (changeFirst) divided.batches else Inventory.replay(base).batches, phone.stock.batches)
            phone.verify()
        }
    }

    @Test
    fun anExpiredDeleteReleasesItsPhotoButAFailedUndoKeepsItForRetry() = runBlocking {
        val phone = Phone()
        val deletion = phone.start(InventoryAction.DeleteProduct(food.id))
        assertTrue(deletion.canRestorePhoto)
        phone.failWrite = true
        phone.save(deletion.undo!!, deletion)
        val retry = phone.notice!!
        assertTrue(retry.canRestorePhoto)
        assertEquals(0, phone.photoReleases)
        phone.failWrite = false
        phone.save(InventoryAction.SaveStorageArea(null, "Shelf", StorageKind.PANTRY))
        assertNull(phone.notice)
        assertEquals(1, phone.photoReleases)
        phone.save(retry.retry!!, retry)
        assertNull(phone.stock.product(food.id))
        phone.verify()
    }

    @Test
    fun retryingAnUnrelatedSaveCannotRestoreADeletedPhoto() = runBlocking {
        val phone = Phone()
        val deletion = phone.start(InventoryAction.DeleteProduct(food.id))
        val shelf = InventoryAction.SaveStorageArea(null, "Shelf", StorageKind.PANTRY)
        phone.failWrite = true
        phone.save(shelf)
        val retry = phone.notice!!
        assertEquals(shelf, retry.retry)
        assertEquals(1, phone.photoReleases)
        phone.failWrite = false
        phone.stale(deletion)
        phone.save(shelf, retry)
        assertNull(phone.notice)
        assertNull(phone.stock.product(food.id))
        assertEquals(1, phone.photoReleases)
        phone.verify()
    }

    @Test
    fun replacementDismissalAndReloadEndStockActionsButAPhotoHasItsOwnUndo() = runBlocking {
        val phone = Phone()
        val old = phone.start(take)
        phone.notices.endStockActions()
        phone.stale(old)
        phone.save(add)
        val newer = phone.notice!!
        assertTrue(phone.notices.dismiss(newer.id))
        phone.stale(newer)
        phone.save(take)
        val beforeRestore = phone.notice!!
        phone.notices.clear()
        phone.stale(beforeRestore)
        val photo = RemovedPhoto(food.id, "removed")
        phone.notices.post(NoticeMessage.PhotoRemoved, restorePhoto = photo)
        phone.save(InventoryAction.SaveStorageArea(null, "Shelf", StorageKind.PANTRY))
        assertSame(photo, phone.notice?.restorePhoto)
        assertTrue(phone.notice!!.canRestorePhoto)
    }
}
