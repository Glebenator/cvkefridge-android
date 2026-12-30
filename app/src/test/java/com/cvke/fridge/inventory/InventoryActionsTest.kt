package com.cvke.fridge.inventory

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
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
import com.cvke.fridge.core.StorageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The changes of each action, and their result in the replay of the core. */
class InventoryActionsTest {
    private val today = date("2026-11-12")

    private fun date(text: String) = checkNotNull(CalendarDate.parse(text))

    private fun batch(id: String, product: String, quantity: Long, area: String, expires: String?) =
        ChangeBody.BatchAdded(Batch(id, product, quantity, area, date("2026-11-01"), expires?.let { ExpiryDate(date(it), ExpirySource.PRINTED) }))

    private val log = listOf(
        ChangeBody.StorageAreaSaved("pantry", "Pantry", StorageKind.PANTRY),
        ChangeBody.ProductSaved(Product("milk", "Milk", Category.DAIRY, MeasureUnit.L, null, null)),
        ChangeBody.ProductSaved(Product("rice", "Rice", Category.OTHER, MeasureUnit.KG, null, null)),
        batch("m-new", "milk", 2_000, "fridge", "2026-11-20"),
        batch("m-old", "milk", 1_000, "fridge", "2026-11-13"),
        batch("m-frozen", "milk", 1_000, "freezer", "2027-01-01"),
        batch("r1", "rice", 1_000, "pantry", null),
    ).mapIndexed { index, body -> Change("c$index", index.toLong(), "test", body) }
    private val inventory = Inventory.replay(log)

    /** A table with no foods: no batch has opened days, so the good-until date is the expiry date. */
    private val foods = FoodTable(emptyList())

    private var count = 0
    private val newId: () -> String = { "new-${count++}" }

    /** The changes of the action, and the inventory after them. A change that the core rejects fails the test. */
    private fun apply(action: InventoryAction, from: List<Change> = log, table: FoodTable = foods): Pair<Planned.Changes, List<Change>> {
        val before = Inventory.replay(from)
        val planned = InventoryActions.plan(action, before, today, table, newId) as Planned.Changes
        val changes = from + NewChanges.stamp(planned.bodies, from, 1_000, "phone", newId)
        assertNull(NewChanges.rejection(before, Inventory.replay(changes)))
        return planned to changes
    }

    private fun quantities(changes: List<Change>) = Inventory.replay(changes).batches.associate { it.id to it.quantity }

    @Test
    fun aLaterExpiryDateChangesOnlyTheExpiryDateAndCanBeUndone() {
        val (planned, changes) = apply(InventoryAction.MoveExpiry("m-old", date("2026-11-20")))
        assertEquals(NoticeMessage.ExpiryMoved("Milk", date("2026-11-20")), planned.message)
        assertTrue(planned.undoable)
        val moved = Inventory.replay(changes).batches.single { it.id == "m-old" }
        assertEquals(ExpiryDate(date("2026-11-20"), ExpirySource.CHOSEN), moved.expiry)
        assertEquals(1_000L, moved.quantity)
        assertEquals("fridge", moved.storageAreaId)
        assertEquals(date("2026-11-01"), moved.dateAdded)

        val ids = changes.takeLast(planned.bodies.size).map { it.id }
        val (_, undone) = apply(InventoryAction.Undo(ids), changes)
        assertEquals(date("2026-11-13"), Inventory.replay(undone).batches.single { it.id == "m-old" }.expiry?.date)
    }

    @Test
    fun aLaterExpiryDateKeepsTheOpenedDateAndHasNoDateType() {
        val opened = log + Change("c-open", 100, "test", ChangeBody.BatchOpened("m-old", date("2026-11-10")))
        val (_, changes) = apply(InventoryAction.MoveExpiry("m-old", date("2026-11-20")), opened)
        val moved = Inventory.replay(changes).batches.single { it.id == "m-old" }
        assertEquals(date("2026-11-10"), moved.openedDate)
        assertNull(moved.dateType)
    }

    @Test
    fun aLaterExpiryDateOfABatchThatIsNotThereIsRefused() {
        val planned = InventoryActions.plan(InventoryAction.MoveExpiry("none", today), inventory, today, foods, newId)
        assertEquals(Planned.Refused(RejectionReason.UNKNOWN_BATCH), planned)
    }

