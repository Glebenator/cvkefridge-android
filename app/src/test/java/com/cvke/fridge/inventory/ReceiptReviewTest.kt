// Check receipt edits, one atomic write, backup validation and Undo with the real change log.
package com.cvke.fridge.inventory

import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.data.ChangeLogStore
import com.cvke.fridge.scan.ReceiptParser
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReceiptReviewTest {
    @get:Rule
    val folder = TemporaryFolder()

    private companion object {
        val today = CalendarDate.parse("2026-12-18")!!
        val foods = FoodTable.decode(File("../spec/foods.json").readText())
        val butter = Product("butter", "Butter", Category.DAIRY, MeasureUnit.PACK, "036000291452", "fk-1", "Salted", "Keep cold")
        val original = Batch(
            "first", butter.id, 6000, "freezer", today.plusDays(-4)!!,
            ExpiryDate(today.plusDays(8)!!, ExpirySource.PRINTED, DateType.USE_BY), today.plusDays(-1),
        )
        val changes = listOf(
            Change("original", 1, "phone", ChangeBody.ProductSaved(butter)),
            Change("old-batch", 2, "phone", ChangeBody.BatchAdded(original)),
        )

        fun id() = UUID.randomUUID().toString()
    }

    private val inventory = Inventory.replay(changes)
    private val stock = FoodStock.of(inventory)
    private val areas = inventory.storageAreas

    private fun review(vararg lines: String, openArea: String? = null, current: FoodStock = stock) =
        ReceiptReview.prepare(ReceiptParser.read(lines.toList()), current, foods, areas, null, openArea, ',')

    private fun plan(review: ReceiptReview): Planned.Changes {
        val action = AddReceipt(review, stock.products, areas, today)
        return InventoryActions.plan(action, inventory, today, foods, ::id) as Planned.Changes
    }

    @Test
    fun aDamagedNameNeedsConfirmationEvenIfItMatchesSavedFoodAndGetsAPackageDate() {
        val scanned = review("BUTTER? 4.79", "TABLE GRAPES 123456 3.49")
        val dated = scanned.date(0, today)
        val line = dated.lines.first()
        assertEquals(ReceiptCheck.NAME, line.check)
        assertFalse(line.selected)
        assertEquals(ExpiryInput.Printed(today), line.form.expiry)
        assertSame(scanned.lines[1], dated.lines[1])
        val purchase = plan(dated.select(0, true).select(1, false))
        val batch = (purchase.bodies.single() as ChangeBody.BatchAdded).batch
        assertEquals(butter.id, batch.productId)
        assertEquals(ExpirySource.PRINTED, batch.expiry?.source)
    }

    @Test
    fun anApprovedNameStaysOptionalEvenWithAnExactMatchAndEndsWhenThePrintedNameIsChosen() {
        val original = review("BTR 1.99", "BTR 1.99")
        val corrected = review("BUTTER 2.29").lines.single().form
        val edited = original.edit(1, corrected, rememberName = true)
        val changes = plan(edited).bodies
        fun updates(value: ReceiptReview) = ReceiptCorrections.update(emptyMap(), value.lines, changes)
        val saved = updates(edited)
        assertEquals(1, saved.size)
        assertTrue(updates(original.edit(1, corrected)).isEmpty())
        assertTrue(updates(edited.select(1, false)).isEmpty())
        val purchase = (changes.last() as ChangeBody.BatchAdded).batch
        assertEquals(purchase.id, saved.values.single())
        val log = Companion.changes + Change("confirmed", 3, "phone", ChangeBody.BatchAdded(purchase))
        fun suggestion(inventory: Inventory, label: String = "BTR 2.89") = ReceiptReview.prepare(
            ReceiptParser.read(listOf(label)), FoodStock.of(inventory), foods, inventory.storageAreas, null, null, '.',
            ReceiptCorrections(saved, inventory),
        ).lines.single()
        val bought = Inventory.replay(log)
        val offered = suggestion(bought)
        assertTrue(offered.suggested)
        assertFalse(offered.selected)
        assertEquals(butter.id, offered.form.selectedProductId)
        assertFalse(suggestion(bought, "BTR 0.888 kg @ 2.50/kg 2.22").suggested)
        val exact = butter.copy(id = "other", name = "BTR", barcode = null)
        val later = Inventory.replay(log + Change("new", 4, "phone", ChangeBody.ProductSaved(exact)))
        assertEquals(butter.id, suggestion(later).form.selectedProductId)
        assertTrue(suggestion(later).suggested)
        assertFalse(suggestion(later).selected)
        val regular = review("BTR 2.89", current = FoodStock.of(later)).lines.single()
        assertEquals(exact.id, regular.form.selectedProductId)
        assertTrue(ReceiptCorrections.update(saved, listOf(regular), listOf(
            ChangeBody.BatchAdded(purchase.copy(id = "printed", productId = exact.id)),
        )).isEmpty())
        assertFalse(suggestion(inventory).suggested)
    }

    @Test
    fun correctingASavedAbbreviationOrDamagedNameChangesTheNextTrip() {
        for ((label, name) in listOf("GRND BEEF" to "Ground beef", "CR?X" to "Crackers", "YUM! NUTS" to "Mixed nuts")) {
            val initial = review("$label 8.99").select(0, true)
            val first = plan(initial).bodies.mapIndexed { i, body -> Change("new$i", i + 3L, "phone", body) }
            val before = Inventory.replay(changes + first)
            val index = FoodStock.of(before)
            val scanned = review("$label 1.20", current = index)
            val corrected = AddFoodForm(name = name, storageAreaId = "fridge")
            val edited = scanned.edit(0, corrected, rememberName = true)
            val purchase = AddReceipt(edited, index.products, areas, today)
            val bodies = (purchase.plan(before, foods, today, ::id) as Planned.Changes).bodies
            val later = Inventory.replay(changes + first + bodies.mapIndexed { i, body -> Change("confirmed$i", 8L + i, "phone", body) })
            val saved = purchase.corrections(emptyMap(), bodies)
            val third = ReceiptReview.prepare(
                ReceiptParser.read(listOf("$label 3.00")), FoodStock.of(later), foods, areas, null, null, '.',
                ReceiptCorrections(saved, later),
            )
            val offered = third.lines.single()
            assertTrue(label, offered.suggested)
            assertFalse(offered.selected)
            assertEquals(name, offered.form.name)
            assertEquals(later.products.single { it.name == name }.id, offered.form.selectedProductId)
            val amount = third.edit(0, offered.form.copy(quantity = "2"))
            assertTrue(amount.lines.single().suggested)
            assertEquals(offered.scannedName, amount.lines.single().scannedName)
        }
    }

    @Test
    fun repeatFormsAndReceiptRowsUseThePurchaseAreaAfterFreezingEditingAndThawing() {
        val beef = Product("meat", "Ground beef", Category.MEAT, MeasureUnit.PACK, null, "fk-43")
        val fresh = Batch("fresh", beef.id, 1000, "fridge", today, null)
        val freezeEdit = ChangeBody.BatchEdited(fresh.id, 1000, "freezer", today, null, null, today, null)
        fun check(purchase: Batch, vararg moves: ChangeBody) {
            val initial = listOf(
                ChangeBody.StorageAreaSaved("pantry", "Pantry", StorageKind.PANTRY),
                ChangeBody.StorageAreaSaved("cooler", "Cooler", StorageKind.FRIDGE),
                ChangeBody.ProductSaved(beef), ChangeBody.BatchAdded(purchase),
            )
            val log = (initial + moves)
                .mapIndexed { i, body -> Change("c$i", i.toLong(), "remote", body) }
            val state = Inventory.replay(log)
            assertTrue(state.rejected.isEmpty())
            val recent = AddAgain.recent(log, state, "local", emptyMap())
            val current = FoodStock.of(state, purchaseAreas = recent.purchaseAreas)
            val expected = purchase.storageAreaId
            val days = if (expected == "fridge") 1 else 90
            val receipt = review("GROUND BEEF 8.99", current = current).lines.single()
            assertTrue(receipt.selected)
            val forms = listOf(receipt.form) + listOf(true, false).map { scan ->
                AddFoodForm.again(beef, current.batches.values(beef.id, scan), "freezer", '.')
            }
            for (form in forms) {
                assertEquals(expected, form.storageAreaId)
                assertEquals(today.plusDays(days), form.estimate(areas, foods, today)?.date)
            }
            val override = review("GROUND BEEF 8.99", openArea = "freezer", current = current)
            assertEquals("freezer", override.lines.single().form.storageAreaId)
        }
        val freeze = ChangeBody.BatchFrozen(fresh.id, "freezer", today)
        val thaw = ChangeBody.BatchThawed(fresh.id, "fridge", today)
        check(fresh, freeze)
        check(fresh, freezeEdit)
        check(fresh, freeze, freezeEdit.copy(quantity = 2000))
        check(fresh, freeze, thaw)
        val move = freezeEdit.copy(storageAreaId = "pantry", thawedDate = today)
        check(fresh, freeze, thaw, move)
        check(fresh, freeze, thaw.copy(storageAreaId = "pantry"), move.copy(storageAreaId = "cooler"))
        check(fresh.copy(storageAreaId = "freezer"), thaw)
        check(fresh.copy(storageAreaId = "freezer"), freezeEdit.copy(storageAreaId = "fridge", thawedDate = today))
    }

    @Test
    fun duplicateLinesKeepTheirOwnAmountDateAndLocationAndSurviveAFailedWrite() = runBlocking {
        val initial = review(
            "PURCHASE DATE 2026/10/01", "BUTTER 4.89", "BUTTER 4.89", "KALE 2.99", "VISA DEBIT 12.77",
            "**** 0123", "LOYALTY 101010", "BUTTER COUPON 1.00-",
        )
        assertEquals(3, initial.lines.size)
        val first = initial.lines.first().form
        assertEquals("freezer", first.storageAreaId)
        assertEquals("1", first.quantity)
        assertEquals(ExpiryInput.Suggested, first.expiry)
        assertNull(first.dateType)
        val printed = today.plusDays(7)!!
        val edit = first.withArea("fridge").withExpiry(ExpiryInput.Printed(printed)).copy(quantity = "2", dateType = DateType.BEST_BEFORE)
        val review = initial.edit(1, edit).select(2, false)
        assertSame(initial.lines.first(), review.lines.first())
        assertEquals(2, review.selectedCount)
        val planned = plan(review)
        assertTrue(planned.undoable)
        assertEquals(NoticeMessage.ReceiptAdded(2), planned.message)
        val file = File(folder.root, "changes.jsonl")
        var transactions = 0
        val store = ChangeLogStore(file, prepare = { transactions++ })
        store.replace(changes)
        val blocked = folder.newFolder("changes.jsonl.new")
        val marker = File(blocked, "busy").apply { writeText("busy") }
        val firstTry = NewChanges.stamp(planned.bodies, changes, 10, "phone", ::id)
        assertThrows(IOException::class.java) { runBlocking { store.appendIfUnchanged(changes, firstTry) } }
        assertEquals(changes, store.read())
        assertEquals(edit, review.lines[1].form)
        assertTrue(marker.delete() && blocked.delete())

        val retry = NewChanges.stamp(plan(review).bodies, changes, 11, "phone", ::id)
        transactions = 0
        assertTrue(store.appendIfUnchanged(changes, retry))
        assertEquals(1, transactions)
        assertFalse(store.appendIfUnchanged(changes, retry))
        val saved = BackupLog.read(file)
        assertEquals(inventory.products, saved.inventory.products)
        assertEquals(original, saved.inventory.batch(original.id))
        val added = saved.inventory.batchIdsInAddOrder.drop(1).map { saved.inventory.batch(it)!! }
        assertEquals(2, added.size)
        assertNotEquals(added[0].id, added[1].id)
        val estimate = foods.estimate("fk-1", StorageKind.FREEZER, today)
        assertEquals(Batch(added[0].id, butter.id, 1000, "freezer", today, estimate), added[0])
        val expiry = ExpiryDate(printed, ExpirySource.PRINTED, DateType.BEST_BEFORE)
        assertEquals(Batch(added[1].id, butter.id, 2000, "fridge", today, expiry), added[1])
        assertEquals(listOf(butter), AddAgain.recent(saved.changes, saved.inventory).map { it.product })
        val log = file.readText()
        for (text in listOf("VISA", "**** 0123", "LOYALTY", "COUPON", "4.89", "2026/10/01", "Kale")) {
            assertFalse(log.contains(text, ignoreCase = true))
        }
        val undo = InventoryAction.Undo(retry.map { it.id })
        val undoPlan = InventoryActions.plan(undo, saved.inventory, today, foods, ::id) as Planned.Changes
        val undone = NewChanges.stamp(undoPlan.bodies, saved.changes, 20, "phone", ::id)
        assertTrue(store.appendIfUnchanged(saved.changes, undone))
        assertEquals(inventory, BackupLog.read(file).inventory)
    }

    @Test
    fun oneNewProductCanHaveManyIndependentBatchesAndASecondUnit() = runBlocking {
        val initial = review("APPLES 2.99", "APPLES 3.99", "APPLES", "0.835 kg @ 3.50/kg 2.92", "BASIL 2.50")
        assertEquals("0,835", initial.lines[2].form.quantity)
        val review = initial.edit(1, initial.lines[1].form.copy(quantity = "4", expiry = ExpiryInput.None))
        assertEquals(4, review.selectedCount)
        val added = NewChanges.stamp(plan(review).bodies, changes, 100, "phone", ::id)
        val saved = BackupLog.from(changes + added)
        val purchases = saved.inventory.batchIdsInAddOrder.drop(1).map { saved.inventory.batch(it)!! }
        assertEquals(listOf(1000L, 4000L, 835L, 1000L), purchases.map { it.quantity })
        assertEquals(purchases[0].productId, purchases[1].productId)
        assertNull(purchases[1].expiry)
        assertNotEquals(purchases[0].productId, purchases[2].productId)
        assertEquals(MeasureUnit.KG, saved.inventory.product(purchases[2].productId)?.unit)
        assertEquals(4, saved.inventory.products.map { it.name }.distinct().size)
        val undo = InventoryAction.Undo(added.map { it.id })
        val plan = InventoryActions.plan(undo, saved.inventory, today, foods, ::id) as Planned.Changes
        val undone = NewChanges.stamp(plan.bodies, saved.changes, 110, "phone", ::id)
        assertEquals(inventory, BackupLog.from(saved.changes + undone).inventory)
    }

    @Test
    fun explicitStorageWinsAndUnknownOrConflictingLinesNeedReview() {
        val grams = Product("g", "Plums", Category.PRODUCE, MeasureUnit.G, null, null)
        val duplicate = butter.copy(id = "second", barcode = null)
        val current = Inventory.replay(changes + listOf(
            Change("grams", 3, "phone", ChangeBody.ProductSaved(grams)),
            Change("other", 4, "phone", ChangeBody.ProductSaved(duplicate)),
        ))
        val indexed = FoodStock.of(current)
        val draft = review(
            "BUTTER 4.89", "PLUMS 1.99", "PLUMS", "0.635 kg @ 4.50/kg 2.86", "XRG BRD  5.79", "PEARS", "1.23 lb @ 2.99/lb",
            openArea = "fridge", current = indexed,
        )
        assertEquals(listOf(ReceiptCheck.DUPLICATE, ReceiptCheck.AMOUNT, null, ReceiptCheck.NAME, ReceiptCheck.AMOUNT), draft.lines.map { it.check })
        assertEquals(listOf(false, false, true, false, false), draft.lines.map { it.selected })
        assertSame(draft, draft.select(0, true))
        assertSame(draft, draft.select(1, true))
        assertEquals(2, draft.select(3, true).selectedCount)
        val result = AddReceipt(draft, indexed.products, areas, today).plan(current, foods, today, ::id) as Planned.Changes
        val batch = (result.bodies.single() as ChangeBody.BatchAdded).batch
        assertEquals(Batch(batch.id, grams.id, 635000, "fridge", today, null), batch)
        assertEquals("fridge", review("BUTTER   5.00", openArea = "fridge").lines.single().form.storageAreaId)
    }

    @Test
    fun damagedOrUnsupportedAmountsStayEmptyUntilCorrected() {
        val draft = review("PEARS", "2.57", "0.643 kg @ 3.99/kg", "PEARS 1.50", "0.5 lb @ 3.00/lb", "PEARS 2 FOR 1.50 1.50")
        assertEquals(3, draft.lines.size)
        for ((index, line) in draft.lines.withIndex()) {
            assertEquals(ReceiptCheck.AMOUNT, line.check)
            assertEquals("", line.form.quantity)
            assertSame(draft, draft.select(index, true))
        }
        val corrected = draft.lines.first().form.copy(quantity = "0,643", unit = MeasureUnit.KG)
        val saved = plan(draft.edit(0, corrected))
        assertEquals(643L, (saved.bodies.last() as ChangeBody.BatchAdded).batch.quantity)
    }

    @Test
    fun changedProductsAndInvalidOrEmptySelectionsCannotWritePartOfAReceipt() {
        val draft = review("BUTTER 4.89", "BREAD 4.29")
        fun action(review: ReceiptReview) = AddReceipt(review, stock.products, areas, today)
        val changed = inventory.copy(products = listOf(butter.copy(unit = MeasureUnit.KG)))
        assertEquals(Planned.StockChanged, action(draft).plan(changed, foods, today, ::id))
        assertEquals(Planned.StockChanged, action(draft).plan(inventory, foods, today.plusDays(1)!!, ::id))
        val form = draft.lines[1].form
        for (invalid in listOf(form.copy(quantity = "0"), form.copy(name = "VISA **** 1234"), form.copy(name = "Total 2.99"))) {
            assertEquals(Planned.StockChanged, action(draft.edit(1, invalid)).plan(inventory, foods, today, ::id))
        }
        val empty = draft.select(0, false).select(1, false)
        assertTrue(action(empty).plan(inventory, foods, today, ::id) is Planned.Refused)
    }
}
