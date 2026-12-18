// Check split recovery across offline edits, interrupted sync and dependent changes.
package com.cvke.fridge.household

import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.BatchSplits
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.InventoryActions
import com.cvke.fridge.inventory.NewChanges
import com.cvke.fridge.inventory.Planned
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

private val today = CalendarDate.parse("2026-12-18")!!
private val foods by lazy { FoodTable.decode(File("../spec/foods.json").readText()) }

internal fun List<Change>.after(action: InventoryAction, phone: String, at: Long): List<Change> {
    var serial = 0
    fun id() = "$phone-$at-" + ++serial
    val plan = InventoryActions.plan(action, Inventory.replay(this), today, foods, ::id) as Planned.Changes
    return this + NewChanges.stamp(plan.bodies, this, at, phone, ::id)
}

class CancelledSplitTest {
    private val food = Product("soup", "Soup", Category.MEALS, MeasureUnit.CUP, null, null)
    private val pot = Batch("pot", food.id, 6000, "fridge", today, null)
    private val initial = listOf(
        Change("product", 1, "first", ChangeBody.ProductSaved(food)),
        Change("batch", 2, "first", ChangeBody.BatchAdded(pot)),
    )
    private val split = InventoryAction.SplitBatch(pot, 4000, StorageArea.freezer)
    private val divided = initial.after(split, "a", 100)
    private val undo = InventoryAction.Undo(divided.takeLast(2).map { it.id })
    private val cancelled = divided.after(undo, "a", 110)
    private val part = (divided.last().body as ChangeBody.BatchAdded).batch

    private fun take(quantity: Long, batch: Batch = pot) =
        InventoryAction.Take(food.id, listOf(batch.id), quantity, Outcome.USED)

    private suspend fun checkBothWays(a: List<Change>, b: List<Change>, expected: Inventory): HouseholdLog {
        val left = HouseholdLog.check(a)
        val right = HouseholdLog.check(b)
        val combined = left.merge(right)
        assertEquals((a + b).distinctBy { it.id }.sortedWith(HouseholdLog.order), combined.changes)
        assertEquals(expected, combined.inventory)
        assertEquals(combined.changes, right.merge(left).changes)
        val saved = HouseholdLog.check(BackupLog.from(combined.changes).changes)
        assertEquals(expected, saved.inventory)
        assertSame(saved, saved.merge(left))
        assertSame(saved, saved.merge(right))
        assertSame(saved, saved.merge(combined))
        return saved
    }

    private fun refuse(left: List<Change>, right: List<Change> = emptyList(), reason: Conflict = Conflict.STOCK) {
        for ((a, b) in listOf(left to right, right to left)) {
            val failure = assertThrows(LogConflict::class.java) { runBlocking { HouseholdLog.check(a).merge(HouseholdLog.check(b)) } }
            assertEquals(reason, failure.reason)
        }
    }

    @Test
    fun independentChangesSurviveACancelledSplitRegardlessOfClockOrder() = runBlocking {
        val actions = listOf(
            take(1000), take(4000), take(6000), InventoryAction.OpenBatch(pot.id), split,
            InventoryAction.FreezeBatch(pot.id, "freezer"), InventoryAction.DeleteProduct(food.id),
        )
        for (at in listOf(50L, 99L, 100L, 101L, 105L, 110L, 111L, 120L)) {
            for (action in actions) {
                val other = initial.after(action, "b", at)
                val saved = checkBothWays(cancelled, other, Inventory.replay(other))
                val survivor = saved.inventory.batch(pot.id)?.takeIf { it.isActive } ?: continue
                val next = saved.changes.after(take(500), "a", 130)
                val expected = Inventory.replay(other.after(take(500), "a", 130))
                val again = checkBothWays(next, saved.changes, expected)
                assertEquals(survivor.quantity - 500, again.inventory.batch(pot.id)!!.quantity)
                assertEquals(pot.id, BatchSplits.sources(again.changes)[part.id])
            }
        }
    }

    @Test
    fun aSharedUseBeforeTheSplitDoesNotPreventAnIndependentDeletion() = runBlocking {
        val used = initial.after(take(1000), "a", 10)
        val smaller = Inventory.replay(used).batch(pot.id)!!
        val active = used.after(split.copy(source = smaller), "a", 100)
        val deleted = used.after(InventoryAction.DeleteProduct(food.id), "b", 50)
        refuse(active, deleted)
        val saved = checkBothWays(active.after(undo, "a", 110), deleted, Inventory.replay(deleted))
        assertEquals(0, saved.inventory.products.size)
    }

    @Test
    fun anEmptyDestinationCanChangeOrDisappearAfterACancelledMove() = runBlocking {
        for (kind in StorageKind.entries) {
            val setup = initial.after(InventoryAction.SaveStorageArea(null, "Downstairs", kind), "a", 10)
            val area = Inventory.replay(setup).storageAreas.single { !it.fixed }
            val active = setup.after(split.copy(moveTo = area), "a", 100)
            val restored = active.after(undo, "a", 110)
            for (action in listOf(
                InventoryAction.SaveStorageArea(area.id, "Upstairs", StorageKind.FRIDGE),
                InventoryAction.SaveStorageArea(area.id, "Upstairs", StorageKind.FREEZER),
                InventoryAction.DeleteStorageArea(area.id),
            )) {
                val changed = setup.after(action, "b", 50)
                refuse(active, changed)
                checkBothWays(restored, changed, Inventory.replay(changed))
            }
            refuse(restored - setup.last(), reason = Conflict.INVALID)
        }
    }