    @Test
    fun aNewFoodIsAProductAndABatchThatIsAddedToday() {
        val action = InventoryAction.AddFood(null, "Butter", Category.DAIRY, MeasureUnit.G, "fk-1", 250_000, "fridge", null)
        val (planned, changes) = apply(action)
        assertEquals(2, planned.bodies.size)
        assertEquals(NoticeMessage.Added("Butter"), planned.message)
        val after = Inventory.replay(changes)
        val product = after.products.single { it.name == "Butter" }
        assertEquals(Batch("new-1", product.id, 250_000, "fridge", today, null), after.batches.single { it.productId == product.id })

        // A batch for a product in the inventory does not save the product again.
        val (again, _) = apply(action.copy(productId = "milk", name = "Milk"))
        assertEquals(1, again.bodies.size)
    }

    @Test
    fun aNoteOfTheAddFormGoesOnTheProductAndAnEmptyNoteKeepsTheNote() {
        val action = InventoryAction.AddFood(null, "Jam", Category.CONDIMENT, null, null, 1_000, "fridge", null, note = "For the cake")
        val (_, changes) = apply(action)
        val jam = Inventory.replay(changes).products.single { it.name == "Jam" }
        assertEquals("For the cake", jam.note)

        // A batch with no note keeps the note of the product, and saves the product not again.
        val (same, _) = apply(action.copy(productId = jam.id, note = null), changes)
        assertEquals(1, same.bodies.size)
        // A batch with the same note also does not save the product again.
        val (unchanged, _) = apply(action.copy(productId = jam.id), changes)
        assertEquals(1, unchanged.bodies.size)

        // A batch with another note replaces the note, and the undo of the add brings the first note back.
        val (other, replaced) = apply(action.copy(productId = jam.id, note = "Opened"), changes)
        assertEquals(2, other.bodies.size)
        assertEquals("Opened", Inventory.replay(replaced).products.single { it.id == jam.id }.note)
        val (_, undone) = apply(InventoryAction.Undo(replaced.drop(changes.size).map { it.id }), replaced)
        assertEquals("For the cake", Inventory.replay(undone).products.single { it.id == jam.id }.note)
    }

    @Test
    fun theStorageTextOfAScanGoesOnTheProductAndABatchWithNoStorageTextKeepsIt() {
        val action = InventoryAction.AddFood(null, "Pizza", Category.OTHER, null, null, 1_000, "freezer", null, storageText = "Store at -18°C.")
        val (_, changes) = apply(action)
        val pizza = Inventory.replay(changes).products.single { it.name == "Pizza" }
        assertEquals("Store at -18°C.", pizza.storageText)

        // A batch that the person adds by hand has no storage text. The product keeps its text, and is not saved again.
        val (same, _) = apply(action.copy(productId = pizza.id, storageText = null), changes)
        assertEquals(1, same.bodies.size)

        // A later scan with another text replaces the text. A product with no text gets the text of a scan.
        val (_, replaced) = apply(action.copy(productId = pizza.id, storageText = "Bei -18 °C lagern."), changes)
        assertEquals("Bei -18 °C lagern.", Inventory.replay(replaced).products.single { it.id == pizza.id }.storageText)
        val (_, milk) = apply(InventoryAction.AddFood("milk", "Milk", Category.DAIRY, MeasureUnit.L, null, 1_000, "fridge", null, storageText = "Keep at max. 7°C."))
        assertEquals("Keep at max. 7°C.", Inventory.replay(milk).products.single { it.id == "milk" }.storageText)

        // An edit of the product keeps the storage text.
        val edited = ProductForm.of(pizza).copy(name = "Frozen pizza").action(pizza, Inventory.replay(changes).products, FoodTable(emptyList()))
        assertEquals("Store at -18°C.", (edited as InventoryAction.SaveProduct).product.storageText)
    }

    @Test
    fun aScannedBarcodeGoesOnTheProductWhenNoOtherProductHasIt() {
        val scanned = InventoryAction.AddFood(null, "Nutella", Category.CONDIMENT, MeasureUnit.G, null, 400_000, "pantry", null, "3017620422003")
        val (_, changes) = apply(scanned)
        assertEquals("3017620422003", Inventory.replay(changes).products.single { it.name == "Nutella" }.barcode)

        // Another product has the barcode. The new product does not get it, so a scan still finds the first product.
        val (_, twice) = apply(scanned.copy(name = "Hazelnut spread"), changes)
        assertNull(Inventory.replay(twice).products.single { it.name == "Hazelnut spread" }.barcode)
    }

