// Check the stock shown for each choice, the preserved history and a retry from either phone.
package com.cvke.fridge.household

import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.inventory.BatchSplits
import com.cvke.fridge.inventory.InventoryAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StockReviewTest {
    private val today = CalendarDate.parse("2026-12-18")!!
    private val food = Product("soup", "Soup", Category.MEALS, MeasureUnit.CUP, null, null)
    private val pot = Batch("pot", food.id, 6000, "fridge", today, null)
    private val initial = listOf(
        Change("food", 1, "first", ChangeBody.ProductSaved(food)),
        Change("purchase", 2, "first", ChangeBody.BatchAdded(pot)),
    )

    private fun take(phone: String, at: Long, quantity: Long, id: String = pot.id) =
        Change("use-$phone-$at", at, phone, ChangeBody.BatchUsed(id, quantity, today))

    private fun add(phone: String, at: Long, id: String, quantity: Long) =
        Change("extra-$phone-$at", at, phone, ChangeBody.BatchAdded(pot.copy(id = id, quantity = quantity)))

    private suspend fun review(left: HouseholdLog, right: HouseholdLog): StockReview {
        try {
            left.merge(right)
        } catch (failure: LogConflict) {
            assertNotNull(failure.review)
            return checkNotNull(failure.review)
        }
        error("Expected an unresolved choice")
    }

    private suspend fun accept(a: List<Change>, b: List<Change>, selection: (StockReview) -> Map<String, String>): HouseholdLog {
        val first = HouseholdLog.check(a)
        val second = HouseholdLog.check(b)
        val request = review(first, second)
        val picks = selection(request)
        val result = request.preview(picks).result
        val other = review(second, first).preview(picks).result
        assertEquals(other.summary, result.summary)
        assertEquals(other.changes, result.changes)
        assertTrue(result.changes.containsAll(a + b))
        assertTrue(result.inventory.rejected.isEmpty())
        assertEquals(result.inventory, BackupLog.from(result.changes).inventory)
        assertSame(result, result.merge(first))
        assertSame(result, second.merge(result))
        return result
    }

    @Test
    fun keepingOneNoteExplainsWhyTheOtherPhonesUseStillCounts() = runBlocking {
        val lunch = HouseholdLog.check(initial + Change("lunch", 3, "one", ChangeBody.ProductSaved(food.copy(note = "Lunch"))))
        val dinner = HouseholdLog.check(initial + Change("dinner", 4, "two", ChangeBody.ProductSaved(food.copy(note = "Dinner"))) +
            take("two", 5, 6000))
        for (choice in listOf(review(lunch, dinner), review(dinner, lunch))) {
            val result = choice.preview(mapOf(food.id to lunch.summary.digest))
            assertTrue(result.changes.single().includesOther)
            assertEquals("Lunch", result.stock.getValue(food.id).product?.note)
            assertTrue(result.stock.getValue(food.id).batches.isEmpty())
            assertEquals(6000L, result.result.inventory.history.single().quantity)
            assertTrue(!choice.preview(mapOf(food.id to dinner.summary.digest)).changes.single().includesOther)
        }
    }

    @Test
    fun matchingChangesOfferTheSameSingleAnswerOnBothPhones() = runBlocking {
        for (body in listOf(
            ChangeBody.BatchUsed(pot.id, 6000, today),
            ChangeBody.BatchThrownAway(pot.id, 6000, today),
            ChangeBody.BatchFrozen(pot.id, "freezer", today),
            ChangeBody.ProductDeleted(food.id),
        )) {
            val left = HouseholdLog.check(initial + Change("first", 5, "one", body))
            val right = HouseholdLog.check(initial + Change("second", 9, "two", body))
            val a = review(left, right)
            val b = review(right, left)
            val answer = checkNotNull(a.choices.single().once)
            assertEquals(answer, b.choices.single().once)
            val result = a.preview(mapOf(food.id to answer))
            assertEquals(Replaced.ONCE, result.changes.single().replaced)
            assertEquals(result.result.summary, b.preview(mapOf(food.id to answer)).result.summary)
            assertEquals(left.inventory.activeBatches, result.result.inventory.activeBatches)
            assertEquals(left.inventory.history.sumOf { it.quantity }, result.result.inventory.history.sumOf { it.quantity })
        }
    }

    @Test
    fun twoUsesOfTheLastFourCupsCanBeSettledWithoutChangingAnotherPurchase() = runBlocking {
        for (time in listOf(4L, 5L, 6L)) {
            val first = initial + take("left", 5, 4000) + add("left", 8, "spare", 3000)
            val second = initial + take("right", time, 5000)
            for ((pick, left) in listOf(first to 2000L, second to 1000L)) {
                val winner = HouseholdLog.check(pick).summary.digest
                val result = accept(first, second) { mapOf(food.id to winner) }
                assertEquals(left, result.inventory.batch(pot.id)!!.quantity)
                assertEquals(3000L, result.inventory.batch("spare")!!.quantity)
                assertEquals(6000L - left, result.inventory.history.single().quantity)
            }
            val empty = accept(first, second) { mapOf(food.id to StockReview.EMPTY) }
            assertEquals(0L, empty.inventory.batch(pot.id)!!.quantity)
            assertEquals(6000L, empty.inventory.history.sumOf { it.quantity })
        }
    }

    @Test
    fun aSplitCanWinAgainstAnotherSplitAndBeSplitAgain() = runBlocking {
        val first = initial.after(InventoryAction.SplitBatch(pot, 4000, StorageArea.freezer), "one", 10)
        val second = initial.after(InventoryAction.SplitBatch(pot, 3000, null), "two", 11)
        for (keep in listOf(first, second)) {
            val source = HouseholdLog.check(keep)
            val result = accept(first, second) { mapOf(food.id to source.summary.digest) }
            val surviving = result.inventory.activeBatches
            assertEquals(6000L, surviving.sumOf { it.quantity })
            assertEquals(2, surviving.size)
            val part = surviving.single { it.id != pot.id }
            assertEquals(source.inventory.activeBatches.single { it.id != pot.id }.copy(id = part.id), part)
            assertEquals(pot.id, BatchSplits.sources(result.changes)[part.id])
            val rest = result.inventory.batch(pot.id)!!
            val a = result.changes.after(InventoryAction.SplitBatch(rest, 500, null), "three", 100)
            val b = result.changes + take("four", 104, 1000)
            val winner = HouseholdLog.check(a).summary.digest
            assertEquals(6000L, accept(a, b) { mapOf(food.id to winner) }.inventory.activeBatches.sumOf { it.quantity })
        }
    }

    @Test
    fun deletingAtTheTimeOfTheSecondSplitRecordCannotSeparateThePair() = runBlocking {
        val split = initial.after(InventoryAction.SplitBatch(pot, 4000, StorageArea.freezer), "one", 10)
        for (remove in listOf(InventoryAction.DeleteBatches(food.id, listOf(pot.id)), InventoryAction.DeleteProduct(food.id))) {
            val other = initial.after(remove, "two", split.last().at)
            val result = accept(split, other) { mapOf(food.id to it.local.summary.digest) }
            assertEquals(pot.copy(quantity = 2000), result.inventory.batch(pot.id))
            val frozen = result.inventory.activeBatches.single { it.id != pot.id }
            assertEquals(4000L, frozen.quantity)
            assertEquals("freezer", frozen.storageAreaId)
            assertEquals(pot.id, BatchSplits.sources(result.changes)[frozen.id])
        }
    }

    @Test
    fun twoSeparateDeletionsStillShowWhichFoodWillBeRemoved() = runBlocking {
        val left = initial.after(InventoryAction.DeleteProduct(food.id), "left", 5)
        val right = initial.after(InventoryAction.DeleteProduct(food.id), "right", 8)
        val result = accept(left, right) {
            assertEquals("Soup", it.choices.single().name)
            mapOf(food.id to it.peer.summary.digest)
        }
        assertTrue(result.inventory.products.isEmpty())
    }

    @Test
    fun aLaterPurchaseKeepsItsUsesWhenTheOtherPhoneDeletedTheFood() = runBlocking {
        val removed = initial + Change("delete", 5, "one", ChangeBody.ProductDeleted(food.id))
        val new = initial + add("two", 8, "new", 5000) + take("two", 9, 2000, "new")
        val kept = accept(removed, new) { mapOf(food.id to it.peer.summary.digest) }
        assertEquals(listOf(3000L, 6000L), kept.inventory.activeBatches.map { it.quantity }.sorted())
        assertEquals(2000L, kept.inventory.history.single().quantity)
        val deleted = accept(removed, new) { mapOf(food.id to it.local.summary.digest) }
        assertTrue(deleted.inventory.products.isEmpty())
        assertTrue(deleted.inventory.activeBatches.isEmpty())
    }

    @Test
    fun choicesForTwoDatesDoNotDiscardUnrelatedFoodOrAnAgreedNote() = runBlocking {
        fun change(phone: String, at: Long, offset: Int) = Change("change-$phone", at, phone, ChangeBody.BatchEdited(
            pot.id, pot.quantity, pot.storageAreaId, today,
            ExpiryDate(today.plusDays(offset)!!, ExpirySource.PRINTED), null, null, null,
        ))
        val later = Change("note", 15, "left", ChangeBody.ProductSaved(food.copy(note = "Lunch")))
        val first = initial + change("first", 8, 1) + later
        val second = initial + change("second", 9, 5)
        val keep = accept(first, second) { mapOf(food.id to it.peer.summary.digest) }
        assertEquals(today.plusDays(5), keep.inventory.batch(pot.id)?.expiry?.date)
        assertEquals("Lunch", keep.inventory.product(food.id)?.note)
    }

    @Test
    fun theDecisionCanReinstateOneSharedUseWithoutUndoingAnUndo() = runBlocking {
        val used = take("one", 5, 2000)
        val shared = initial + used
        val first = shared.after(InventoryAction.Undo(listOf(used.id)), "first", 20)
        val second = shared + take("two", 18, 1000)
        val restored = accept(first, second) { mapOf(food.id to it.local.summary.digest) }
        assertEquals(6000L, restored.inventory.batch(pot.id)?.quantity)
        assertTrue(restored.inventory.history.isEmpty())
        val both = accept(first, second) { mapOf(food.id to it.peer.summary.digest) }
        assertEquals(3000L, both.inventory.batch(pot.id)?.quantity)
        assertEquals(listOf(1000L, 2000L), both.inventory.history.map { it.quantity }.sorted())
    }

    @Test
    fun theBarcodeOwnerCanChangeWithoutCombiningUnitsOrDroppingEitherPurchase() = runBlocking {
        val carton = food.copy(barcode = "036000291452")
        val can = food.copy(id = "can", name = "Tomato soup", unit = MeasureUnit.G, barcode = "0036000291452")
        val first = initial + Change("code", 5, "first", ChangeBody.ProductSaved(carton))
        val second = initial + Change("save", 5, "second", ChangeBody.ProductSaved(can)) +
            Change("buy", 6, "second", ChangeBody.BatchAdded(pot.copy(id = "tin", productId = can.id, quantity = 500000)))
        for (chosen in listOf(can, carton)) {
            val answer = accept(first, second) { mapOf(it.codes.single().key to chosen.id) }
            assertEquals(2, answer.inventory.products.size)
            assertEquals(chosen, answer.inventory.products.single { it.barcode != null })
            assertEquals(6000L, answer.inventory.batch(pot.id)?.quantity)
            assertEquals(500000L, answer.inventory.batch("tin")?.quantity)
            assertEquals(MeasureUnit.G, answer.inventory.product(can.id)?.unit)
            assertEquals(MeasureUnit.CUP, answer.inventory.product(carton.id)?.unit)
        }
    }
}