    @Test
    fun cancellingAnEarlierUseDoesNotReapplyTheSplitOnTheNextSync() = runBlocking {
        val used = initial.after(take(1000), "b", 10)
        val smaller = Inventory.replay(used).batch(pot.id)!!
        val active = used.after(split.copy(source = smaller), "a", 100)
        val other = used.after(InventoryAction.Undo(listOf(used.last().id)), "b", 50)
        refuse(active, other)
        val restored = active.after(undo, "a", 110)
        val saved = checkBothWays(restored, other, Inventory.replay(initial))
        val again = saved.changes.after(split, "a", 150)
        val repeated = checkBothWays(again, saved.changes, Inventory.replay(initial.after(split, "a", 150)))
        assertEquals(6000L, repeated.inventory.activeBatches.sumOf { it.quantity })
    }

    @Test
    fun undoAfterTheOtherPhoneSawTheSplitProtectsItsEditsEvenOnAPrefixRetry() {
        for (action in listOf(take(1000), InventoryAction.OpenBatch(pot.id), InventoryAction.DeleteProduct(food.id))) {
            val edited = divided.after(action, "b", 105)
            refuse(cancelled, edited)
            refuse(edited, edited.after(undo, "a", 110))
        }
        refuse(cancelled, divided.after(take(1000, part), "b", 105))
        refuse(cancelled, divided.after(InventoryAction.SplitBatch(part, 1000, StorageArea.fridge), "b", 105))
    }

    @Test
    fun samePhoneCannotIgnoreItsOwnUseOrAnEditDuringTheSplit() = runBlocking {
        val used = initial.after(take(1000), "a", 50)
        refuse(cancelled, used)
        val smaller = Inventory.replay(used).batch(pot.id)!!
        val changed = used.after(split.copy(source = smaller), "a", 100).after(undo, "a", 110)
        val other = initial.after(take(500), "b", 40)
        checkBothWays(changed, other, Inventory.replay(used + other))
        val edited = divided.after(take(500), "a", 105)
        refuse(edited.after(take(500), "b", 106).after(undo, "a", 110))
        refuse(divided.after(InventoryAction.DeleteProduct(food.id), "a", 105).after(undo, "a", 110))
        for (stamp in listOf(100L, 101L, 105L, 110L, 111L)) {
            val local = initial.after(take(1000), "a", stamp).last()
            refuse(cancelled, initial + local.copy(id = "first"))
            refuse(cancelled, initial + local.copy(id = "z-last"))
        }
    }

    @Test
    fun cancelledPairsStillRequireAnEarlierSourceAndACompleteOrderedUndo() {
        val source = divided[2]
        val edit = source.body as ChangeBody.BatchEdited
        val end = cancelled.takeLast(2)
        val added = divided.last()
        val earlierUse = initial.after(take(500), "b", 50)
        for (invalid in listOf(
            added.copy(id = "other"), added.copy(at = 102), added.copy(origin = "b"),
            added.copy(body = ChangeBody.BatchAdded(part.copy(productId = "other"))),
            added.copy(body = ChangeBody.BatchAdded(part.copy(frozenDate = null))),
        )) refuse(earlierUse + source + invalid + end, reason = Conflict.INVALID)
        refuse(initial + source.copy(body = edit.copy(batchId = "missing")) + added + end, reason = Conflict.INVALID)
        refuse(cancelled - initial.last() + initial.last().copy(at = 103), reason = Conflict.INVALID)
        refuse(divided + end[0].copy(at = 101) + end[1].copy(at = 102), reason = Conflict.INVALID)
        refuse(divided + end[0] + end[1].copy(origin = "b"), reason = Conflict.INVALID)
        refuse(divided + end[0], reason = Conflict.INVALID)
        refuse(divided + end[1], reason = Conflict.INVALID)
        refuse(cancelled.after(InventoryAction.Undo(listOf(end[0].id)), "a", 130), reason = Conflict.INVALID)
    }

    @Test
    fun nestedPortionsMustBeCancelledBeforeTheirSource() = runBlocking {
        val nested = divided.after(InventoryAction.SplitBatch(part, 1000, StorageArea.fridge), "a", 103)
        val undoNested = InventoryAction.Undo(nested.takeLast(2).map { it.id })
        val restored = nested.after(undoNested, "a", 106).after(undo, "a", 110)
        val other = initial.after(take(1000), "b", 50)
        checkBothWays(restored, other, Inventory.replay(other))
        refuse(nested.after(undo, "a", 110), reason = Conflict.INVALID)
        refuse(nested.after(undo, "a", 110).after(undoNested, "a", 120), reason = Conflict.INVALID)
        val late = nested.takeLast(2).map { it.copy(at = it.at + 20) }
        refuse((cancelled + late).after(undoNested, "a", 130), reason = Conflict.INVALID)
        val portion = (nested.last().body as ChangeBody.BatchAdded).batch
        val wrongAmount = nested.last().copy(body = ChangeBody.BatchAdded(portion.copy(quantity = 2000)))
        refuse(restored - nested.last() + wrongAmount)
    }
}