    @Test
    fun aProductInTheInventoryWithNoBarcodeGetsTheScannedBarcode() {
        val batch = InventoryAction.AddFood("milk", "Milk", Category.DAIRY, MeasureUnit.L, null, 1_000, "fridge", null, "5449000000996")
        val (planned, changes) = apply(batch)
        assertEquals(2, planned.bodies.size)
        assertEquals("5449000000996", Inventory.replay(changes).products.single { it.id == "milk" }.barcode)

        // A product keeps the barcode that it has.
        val (other, _) = apply(batch.copy(barcode = "3017620422003"), changes)
        assertEquals(1, other.bodies.size)

        // The undo of the add also removes the barcode.
        val (_, undone) = apply(InventoryAction.Undo(changes.drop(log.size).map { it.id }), changes)
        assertNull(Inventory.replay(undone).products.single { it.id == "milk" }.barcode)
    }

    @Test
    fun aUseTakesFromTheOldestBatchFirst() {
        val fridge = listOf("m-new", "m-old")
        val (planned, changes) = apply(InventoryAction.Take("milk", fridge, 1_500, Outcome.USED))
        assertEquals(mapOf("m-old" to 0L, "m-new" to 1_500L, "m-frozen" to 1_000L, "r1" to 1_000L), quantities(changes))
        assertEquals(NoticeMessage.Taken("Milk", 1_500, MeasureUnit.L, Outcome.USED), planned.message)
        assertEquals(listOf(Outcome.USED, Outcome.USED), Inventory.replay(changes).history.map { it.outcome })

        // The undo of the action undoes each of its changes.
        val added = changes.drop(log.size).map { it.id }
        val (_, undone) = apply(InventoryAction.Undo(added), changes)
        assertEquals(quantities(log), quantities(undone))
        assertEquals(emptyList<Any>(), Inventory.replay(undone).history)
    }

    @Test
    fun aUseTakesFromTheBatchWithTheEarliestGoodUntilDateFirst() {
        // Ham keeps 3 days in the fridge after its package is opened, so the opened pack is good until 2026-11-14.
        val ham = Food("f-ham", "Ham", null, Category.MEAT, emptyList(), mapOf(StorageKind.FRIDGE to 14), openedDays = mapOf(StorageKind.FRIDGE to 3))
        val hams = log + listOf(
            ChangeBody.ProductSaved(Product("ham", "Ham", Category.MEAT, MeasureUnit.PACK, null, "f-ham")),
            batch("h-closed", "ham", 1_000, "fridge", "2026-11-15"),
            batch("h-opened", "ham", 1_000, "fridge", "2026-11-30"),
            ChangeBody.BatchOpened("h-opened", date("2026-11-11")),
        ).mapIndexed { index, body -> Change("h$index", 100L + index, "test", body) }
        val (_, changes) = apply(InventoryAction.Take("ham", listOf("h-closed", "h-opened"), 1_000, Outcome.USED), hams, FoodTable(listOf(ham)))
        assertEquals(0L, quantities(changes)["h-opened"])
        assertEquals(1_000L, quantities(changes)["h-closed"])
    }

    @Test
    fun aThrowAwayOfOneBatchDoesNotTakeFromTheOthers() {
        val (planned, changes) = apply(InventoryAction.Take("milk", listOf("m-new"), 2_000, Outcome.THROWN_AWAY))
        assertEquals(0L, quantities(changes)["m-new"])
        assertEquals(1_000L, quantities(changes)["m-old"])
        assertEquals(Outcome.THROWN_AWAY, Inventory.replay(changes).history.single().outcome)
        assertTrue(planned.undoable)
    }

    @Test
    fun theCoreGivesTheReasonWhenABatchHasNothingToTake() {
        val (_, ended) = apply(InventoryAction.Take("rice", listOf("r1"), 1_000, Outcome.USED))
        val before = Inventory.replay(ended)
        val planned = InventoryActions.plan(InventoryAction.Take("rice", listOf("r1"), 1_000, Outcome.USED), before, today, foods, newId) as Planned.Changes
        val after = Inventory.replay(ended + NewChanges.stamp(planned.bodies, ended, 2_000, "phone", newId))
        assertEquals(RejectionReason.BATCH_ENDED, NewChanges.rejection(before, after))
        assertEquals(
            Planned.Refused(RejectionReason.UNKNOWN_BATCH),
            InventoryActions.plan(InventoryAction.Take("rice", emptyList(), 1_000, Outcome.USED), inventory, today, foods, newId),
        )
    }

