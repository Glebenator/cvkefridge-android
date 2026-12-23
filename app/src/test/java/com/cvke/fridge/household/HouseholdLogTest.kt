// Check offline purchases, split and Undo conflicts, storage changes and backup after a merge.
package com.cvke.fridge.household

import com.cvke.fridge.backup.BackupArchive
import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.AddReceipt
import com.cvke.fridge.inventory.BatchSplits
import com.cvke.fridge.inventory.FoodStock
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.InventoryActions
import com.cvke.fridge.inventory.NewChanges
import com.cvke.fridge.inventory.Planned
import com.cvke.fridge.inventory.ReceiptReview
import com.cvke.fridge.scan.ReceiptParser
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HouseholdLogTest {
    @get:Rule
    val files = TemporaryFolder()

    private val today = CalendarDate.parse("2026-12-18")!!
    private val food = Product("soup", "Soup", Category.MEALS, MeasureUnit.CUP, null, null)
    private val batch = Batch("pot", food.id, 6000, "fridge", today, null)
    private val initial = listOf(
        Change("product", 1, "first", ChangeBody.ProductSaved(food)),
        Change("batch", 2, "first", ChangeBody.BatchAdded(batch)),
    )
    private val table by lazy { FoodTable.decode(File("../spec/foods.json").readText()) }

    private fun plan(log: List<Change>, action: InventoryAction, phone: String): List<Change> {
        var serial = 0
        fun id() = phone + "-" + (++serial)
        val plan = InventoryActions.plan(action, Inventory.replay(log), today, table, ::id) as Planned.Changes
        return NewChanges.stamp(plan.bodies, log, 10, phone, ::id)
    }

    private fun split(phone: String, log: List<Change> = initial, move: StorageArea? = StorageArea.freezer): List<Change> {
        val source = Inventory.replay(log).batch(batch.id)!!
        return plan(log, InventoryAction.SplitBatch(source, 4000, move), phone)
    }

    private fun undo(changes: List<Change>) = changes.mapIndexed { i, change ->
        Change("undo-$i", 30L + i, change.origin, ChangeBody.ChangeUndone(change.id))
    }

    private fun use(phone: String, quantity: Long, id: String = batch.id) =
        Change("take-$phone", 6, phone, ChangeBody.BatchUsed(id, quantity, today))

    private fun purchase(id: String) = Change("buy-$id", 10, "second", ChangeBody.BatchAdded(batch.copy(id = id, quantity = 2000)))

    private fun refuse(reason: Conflict, left: List<Change>, right: List<Change> = emptyList()) {
        for ((a, b) in listOf(left to right, right to left)) {
            val failure = assertThrows(LogConflict::class.java) { runBlocking { HouseholdLog.check(a).merge(HouseholdLog.check(b)) } }
            assertEquals(reason, failure.reason)
        }
    }

    @Test
    fun twoSplitsAndAUseOrDeletionCannotCreateOrRemoveStockSilently() {
        val left = initial + split("one")
        val right = initial + split("two", move = null)
        val used = initial + use("two", 1000)
        val deletion = initial + Change("delete", 20, "two", ChangeBody.BatchDeleted(batch.id))
        assertEquals(10000L, Inventory.replay(left + right).activeBatches.sumOf { it.quantity })
        for (log in listOf(right, used, deletion)) refuse(Conflict.STOCK, left, log)
        refuse(Conflict.STOCK, initial + use("one", 4000), initial + use("two", 4000))
        refuse(Conflict.STOCK, initial + use("one", 4000) + use("two", 4000))
        val edit = ChangeBody.BatchEdited(batch.id, 3100, "fridge", today, null, null, null, null)
        refuse(Conflict.STOCK, initial + Change("a", 12, "one", edit), initial + Change("b", 9, "two", edit.copy(quantity = 5200)))
    }

    @Test
    fun exactUsesAndDisposalsCanShareABatchOnlyWhenEveryQuantityFits() = runBlocking {
        val used = use("one", 2000)
        val thrown = Change("discard", 6, "two", ChangeBody.BatchThrownAway(batch.id, 3000, today))
        val left = HouseholdLog.check(initial + used)
        val right = HouseholdLog.check(initial + thrown)
        val both = left.merge(right)
        assertEquals(both.changes, right.merge(left).changes)
        assertEquals(1000L, both.inventory.batch(batch.id)!!.quantity)
        assertEquals(listOf(2000L, 3000L), both.inventory.history.map { it.quantity }.sorted())
        val emptied = left.merge(HouseholdLog.check(initial + use("two", 4000)))
        assertEquals(0L, emptied.inventory.batch(batch.id)!!.quantity)
        assertEquals(6000L, emptied.inventory.history.sumOf { it.quantity })
        refuse(Conflict.STOCK, left.changes, initial + use("two", 4001))
        refuse(Conflict.STOCK, left.changes + undo(listOf(used)), left.changes + thrown)
        refuse(Conflict.STOCK, emptied.changes, initial + Change("open", 6, "other", ChangeBody.BatchOpened(batch.id, today)))
    }

    private suspend fun combine(first: List<Change>, second: List<Change>): Inventory {
        val a = HouseholdLog.check(initial + first)
        val b = HouseholdLog.check(initial + second)
        val merged = a.merge(b)
        assertEquals(merged.summary, b.merge(a).summary)
        assertSame(merged, merged.merge(a))
        assertEquals((initial + first + second).toSet(), merged.changes.toSet())
        assertTrue(merged.inventory.rejected.isEmpty())
        assertEquals(merged.inventory, BackupLog.from(merged.changes).inventory)
        return merged.inventory
    }

    @Test
    fun openingAndTakingSomeCombineInEitherClockOrderOnlyIfFoodRemains() = runBlocking {
        val first = Change("first-open", 8, "one", ChangeBody.BatchOpened(batch.id, today))
        val second = first.copy(id = "other-open", origin = "two")
        val partial = use("two", 2000)
        val rest = use("one", 4000).copy(at = 10)
        for (time in listOf(4L, 8L, 11L)) {
            val opened = first.copy(at = time)
            for (other in listOf(listOf(second), listOf(partial), listOf(second, partial))) {
                val result = combine(listOf(opened), other)
                assertEquals(today, result.batch(batch.id)!!.openedDate)
                assertEquals(if (partial in other) 4000L else 6000L, result.batch(batch.id)!!.quantity)
            }
            refuse(Conflict.STOCK, initial + opened, initial + use("two", 6000))
            refuse(Conflict.STOCK, initial + first + rest, initial + partial.copy(at = time))
            refuse(Conflict.STOCK, initial + opened, initial + second.copy(body = ChangeBody.BatchOpened(batch.id, today.plusDays(1)!!)))
            refuse(Conflict.STOCK, initial + opened, initial + split("two"))
        }
    }

    @Test
    fun aNameOrNoteCanChangeDuringAPurchaseOrUseWithoutAllowingAnIdentityChange() = runBlocking {
        for (time in listOf(4L, 6L, 15L)) {
            val updated = food.copy(name = "Red soup", note = "Hot")
            val edit = Change("edit", time, "one", ChangeBody.ProductSaved(updated))
            val use = use("two", 1000)
            val buy = purchase("extra")
            val open = Change("open", 8, "two", ChangeBody.BatchOpened(batch.id, today))
            for (other in listOf(listOf(use), listOf(buy), listOf(use, buy), listOf(open), listOf(open, use))) {
                val result = combine(listOf(edit), other)
                assertEquals(updated, result.product(food.id))
                assertEquals(6000L + (if (buy in other) 2000L else 0L) - (if (use in other) 1000L else 0L),
                    result.activeBatches.sumOf { it.quantity })
            }
            val changeCode = edit.copy(body = ChangeBody.ProductSaved(updated.copy(barcode = "036000291452")))
            refuse(Conflict.STOCK, initial + changeCode, initial + use)
            refuse(Conflict.STOCK, initial + changeCode, initial + open)
            refuse(Conflict.STOCK, initial + edit, initial + use + Change("delete", 25, "two", ChangeBody.BatchDeleted(batch.id)))
            refuse(Conflict.STOCK, initial + edit, initial + edit.copy(id = "other", origin = "two"))
        }
    }

    @Test
    fun bothPhonesCanUndoTheSameActionButEachSplitStillNeedsTwoMatchingRecords() = runBlocking {
        for (action in listOf(listOf(use("one", 1000)), split("one"))) {
            val first = undo(action)
            val second = first.map { it.copy(id = "copy-" + it.id, origin = "two", at = it.at + 1) }
            for (offset in listOf(-2L, -1L, 0L)) {
                val other = second.map { it.copy(at = it.at + offset) }
                val inventory = combine(action + first, action + other)
                assertEquals(listOf(batch), inventory.activeBatches)
                assertTrue(inventory.history.isEmpty())
            }
            refuse(Conflict.INVALID, initial + action + first + second.map { it.copy(origin = "one") })
            if (action.size == 2) {
                refuse(Conflict.INVALID, initial + action + first + second.first())
                refuse(Conflict.INVALID, initial + action + first + second.last())
                refuse(Conflict.INVALID, initial + action + first + second.first() + second.last().copy(origin = "other"))
                refuse(Conflict.INVALID, initial + action + first + second.first() + second.last().copy(at = 37))
            }
        }
    }

    @Test
    fun everySplitHasOneSourceAndOnePartEvenWhenUndone() {
        val pair = split("one")
        val first = pair.first()
        val last = pair.last()
        val part = (last.body as ChangeBody.BatchAdded).batch
        val cancel = undo(pair)
        for (change in pair) refuse(Conflict.INVALID, initial + change)
        for (change in cancel) refuse(Conflict.INVALID, initial + pair + change)
        for (bad in listOf(
            last.copy(origin = "three"), last.copy(at = 50), last.copy(id = "different"),
            last.copy(body = ChangeBody.BatchAdded(part.copy(id = "other"))),
            last.copy(body = ChangeBody.BatchAdded(part.copy(frozenDate = null))),
        )) refuse(Conflict.INVALID, initial + first + bad)
        refuse(Conflict.INVALID, initial + pair + cancel.first() + cancel.last().copy(at = 32))
        refuse(Conflict.STOCK, initial + first + last.copy(body = ChangeBody.BatchAdded(part.copy(quantity = 1000))))
        refuse(Conflict.STOCK, initial + first + last.copy(body = ChangeBody.BatchAdded(part.copy(quantity = 1000))) + cancel)
        refuse(Conflict.INVALID, initial + pair + cancel.first() + cancel.last().copy(origin = "three"))
        refuse(Conflict.INVALID, initial + first.copy(body = ChangeBody.BatchUsed(batch.id, 1, today)) + last)
    }

    @Test
    fun aNestedSplitAndBothUndoActionsRemainValidAfterSync() = runBlocking {
        val frozen = initial + split("one")
        val part = (frozen.last().body as ChangeBody.BatchAdded).batch
        val thaw = plan(frozen, InventoryAction.SplitBatch(part, 1000, StorageArea.fridge), "thaw")
        val both = frozen + thaw
        val undoThaw = plan(both, InventoryAction.Undo(thaw.map { it.id }), "refreeze")
        val undoFreeze = plan(both + undoThaw, InventoryAction.Undo(frozen.takeLast(2).map { it.id }), "cancel")
        val start = HouseholdLog.check(both)
        val end = HouseholdLog.check(both + undoThaw + undoFreeze)
        assertEquals(Inventory.replay(initial), start.merge(end).inventory)
        assertEquals(Inventory.replay(initial), end.merge(start).inventory)
    }

    @Test
    fun conflictingChangeContentsAndBatchIdentifiersAreRefusedInEitherOrder() {
        val taken = use("one", 1500)
        refuse(Conflict.ID, initial + taken, initial + taken.copy(body = ChangeBody.BatchOpened(batch.id, today)))
        refuse(Conflict.ID, initial + taken, initial + taken.copy(at = 12))
        refuse(Conflict.ID, initial + taken, initial + taken.copy(origin = "second"))
        refuse(Conflict.ID, initial + taken + taken)
        refuse(Conflict.STOCK, initial + purchase("extra"), initial + purchase("extra").copy(id = "other"))
    }

    @Test
    fun aPeerCannotChangeUnitsOrChangeTheKindOfAnOccupiedArea() = runBlocking {
        val unitChange = Change("unit", 4, "two", ChangeBody.ProductSaved(food.copy(unit = MeasureUnit.PCS)))
        refuse(Conflict.STOCK, initial + unitChange)
        refuse(Conflict.STOCK, initial + use("one", 6000) + unitChange.copy(at = 12))
        val area = ChangeBody.StorageAreaSaved("shelf", "Shelf", StorageKind.FRIDGE)
        val shelf = Change("area", 1, "one", area)
        val move = initial.last().copy(body = ChangeBody.BatchAdded(batch.copy(storageAreaId = area.id)))
        val stored = listOf(initial.first(), shelf, move)
        val changeKind = Change("kind", 9, "two", area.copy(kind = StorageKind.FREEZER))
        refuse(Conflict.STOCK, stored + changeKind)
        val empty = HouseholdLog.check(stored + use("one", 6000) + changeKind)
        assertEquals(StorageKind.FREEZER, empty.inventory.storageAreas.single { it.id == area.id }.kind)
        val removed = Change("delete", 3, "one", ChangeBody.ProductDeleted(food.id))
        assertEquals(0, HouseholdLog.check(stored + removed + changeKind).inventory.batches.size)
    }

    @Test
    fun undoIncludesTheBatchAndParentProductAndArea() {
        val used = use("one", 1000)
        val shared = initial + used
        val undoUse = shared + undo(listOf(used))
        refuse(Conflict.STOCK, undoUse, shared + split("two", shared))
        val update = ChangeBody.BatchEdited(batch.id, 4500, "fridge", today, null, null, null, null)
        val edited = shared + Change("edit", 13, "two", update)
        refuse(Conflict.STOCK, edited, edited + undo(listOf(used)))
        val delete = Change("remove", 20, "other", ChangeBody.ProductDeleted(food.id))
        refuse(Conflict.STOCK, undoUse, shared + delete)
        refuse(Conflict.STOCK, initial + delete, initial + purchase("extra"))
        refuse(Conflict.STOCK, initial + delete, initial + used)
        val renamed = Change("rename", 21, "one", ChangeBody.ProductSaved(food.copy(name = "Pea soup")))
        refuse(Conflict.STOCK, initial + renamed, initial + split("two"))
        refuse(Conflict.STOCK, shared + renamed + undo(listOf(used)))
        val shelf = ChangeBody.StorageAreaSaved("shelf", "Shelf", StorageKind.PANTRY)
        val withArea = initial + Change("area", 5, "one", shelf)
        val moved = withArea + split("one", withArea, StorageArea(shelf.id, shelf.name, shelf.kind, false))
        refuse(Conflict.STOCK, moved, withArea + Change("update", 11, "two", shelf.copy(kind = StorageKind.FREEZER)))
        refuse(Conflict.STOCK, moved, withArea + Change("forget", 11, "two", ChangeBody.StorageAreaDeleted(shelf.id)))
    }

    @Test
    fun newPurchaseAndSplitKeepEightCupsAndSurviveRepeatedSyncAndBackup() = runBlocking {
        val pair = split("one")
        val left = HouseholdLog.check(initial + pair)
        val right = HouseholdLog.check((initial + purchase("spare")).reversed())
        val both = left.merge(right)
        assertEquals(both.changes, right.merge(left).changes)
        assertEquals(8000L, both.inventory.activeBatches.sumOf { it.quantity })
        assertEquals(mapOf("one-1" to batch.id), BatchSplits.sources(both.changes))
        assertSame(both, both.merge(right))
        assertSame(both, both.merge(both))
        val archive = BackupArchive { error("No shared photos") }
        val zip = files.newFile()
        archive.write(zip, 123, BackupLog.from(both.changes), emptyMap())
        val restored = archive.read(zip, files.newFolder())
        restored.verify()
        assertEquals(both.changes, restored.log.changes)
        assertEquals(both.inventory, restored.log.inventory)
        val one = HouseholdLog.check(both.changes + use("first", 1000).copy(at = 22))
        val two = HouseholdLog.check(both.changes + use("second", 500, "spare").copy(at = 22))
        assertEquals(6500L, one.merge(two).inventory.activeBatches.sumOf { it.quantity })
        val cancelled = HouseholdLog.check(initial + pair + undo(pair))
        assertEquals(right.inventory, both.merge(cancelled).inventory)
    }

    @Test
    fun undoOfASharedUseCannotPassALaterNoteFromTheOtherPhone() = runBlocking {
        val used = use("first", 1000)
        val shared = initial + used
        val local = shared.after(InventoryAction.Undo(listOf(used.id)), "first", 30)
        val note = InventoryAction.SaveProduct(food.copy(note = "For lunch"))
        for (at in listOf(20L, 30L, 40L)) {
            val peer = shared.after(note, "second", at)
            val safe = HouseholdLog.check(shared).merge(HouseholdLog.check(peer))
            assertEquals("For lunch", safe.inventory.product(food.id)!!.note)
            assertEquals(5000L, safe.inventory.batch(batch.id)!!.quantity)
            refuse(Conflict.STOCK, local, peer)
        }
    }

    @Test
    fun aCompleteReceiptAndItsUndoCanMeetAnUnrelatedPurchaseButCannotEraseAUse() = runBlocking {
        val inventory = Inventory.replay(initial)
        val stock = FoodStock.of(inventory)
        val items = ReceiptParser.read(listOf("CARROTS 2.50", "BUTTER 8.00", "CARROTS 2.50", "TOTAL 13.00"))
        val areas = inventory.storageAreas
        val review = ReceiptReview.prepare(items, stock, table, areas, null, "fridge", '.')
        assertEquals(3, review.selectedCount)
        val receipt = plan(initial, AddReceipt(review, stock.products, areas, today), "shop")
        val second = HouseholdLog.check(initial + purchase("extra"))
        val first = HouseholdLog.check(initial + receipt)
        val both = first.merge(second)
        assertEquals(3, both.inventory.products.size)
        assertEquals(5, both.inventory.batches.size)
        assertEquals(both.changes, second.merge(first).changes)
        val cancelled = HouseholdLog.check(first.changes + undo(receipt))
        assertEquals(second.inventory, both.merge(cancelled).inventory)
        assertEquals(second.inventory, cancelled.merge(second).inventory)
        val bought = both.inventory.batches.first { it.productId != food.id }
        val taken = both.changes + use("other", 500, bought.id).copy(at = 22)
        refuse(Conflict.STOCK, taken, cancelled.changes)
    }

    @Test
    fun equalBarcodesAndTheCombinedBackupLimitsAreCheckedAfterTheUnion() {
        fun saved(id: String, code: String?, note: String? = null) = Change(
            "save-$id", 1, id, ChangeBody.ProductSaved(food.copy(id = id, barcode = code, note = note)),
        )
        refuse(Conflict.BARCODE, listOf(saved("one", "036000291452")), listOf(saved("two", "0036000291452")))
        val large = "a".repeat(BackupLog.MAX_LINE_BYTES)
        refuse(Conflict.LIMIT, listOf(saved("one", null, large)))
        val note = large.dropLast(1024)
        refuse(Conflict.LIMIT, (1..17).map { saved("first-$it", null, note) }, (1..17).map { saved("second-$it", null, note) })
    }
}
