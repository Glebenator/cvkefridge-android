// Check the quantities, dates, history and backup of a divided batch.
package com.cvke.fridge.inventory

import com.cvke.fridge.backup.BackupArchive
import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.GoodUntil
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.RejectionReason
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.history.HistoryContent
import com.cvke.fridge.reminder.ReminderRules
import com.cvke.fridge.ui.FoodDetail
import com.cvke.fridge.ui.FoodPage
import com.cvke.fridge.ui.InventoryContent
import com.cvke.fridge.ui.NO_TIPS
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BatchSplitsTest {
    @get:Rule
    val files = TemporaryFolder()

    private val today = CalendarDate.parse("2026-12-17")!!
    private val food = Food(
        "soup", "Soup", null, Category.MEALS, emptyList(),
        mapOf(StorageKind.FRIDGE to 7, StorageKind.FREEZER to 90), openedDays = mapOf(StorageKind.FRIDGE to 2),
    )
    private val foods = FoodTable(listOf(food))
    private val product = Product("p", "My soup", Category.MEALS, MeasureUnit.CUP, "3017620422003", food.id, "For lunch", "Keep cold")
    private val batch = Batch(
        "b".repeat(64), product.id, 6000, "fridge", today.plusDays(-2)!!,
        ExpiryDate(today.plusDays(7)!!, ExpirySource.PRINTED, DateType.USE_BY),
    )
    private val pantry = StorageArea("pantry", "Shelf", StorageKind.PANTRY, false)
    private val ice = StorageArea("ice", "Garage", StorageKind.FREEZER, false)
    private val fridge = StorageArea.fridge
    private val freezer = StorageArea.freezer

    private fun start(source: Batch = batch) = listOf(
        ChangeBody.StorageAreaSaved(pantry.id, pantry.name, pantry.kind),
        ChangeBody.StorageAreaSaved(ice.id, ice.name, ice.kind),
        ChangeBody.ProductSaved(product),
        ChangeBody.BatchAdded(source.copy(quantity = source.quantity + 1250)),
        ChangeBody.BatchUsed(source.id, 1000, today),
        ChangeBody.BatchThrownAway(source.id, 250, today),
    ).mapIndexed { i, body -> Change("c-$i", i.toLong(), "phone", body) }

    private fun apply(log: List<Change>, action: InventoryAction, day: CalendarDate = today): List<Change> {
        val id = { UUID.randomUUID().toString() }
        val plan = InventoryActions.plan(action, Inventory.replay(log), day, foods, id) as Planned.Changes
        if (action is InventoryAction.SplitBatch) assertTrue(plan.undoable)
        return log + NewChanges.stamp(plan.bodies, log, 1, "phone", id)
    }

    private suspend fun restore(log: List<Change>): BackupLog {
        val archive = BackupArchive { error("No photos") }
        val file = files.newFile()
        archive.write(file, 100, BackupLog.from(log), emptyMap())
        val restored = archive.read(file, files.newFolder())
        restored.verify()
        assertEquals(log, restored.log.changes)
        return restored.log
    }

    @Test
    fun freezeFourOfSixThenThawOneAndUndoEachActionAfterRestore() = runBlocking {
        val initial = start()
        val before = Inventory.replay(initial)
        val frozen = restore(apply(initial, InventoryAction.SplitBatch(batch, 4000, ice)))
        val cold = frozen.inventory.batch(batch.id)!!
        val four = frozen.inventory.batches.single { it.id != batch.id }
        assertEquals(batch.copy(quantity = 2000), cold)
        assertEquals(batch.copy(id = four.id, quantity = 4000, storageAreaId = ice.id, frozenDate = today), four)
        assertTrue(ReminderRules.foods(frozen.inventory, today, 2, foods).isEmpty())

        val later = today.plusDays(3)!!
        val thawed = restore(apply(frozen.changes, InventoryAction.SplitBatch(four, 1000, fridge), later))
        val stock = thawed.inventory
        val one = stock.batches.single { it.thawedDate != null }
        assertEquals(mapOf(four.id to batch.id, one.id to four.id), BatchSplits.sources(thawed.changes))
        assertEquals(four.copy(id = one.id, quantity = 1000, storageAreaId = fridge.id, thawedDate = later), one)
        assertEquals(four.copy(quantity = 3000), stock.batch(four.id))
        assertEquals(cold, stock.batch(batch.id))
        assertEquals(before.products, stock.products)
        assertEquals(HistoryContent.lines(before), HistoryContent.lines(stock))

        val detail = FoodDetail.of(stock, product.id, later, foods, NO_TIPS)!!
        assertEquals(6000L, detail.total)
        assertEquals(listOf(one.id, cold.id, four.id), detail.batches.map { it.id })
        val fromFreezer = FoodPage(detail, HistoryContent.lines(stock), listOf(four.id))
        assertEquals(listOf(four.id), fromFreezer.selectedIds)
        assertEquals(3000L, fromFreezer.selected.single().quantity)
        assertEquals(ice.id, fromFreezer.selectedArea)
        assertEquals(HistoryContent.lines(before), fromFreezer.history)
        val all = FoodPage(detail, HistoryContent.lines(stock), null)
        assertEquals(listOf(one.id, cold.id, four.id), all.selectedIds)
        assertEquals(null, all.selectedArea)
        assertEquals(GoodUntil(later.plusDays(1)!!, GoodUntilSource.THAWED), detail.batches[0].goodUntil)
        assertEquals(GoodUntil(batch.expiry!!.date, GoodUntilSource.PRINTED), detail.batches[1].goodUntil)
        assertEquals(GoodUntil(today.plusDays(90)!!, GoodUntilSource.FROZEN), detail.batches[2].goodUntil)
        assertTrue(detail.batches.first().freezeTargets.isEmpty())
        val rows = InventoryContent.of(stock, later, foods).foods
        assertEquals(mapOf(fridge.id to 3000L, ice.id to 3000L), rows.associate { it.areaId to it.quantity })
        val reminder = ReminderRules.foods(stock, later, 2, foods).single()
        assertEquals(one.id, reminder.batchId)
        assertTrue(reminder.estimated)
        assertEquals(null, reminder.dateType)

        val undoThaw = InventoryAction.Undo(thawed.changes.drop(frozen.changes.size).map { it.id })
        val refrozen = restore(apply(thawed.changes, undoThaw, later))
        assertEquals(frozen.inventory, refrozen.inventory)
        val undoFreeze = InventoryAction.Undo(frozen.changes.drop(initial.size).map { it.id })
        assertEquals(before, restore(apply(refrozen.changes, undoFreeze, later)).inventory)
    }

    @Test
    fun nestedPortionsCountAsOnePurchaseEvenAfterUseAndRestore() = runBlocking {
        val initial = start()
        val recent = AddAgain.recent(initial, Inventory.replay(initial))
        val freeze = apply(initial, InventoryAction.SplitBatch(batch, 4000, ice))
        val frozen = Inventory.replay(freeze).batches.single { it.id != batch.id }
        val thaw = apply(freeze, InventoryAction.SplitBatch(frozen, 1000, fridge))
        val split = restore(thaw)
        assertEquals(recent, AddAgain.recent(thaw, split.inventory))
        assertTrue(AddAgain.shown(AddAgain.recent(thaw, split.inventory), mapOf(product.id to recent.single().at)).isEmpty())
        val one = split.inventory.batches.single { it.thawedDate != null }
        val used = apply(thaw, InventoryAction.Take(product.id, listOf(one.id), 1000, Outcome.USED))
        val discarded = apply(used, InventoryAction.Take(product.id, listOf(frozen.id), 250, Outcome.THROWN_AWAY))
        val undo = apply(thaw, InventoryAction.Undo(thaw.drop(freeze.size).map { it.id }))
        for (log in listOf(freeze, thaw, discarded, undo)) {
            val stock = restore(log)
            val sources = BatchSplits.sources(stock.changes)
            val batches = FoodStock.of(stock.inventory, splitSources = sources).batches
            assertEquals(fridge.id, AddAgain.lastAreaId(stock.changes, stock.inventory, "phone", sources))
            assertEquals(AgainValues(fridge.id, 7250), batches.values(product.id))
            assertEquals(AgainValues(fridge.id, 7250), batches.values(product.id, forScan = true))
        }
        assertEquals(discarded.last().at, AddAgain.recent(discarded, Inventory.replay(discarded)).single().at)
        val bought = apply(
            discarded, InventoryAction.AddFood(product.id, product.name, product.category, product.unit, product.foodId, 2250, pantry.id, null),
        )
        val stock = restore(bought)
        val sources = BatchSplits.sources(stock.changes)
        assertEquals(pantry.id, AddAgain.lastAreaId(stock.changes, stock.inventory, "phone", sources))
        assertEquals(AgainValues(pantry.id, 2250), AddAgain.Batches(stock.inventory, sources).values(product.id, forScan = true))
    }

    @Test
    fun deletingTheRemainderKeepsTheUnitLockedAndDoesNotTurnThePortionIntoAPurchase() {
        val split = apply(start(), InventoryAction.SplitBatch(batch, 3000, freezer))
        val log = apply(split, InventoryAction.DeleteBatches(product.id, listOf(batch.id)))
        val stock = Inventory.replay(log)
        val batches = AddAgain.Batches(stock, BatchSplits.sources(log))
        assertTrue(batches.hasBatches(product.id))
        assertTrue(product.id in batches.active)
        assertEquals(AgainValues(null, null), batches.values(product.id))
        assertTrue(AddAgain.recent(log, stock).isEmpty())
    }

    @Test
    fun simultaneousSplitsIdentifyTheSameSourceBeforeCombiningPhoneLogs() = runBlocking {
        val original = start()
        val a = restore(apply(original, InventoryAction.SplitBatch(batch, 4000, freezer)))
        val b = restore(apply(original, InventoryAction.SplitBatch(batch, 3000, null)).map {
            if (it in original) it else it.copy(origin = "other-phone")
        })
        val first = a.inventory.batches.single { it.id != batch.id }
        val second = b.inventory.batches.single { it.id != batch.id }
        val incoming = (a.changes.drop(original.size) + b.changes.drop(original.size)).sortedByDescending { it.at }
        assertEquals(4, incoming.distinctBy { it.id }.size)
        assertEquals(mapOf(first.id to batch.id, second.id to batch.id), BatchSplits.sources(incoming))
        assertTrue(BatchSplits.sources(incoming.filter { it.body is ChangeBody.BatchAdded }).isEmpty())
    }

    @Test
    fun openingAQuantityInLocalDigitsAffectsOnlyItsDateAndReminder() = runBlocking {
        for (text in listOf("0,001", "٣٫٢٥", "5.999")) {
            val quantity = (QuantityText.parse(text) as TypedQuantity.Value).thousandths
            val initial = start()
            val split = apply(initial, InventoryAction.SplitBatch(batch, quantity, moveTo = null))
            val inventory = BackupLog.from(split).inventory
            val part = inventory.activeBatches.single { it.openedDate != null }
            assertEquals(batch.copy(id = part.id, quantity = quantity, openedDate = today), part)
            assertEquals(batch.copy(quantity = 6000 - quantity), inventory.batch(batch.id))
            val reminder = ReminderRules.foods(inventory, today, 2, foods).single()
            assertEquals(part.id, reminder.batchId)
            assertTrue(reminder.opened)
            val undo = InventoryAction.Undo(split.drop(initial.size).map { it.id })
            assertEquals(Inventory.replay(initial), BackupLog.from(apply(split, undo)).inventory)
        }
    }

    @Test
    fun movingStoredFoodKeepsItsDatesAndChangesOnlyAnEstimateForADifferentKind() {
        fun moved(source: Batch, area: StorageArea): Batch {
            val split = apply(start(source), InventoryAction.SplitBatch(source, 1234, area))
            val inventory = Inventory.replay(split)
            assertEquals(source.copy(quantity = source.quantity - 1234), inventory.batch(source.id))
            return inventory.activeBatches.single { it.id != source.id }
        }
        val chosen = batch.copy(expiry = ExpiryDate(today, ExpirySource.CHOSEN), openedDate = today)
        assertEquals(chosen.expiry, moved(chosen, pantry).expiry)
        val frozen = moved(chosen, freezer)
        assertEquals(chosen.openedDate, frozen.openedDate)
        val earlier = frozen.copy(quantity = 3000, frozenDate = today.plusDays(-1))
        assertEquals(earlier.frozenDate, moved(earlier, ice).frozenDate)
        val boughtFrozen = batch.copy(storageAreaId = ice.id, expiry = null)
        val thawed = moved(boughtFrozen, fridge)
        assertEquals(null, thawed.frozenDate)
        assertEquals(today, thawed.thawedDate)
        assertEquals(null, thawed.expiry)
        val estimated = batch.copy(expiry = foods.estimate(food.id, fridge.kind, batch.dateAdded))
        assertEquals(null, moved(estimated, pantry).expiry)
        assertEquals(estimated.expiry, moved(estimated, ice).expiry)
        assertEquals(estimated.expiry, moved(estimated.copy(storageAreaId = pantry.id), fridge).expiry)
    }

    @Test
    fun badAmountsChangedBatchesAndUnsafeMovesCannotCreateAPortion() {
        val request = InventoryAction.SplitBatch(batch, 1000, freezer)
        fun plan(action: InventoryAction.SplitBatch, log: List<Change> = start(), day: CalendarDate = today) =
            InventoryActions.plan(action, Inventory.replay(log), day, foods) { error("Invalid request") }
        for (amount in listOf(Long.MIN_VALUE, 0L, 6000L, 6001L, Long.MAX_VALUE)) {
            assertEquals(Planned.Refused(RejectionReason.INVALID_QUANTITY), plan(request.copy(quantity = amount)))
        }
        val split = apply(start(), request)
        assertEquals(Planned.StockChanged, plan(request, split))
        assertEquals(Planned.StockChanged, plan(request, start(batch.copy(expiry = null))))
        assertTrue(plan(request, start(batch.copy(id = "other"))) is Planned.Refused)
        assertEquals(Planned.Refused(RejectionReason.BATCH_ENDED), plan(request, start(batch.copy(quantity = 0))))
        for (target in listOf(fridge, ice.copy(id = "gone"), ice.copy(kind = StorageKind.FRIDGE))) {
            assertTrue(plan(request.copy(moveTo = target)) is Planned.Refused)
        }
        val opened = batch.copy(openedDate = today.plusDays(-3))
        assertEquals(Planned.StockChanged, plan(request.copy(source = opened, moveTo = null), start(opened)))
        assertEquals(Planned.FreezeRefused, plan(request.copy(source = opened), start(opened)))
        assertEquals(Planned.FreezeRefused, plan(request, day = today.plusDays(8)!!))
        val thawed = batch.copy(thawedDate = today)
        assertEquals(Planned.FreezeRefused, plan(request.copy(source = thawed), start(thawed)))
        val existing = batch.copy(id = "already-here")
        val duplicate = InventoryActions.plan(request.copy(source = existing), Inventory.replay(start(existing)), today, foods) { existing.id }
        assertEquals(Planned.Refused(RejectionReason.DUPLICATE_BATCH), duplicate)
    }
}