    @Test
    fun aDeleteOfSomeBatchesKeepsTheProductAndADeleteOfAllBatchesDeletesIt() {
        val (some, afterSome) = apply(InventoryAction.DeleteBatches("milk", listOf("m-new", "m-old")))
        assertEquals(NoticeMessage.BatchDeleted("Milk", 2), some.message)
        assertEquals(setOf("m-frozen", "r1"), quantities(afterSome).keys)
        assertTrue(Inventory.replay(afterSome).products.any { it.id == "milk" })

        val (all, afterAll) = apply(InventoryAction.DeleteBatches("rice", listOf("r1")))
        assertEquals(listOf(ChangeBody.ProductDeleted("rice")), all.bodies)
        assertEquals(NoticeMessage.FoodDeleted("Rice"), all.message)
        assertEquals(listOf("milk"), Inventory.replay(afterAll).products.map { it.id })
    }

    @Test
    fun aStorageAreaWithFoodCannotBeDeleted() {
        val planned = InventoryActions.plan(InventoryAction.DeleteStorageArea("pantry"), inventory, today, foods, newId) as Planned.Changes
        val after = Inventory.replay(log + NewChanges.stamp(planned.bodies, log, 1_000, "phone", newId))
        assertEquals(RejectionReason.STORAGE_AREA_IN_USE, NewChanges.rejection(inventory, after))

        // After the food is used, the delete applies, and the person can undo it.
        val (_, used) = apply(InventoryAction.Take("rice", listOf("r1"), 1_000, Outcome.USED))
        val (deleted, changes) = apply(InventoryAction.DeleteStorageArea("pantry"), used)
        assertEquals(NoticeMessage.StorageAreaDeleted("Pantry"), deleted.message)
        assertEquals(listOf("freezer", "fridge"), Inventory.replay(changes).storageAreas.map { it.id })
    }

    @Test
    fun aNewStorageAreaGetsARandomIdentifierAndAnEditKeepsIt() {
        val (_, added) = apply(InventoryAction.SaveStorageArea(null, "Cellar", StorageKind.PANTRY))
        assertEquals("Cellar", Inventory.replay(added).storageAreas.single { it.id == "new-0" }.name)
        val (_, renamed) = apply(InventoryAction.SaveStorageArea("pantry", "Larder", StorageKind.FRIDGE), added)
        val pantry = Inventory.replay(renamed).storageAreas.single { it.id == "pantry" }
        assertEquals("Larder" to StorageKind.FRIDGE, pantry.name to pantry.kind)
    }

    @Test
    fun aBatchIsRecordedAsOpenedTodayAndUndoRemovesTheOpenedDate() {
        val (planned, changes) = apply(InventoryAction.OpenBatch("m-old"))
        assertEquals(listOf(ChangeBody.BatchOpened("m-old", today)), planned.bodies)
        assertEquals(NoticeMessage.Opened("Milk"), planned.message)
        assertTrue(planned.undoable)
        val opened = Inventory.replay(changes).batches.single { it.id == "m-old" }
        assertEquals(today, opened.openedDate)
        // The change has no other effect on the batch.
        assertEquals(inventory.batches.single { it.id == "m-old" }, opened.copy(openedDate = null))

        val ids = changes.takeLast(planned.bodies.size).map { it.id }
        val (_, undone) = apply(InventoryAction.Undo(ids), changes)
        assertNull(Inventory.replay(undone).batches.single { it.id == "m-old" }.openedDate)
    }

    @Test
    fun aBatchThatIsNotThereOrHasEndedIsNotRecordedAsOpened() {
        fun rejection(action: InventoryAction, from: List<Change>): RejectionReason? {
            val before = Inventory.replay(from)
            val planned = InventoryActions.plan(action, before, today, foods, newId) as Planned.Changes
            return NewChanges.rejection(before, Inventory.replay(from + NewChanges.stamp(planned.bodies, from, 1_000, "phone", newId)))
        }
        assertEquals(RejectionReason.UNKNOWN_BATCH, rejection(InventoryAction.OpenBatch("gone"), log))
        val (_, ended) = apply(InventoryAction.Take("milk", listOf("m-old"), 1_000, Outcome.USED))
        assertEquals(RejectionReason.BATCH_ENDED, rejection(InventoryAction.OpenBatch("m-old"), ended))
    }

    @Test
    fun aUseOfAPartCanRecordTheRestAsOpenedInTheSameAction() {
        // 1.5 l: all of the oldest batch, and a part of the next batch. Only the batch that keeps a part is opened.
        val (planned, changes) = apply(InventoryAction.Take("milk", listOf("m-new", "m-old"), 1_500, Outcome.USED, openRest = true))
        assertEquals(
            listOf(ChangeBody.BatchUsed("m-old", 1_000, today), ChangeBody.BatchUsed("m-new", 500, today), ChangeBody.BatchOpened("m-new", today)),
            planned.bodies,
        )
        val after = Inventory.replay(changes)
        assertEquals(today, after.batches.single { it.id == "m-new" }.openedDate)
        assertNull(after.batches.single { it.id == "m-old" }.openedDate)
        // "Undo" of the message undoes the use and the opened date.
        val ids = changes.takeLast(planned.bodies.size).map { it.id }
        val (_, undone) = apply(InventoryAction.Undo(ids), changes)
        assertEquals(inventory.batches, Inventory.replay(undone).batches)

        // With no rest, there is nothing to open. Without the selection, the action only takes.
        val (all, _) = apply(InventoryAction.Take("milk", listOf("m-old"), 1_000, Outcome.USED, openRest = true))
        assertEquals(listOf(ChangeBody.BatchUsed("m-old", 1_000, today)), all.bodies)
        val (plain, _) = apply(InventoryAction.Take("milk", listOf("m-new"), 500, Outcome.USED))
        assertEquals(listOf(ChangeBody.BatchUsed("m-new", 500, today)), plain.bodies)
        // A batch that has an opened date keeps it.
        val opened = log + Change("c-open", 100, "test", ChangeBody.BatchOpened("m-new", date("2026-11-05")))
        val (kept, _) = apply(InventoryAction.Take("milk", listOf("m-new"), 500, Outcome.USED, openRest = true), opened)
        assertEquals(listOf(ChangeBody.BatchUsed("m-new", 500, today)), kept.bodies)
    }

    @Test
    fun theDialogOffersTheOpenedDateOnlyForAUseThatLeavesAPartOfABatchThatIsNotOpened() {
        val both = TakeRequest("milk", listOf("m-new", "m-old"), Outcome.USED)
        assertTrue(both.leavesUnopenedRest(inventory, foods, 500))
        assertTrue(both.leavesUnopenedRest(inventory, foods, 1_500))
        // All of the oldest batch, or all of the two batches: no batch keeps a part.
        assertFalse(both.leavesUnopenedRest(inventory, foods, 1_000))
        assertFalse(both.leavesUnopenedRest(inventory, foods, 3_000))
        // A throw away has no offer.
        assertFalse(both.copy(outcome = Outcome.THROWN_AWAY).leavesUnopenedRest(inventory, foods, 500))
        // The batch with the rest is opened already.
        val opened = Inventory.replay(log + Change("c-open", 100, "test", ChangeBody.BatchOpened("m-old", date("2026-11-05"))))
        assertFalse(both.leavesUnopenedRest(opened, foods, 500))
        assertTrue(both.leavesUnopenedRest(opened, foods, 1_500))
    }

    @Test
    fun theSourceOfATakeStartsWithTheOldestBatch() {
        val source = checkNotNull(TakeSource.of(inventory, TakeRequest("milk", listOf("m-new", "m-old"), Outcome.USED), foods))
        assertEquals(TakeSource("Milk", MeasureUnit.L, firstQuantity = 1_000, available = 3_000), source)
        assertEquals(TakeCheck.Quantity(3_000), source.check("3"))
        assertEquals(TakeCheck.TooMuch, source.check("3.001"))
        assertEquals(TakeCheck.Problem(TypedQuantity.Error.NOT_POSITIVE), source.check("0"))
        assertNull(TakeSource.of(inventory, TakeRequest("milk", listOf("gone"), Outcome.USED), foods))
    }

    @Test
    fun theAvailableQuantityOfVeryLargeBatchesStopsAtTheLargestNumber() {
        // Only damaged or unusual stored data has such quantities: the form limit is 99999.999.
        val added = listOf(batch("m-max", "milk", Long.MAX_VALUE, "fridge", null), batch("m-one", "milk", 1, "fridge", null))
        val large = log + added.mapIndexed { index, body -> Change("large$index", 100L + index, "test", body) }
        val source = checkNotNull(TakeSource.of(Inventory.replay(large), TakeRequest("milk", listOf("m-max", "m-one"), Outcome.USED), foods))
        assertEquals(Long.MAX_VALUE, source.available)
        assertEquals(TakeCheck.Quantity(1), source.check(".001"))
        assertEquals(Long.MAX_VALUE, Quantities.total(listOf(Long.MAX_VALUE, Long.MAX_VALUE, 1)))
    }

    @Test
    fun oneItemLeftNeedsNoDialogForAQuantity() {
        fun source(unit: MeasureUnit?, available: Long) = TakeSource("Egg", unit, available, available)
        assertTrue(source(null, 1_000).oneLeft)
        assertTrue(source(MeasureUnit.PCS, 1_000).oneLeft)
        assertTrue(source(MeasureUnit.BOTTLE, 1_000).oneLeft)
        assertFalse(source(MeasureUnit.PCS, 2_000).oneLeft)
        assertFalse(source(MeasureUnit.PCS, 500).oneLeft)
        assertFalse(source(MeasureUnit.KG, 1_000).oneLeft)
        assertFalse(source(MeasureUnit.L, 1_000).oneLeft)

        val eggs = Inventory.replay(
            listOf(
                ChangeBody.ProductSaved(Product("egg", "Egg", Category.OTHER, MeasureUnit.PCS, null, null)),
                batch("e1", "egg", 1_000, "fridge", null),
            ).mapIndexed { index, body -> Change("e$index", index.toLong(), "test", body) },
        )
        assertEquals(
            InventoryAction.Take("egg", listOf("e1"), 1_000, Outcome.THROWN_AWAY),
            TakeRequest("egg", listOf("e1"), Outcome.THROWN_AWAY).withoutDialog(eggs, foods),
        )
        // One litre of milk can be divided, and three litres are more than one item.
        assertNull(TakeRequest("milk", listOf("m-old"), Outcome.USED).withoutDialog(inventory, foods))
        assertNull(TakeRequest("milk", listOf("m-new", "m-old"), Outcome.USED).withoutDialog(inventory, foods))
    }

    @Test
    fun aBatchMovesToTheFreezerTodayAndUndoMovesItBack() {
        val (planned, changes) = apply(InventoryAction.FreezeBatch("m-old", "freezer"))
        assertEquals(listOf(ChangeBody.BatchFrozen("m-old", "freezer", today)), planned.bodies)
        assertEquals(NoticeMessage.Moved("Milk", "Freezer"), planned.message)
        assertTrue(planned.undoable)
        val frozen = Inventory.replay(changes).batches.single { it.id == "m-old" }
        assertEquals("freezer", frozen.storageAreaId)
        assertEquals(today, frozen.frozenDate)
        // The change has no other effect on the batch.
        assertEquals(inventory.batches.single { it.id == "m-old" }, frozen.copy(storageAreaId = "fridge", frozenDate = null))

        val ids = changes.takeLast(planned.bodies.size).map { it.id }
        val (_, undone) = apply(InventoryAction.Undo(ids), changes)
        assertEquals(inventory.batches.single { it.id == "m-old" }, Inventory.replay(undone).batches.single { it.id == "m-old" })
    }

    @Test
    fun aBatchDoesNotMoveToAFreezerWhenTheFreezeCheckDoesNotPermitIt() {
        fun plan(action: InventoryAction, from: List<Change> = log) = InventoryActions.plan(action, Inventory.replay(from), today, foods, newId)
        // A batch on its date can go into the freezer. One day after the date it cannot.
        val dated = log + listOf(
            Change("c-today", 100, "test", batch("m-today", "milk", 1_000, "fridge", "2026-11-12")),
            Change("c-late", 101, "test", batch("m-late", "milk", 1_000, "fridge", "2026-11-11")),
        )
        assertTrue(plan(InventoryAction.FreezeBatch("m-today", "freezer"), dated) is Planned.Changes)
        assertEquals(Planned.FreezeRefused, plan(InventoryAction.FreezeBatch("m-late", "freezer"), dated))
        // A batch that is in a freezer, and a storage area that is not a freezer.
        assertEquals(Planned.FreezeRefused, plan(InventoryAction.FreezeBatch("m-frozen", "freezer")))
        assertEquals(Planned.FreezeRefused, plan(InventoryAction.FreezeBatch("m-old", "pantry")))
        assertEquals(Planned.Refused(RejectionReason.UNKNOWN_BATCH), plan(InventoryAction.FreezeBatch("gone", "freezer")))
        assertEquals(Planned.Refused(RejectionReason.UNKNOWN_STORAGE_AREA), plan(InventoryAction.FreezeBatch("m-old", "gone")))
    }

    @Test
    fun aBatchMovesOutOfTheFreezerTodayAndIsThenGoodForOneDay() {
        val (planned, changes) = apply(InventoryAction.ThawBatch("m-frozen", "fridge"))
        assertEquals(listOf(ChangeBody.BatchThawed("m-frozen", "fridge", today)), planned.bodies)
        assertEquals(NoticeMessage.Moved("Milk", "Fridge"), planned.message)
        assertTrue(planned.undoable)
        val after = Inventory.replay(changes)
        val thawed = after.batches.single { it.id == "m-frozen" }
        assertEquals("fridge", thawed.storageAreaId)
        assertEquals(today, thawed.thawedDate)
        // The printed date of 2027 has no effect.
        assertEquals(GoodUntil(date("2026-11-13"), GoodUntilSource.THAWED), after.goodUntilDates(foods).of(thawed))
        // Thawed food does not go into a freezer again.
        assertEquals(Planned.FreezeRefused, InventoryActions.plan(InventoryAction.FreezeBatch("m-frozen", "freezer"), after, today, foods, newId))
        // The edit of "Still good?" replaces all values of the batch. It has the thawed date of the batch.
        val (_, moved) = apply(InventoryAction.MoveExpiry("m-frozen", date("2027-02-01")), changes)
        assertEquals(today, Inventory.replay(moved).batches.single { it.id == "m-frozen" }.thawedDate)

        val ids = changes.takeLast(planned.bodies.size).map { it.id }
        val (_, undone) = apply(InventoryAction.Undo(ids), changes)
        assertEquals(inventory.batches.single { it.id == "m-frozen" }, Inventory.replay(undone).batches.single { it.id == "m-frozen" })
    }

    @Test
    fun aFrozenBatchGetsTheDateThatThePersonSelectedAndUndoBringsTheFrozenDateBack() {
        val (_, frozen) = apply(InventoryAction.FreezeBatch("m-old", "freezer"))
        // The table has no food for milk: the date is the frozen date plus the 30 default freezer days.
        val before = Inventory.replay(frozen)
        assertEquals(GoodUntil(date("2026-12-12"), GoodUntilSource.FROZEN), before.goodUntilDates(foods).of(before.batches.single { it.id == "m-old" }))

        val (planned, changes) = apply(InventoryAction.ChangeFrozenDate("m-old", date("2027-02-01")), frozen)
        assertEquals(NoticeMessage.ExpiryMoved("Milk", date("2027-02-01")), planned.message)
        assertTrue(planned.undoable)
        val after = Inventory.replay(changes)
        val changed = after.batches.single { it.id == "m-old" }
        // The batch stays in the freezer. Its date is the chosen date, and it has no frozen date.
        assertEquals("freezer", changed.storageAreaId)
        assertEquals(ExpiryDate(date("2027-02-01"), ExpirySource.CHOSEN), changed.expiry)
        assertNull(changed.frozenDate)
        assertEquals(GoodUntil(date("2027-02-01"), GoodUntilSource.CHOSEN), after.goodUntilDates(foods).of(changed))
        assertEquals(1_000L, changed.quantity)

        val ids = changes.takeLast(planned.bodies.size).map { it.id }
        val (_, undone) = apply(InventoryAction.Undo(ids), changes)
        assertEquals(before.batches.single { it.id == "m-old" }, Inventory.replay(undone).batches.single { it.id == "m-old" })
        val gone = InventoryActions.plan(InventoryAction.ChangeFrozenDate("gone", today), inventory, today, foods, newId)
        assertEquals(Planned.Refused(RejectionReason.UNKNOWN_BATCH), gone)
    }
}
