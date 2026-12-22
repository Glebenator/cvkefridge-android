// Check repeat purchase defaults and recent foods.
package com.cvke.fridge.inventory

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
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.lookup.ScanSource
import com.cvke.fridge.lookup.Scanned
import com.cvke.fridge.lookup.ScannedCode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddAgainTest {
    private val today = date("2026-11-12")

    private fun date(text: String) = checkNotNull(CalendarDate.parse(text))

    private fun product(id: String, name: String, unit: MeasureUnit?, foodId: String? = null) =
        ChangeBody.ProductSaved(Product(id, name, Category.DAIRY, unit, null, foodId))

    private fun batch(id: String, product: String, quantity: Long, area: String, added: String) =
        ChangeBody.BatchAdded(Batch(id, product, quantity, area, date(added), ExpiryDate(date(added), ExpirySource.PRINTED)))

    private val inventoryLog =
        listOf(
            ChangeBody.StorageAreaSaved("cellar", "Cellar", StorageKind.PANTRY),
            product("milk", "Milk", MeasureUnit.L, "f-milk"),
            product("jam", "Jam", null),
            product("soup", "Soup", MeasureUnit.ML),
            product("tea", "Tea", MeasureUnit.PACK),
            product("salt", "Salt", MeasureUnit.G),
            batch("m1", "milk", 1_000, "fridge", "2026-10-01"),
            batch("m2", "milk", 2_000, "fridge", "2026-10-10"),
            batch("m3", "milk", 1_000, "freezer", "2026-11-01"),
            batch("j1", "jam", 500, "cellar", "2026-10-20"),
            batch("s1", "soup", 1_000, "fridge", "2026-11-05"),
            batch("t1", "tea", 1_000, "cellar", "2026-10-01"),
            batch("t2", "tea", 2_000, "fridge", "2026-10-02"),
            ChangeBody.BatchUsed("m1", 400, date("2026-10-05")),
            ChangeBody.BatchThrownAway("m1", 600, date("2026-10-06")),
            ChangeBody.BatchUsed("m2", 2_000, date("2026-10-15")),
            ChangeBody.BatchThrownAway("j1", 500, date("2026-10-25")),
            ChangeBody.BatchUsed("t1", 1_000, date("2026-10-08")),
            ChangeBody.BatchUsed("t2", 2_000, date("2026-10-09")),
            ChangeBody.StorageAreaDeleted("cellar"),
            ChangeBody.BatchUsed("s1", 400, date("2026-11-06")),
            ChangeBody.BatchUsed("m3", 1_000, date("2026-11-03")),
        ).mapIndexed { index, body -> Change("c$index", index.toLong(), "test", body) }
    private val inventory = Inventory.replay(inventoryLog)

    private val foods = FoodTable(
        listOf(Food("f-milk", "Milk", null, Category.DAIRY, emptyList(), mapOf(StorageKind.FRIDGE to 7, StorageKind.FREEZER to 90), StorageKind.FRIDGE)),
    )

    @Test
    fun theNewestBatchGivesTheStorageAreaAndTheMostCommonQuantityWins() {
        assertEquals(AgainValues("freezer", 1_000), AddAgain.values(inventory, "milk"))
        assertEquals(AgainValues("fridge", 1_000), AddAgain.values(inventory, "soup"))
    }

    @Test
    fun withTheSameNumberOfBatchesTheNewerQuantityWins() {
        assertEquals(AgainValues("fridge", 2_000), AddAgain.values(inventory, "tea"))
        assertEquals(3_000L, AddAgain.usualQuantity(listOf(3_000, 1_000, 1_000, 3_000)))
    }

    @Test
    fun aCorrectedPurchaseLocationSurvivesFreezingAndUndoRestoresTheOriginalLocation() {
        val purchase = Batch("six", "milk", 6000, "fridge", today, null)
        val corrected = ChangeBody.BatchEdited("six", 6000, "cooler", today, null, null, null, null)
        val log = listOf(
            product("milk", "Milk", MeasureUnit.L, "f-milk"),
            ChangeBody.StorageAreaSaved("cooler", "Cooler", StorageKind.FRIDGE),
            ChangeBody.BatchAdded(purchase),
            corrected,
            ChangeBody.BatchFrozen("six", "freezer", today),
            corrected.copy(storageAreaId = "freezer", quantity = 5500, frozenDate = today),
        ).mapIndexed { i, body -> Change("c$i", i.toLong(), "phone", body) }
        fun last(changes: List<Change>) = AddAgain.lastAreaId(changes, Inventory.replay(changes), "phone", emptyMap())
        assertEquals("cooler", last(log.reversed()))
        assertEquals("fridge", last(log + Change("undo", 8, "phone", ChangeBody.ChangeUndone("c3"))))
    }

    @Test
    fun aBackdatedEntryDoesNotReplaceTheLatestPurchaseOnAScan() {
        val log = listOf(
            product("milk", "Milk", MeasureUnit.L),
            batch("first", "milk", 1_000, "freezer", "2026-11-01"),
            batch("latest", "milk", 6_000, "fridge", "2026-11-09"),
            batch("earlier", "milk", 1_000, "freezer", "2026-11-04"),
            ChangeBody.BatchUsed("latest", 5_000, today),
        ).mapIndexed { i, body -> Change("c$i", i.toLong(), "phone", body) }
        val batches = FoodStock.of(Inventory.replay(log), splitSources = BatchSplits.sources(log)).batches
        assertEquals(AgainValues("fridge", 1_000), batches.values("milk"))
        assertEquals(AgainValues("fridge", 6_000), batches.values("milk", forScan = true))
    }

    @Test
    fun aCorrectionAfterUseCanExceedTheFormLimitWithoutChangingThePurchaseTotal() {
        val log = listOf(
            product("milk", "Milk", MeasureUnit.L),
            batch("old", "milk", 6_489, "fridge", "2026-11-10"),
            ChangeBody.BatchUsed("old", 489, today),
        ).mapIndexed { i, body -> Change("c$i", i.toLong(), "phone", body) }
        val before = Inventory.replay(log)
        val product = before.products.single()
        val batch = before.batches.single()
        val form = BatchForm.of(batch, '.').copy(quantity = "99999.999")
        val edit = checkNotNull(form.action(batch, product, before.storageAreas, foods, today))
        val corrected = log + Change("correction", 3, "phone", edit.edit)
        val inventory = Inventory.replay(corrected)
        val stock = FoodStock.of(inventory, splitSources = BatchSplits.sources(corrected))
        assertEquals(99_999_999L, inventory.batches.single().quantity)
        val selected = AddFoodForm().selecting(Suggestion.OfProduct(product), foods, inventory.storageAreas)
        for (scan in listOf(false, true)) {
            val values = stock.batches.values(product.id, forScan = scan)
            assertEquals(100_000_488L, values.quantity)
            val repeat = AddFoodForm.again(product, values, "fridge", ',')
            for (draft in listOf(repeat, selected.again(values, ','))) {
                assertNull(draft.quantityError())
                assertEquals("1", draft.quantity)
                assertEquals(1_000L, draft.action(stock.products, inventory.storageAreas, foods, today)?.quantity)
            }
            assertEquals("2,5", selected.copy(quantity = "2,5", quantityEdited = true).again(values, ',').quantity)
        }
        assertEquals("99999,999", selected.again(AgainValues(null, 99_999_999), ',').quantity)
        assertEquals("0,001", selected.again(AgainValues(null, 1), ',').quantity)
        for (amount in listOf(null, 0L, -1L, Long.MAX_VALUE)) {
            assertEquals("1", selected.again(AgainValues(null, amount), ',').quantity)
        }
    }

    @Test
    fun aPurchaseOfSixStaysOnePurchaseAfterFreezingFourAndThawingOne() {
        val log = mutableListOf<Change>()
        var sequence = 0
        fun nextId() = "id-${sequence++}"
        fun apply(action: InventoryAction) {
            val plan = InventoryActions.plan(action, Inventory.replay(log), today, foods, ::nextId) as Planned.Changes
            log += NewChanges.stamp(plan.bodies, log, 1, "phone", ::nextId)
        }
        fun checkPurchase() {
            val inventory = Inventory.replay(log)
            assertTrue(inventory.rejected.isEmpty())
            val sources = BatchSplits.sources(log)
            val batches = FoodStock.of(inventory, splitSources = sources).batches
            assertEquals(AgainValues("fridge", 6_000), batches.values("milk"))
            assertEquals(AgainValues("fridge", 6_000), batches.values("milk", forScan = true))
            assertEquals("fridge", AddAgain.lastAreaId(log, inventory, "phone", sources))
            assertEquals(2L, AddAgain.recent(log, inventory, sources).single().at)
        }
        log += Change("product", 1, "phone", product("milk", "Milk", MeasureUnit.L, "f-milk"))
        log += Change("purchase", 2, "phone", batch("six", "milk", 6_000, "fridge", "2026-11-12"))
        val six = checkNotNull(Inventory.replay(log).batch("six"))
        apply(InventoryAction.SplitBatch(six, 4_000, StorageArea.freezer))
        checkPurchase()
        val four = Inventory.replay(log).batches.single { it.storageAreaId == "freezer" }
        apply(InventoryAction.SplitBatch(four, 1_000, StorageArea.fridge))
        val remaining = Inventory.replay(log).batches
        val one = remaining.single { it.thawedDate != null }
        assertEquals(mapOf(four.id to six.id, one.id to four.id), BatchSplits.sources(log))
        assertEquals(listOf(1_000L, 2_000L, 3_000L), remaining.map { it.quantity }.sorted())
        checkPurchase()
        apply(InventoryAction.AddFood("milk", "Milk", Category.DAIRY, MeasureUnit.L, "f-milk", 2_000, "freezer", null))
        val after = Inventory.replay(log)
        val sources = BatchSplits.sources(log)
        assertEquals(AgainValues("freezer", 2_000), AddAgain.Batches(after, sources).values("milk"))
        assertEquals("freezer", AddAgain.lastAreaId(log, after, "phone", sources))
        apply(InventoryAction.Undo(listOf(log.last().id)))
        checkPurchase()
    }

    @Test
    fun aStorageAreaThatIsNotThereAndAProductWithNoBatchGiveNoValue() {
        assertEquals(AgainValues(null, 500), AddAgain.values(inventory, "jam"))
        assertEquals(AgainValues(null, null), AddAgain.values(inventory, "salt"))
        assertEquals(null, AddAgain.usualQuantity(emptyList()))
    }

    @Test
    fun theRecentFoodsAreTheProductsThatWereAddedUsedOrThrownAwayLastFirst() {
        val recent = AddAgain.recent(inventoryLog, inventory)
        assertEquals(listOf("milk" to 21L, "soup" to 20L, "tea" to 18L, "jam" to 16L), recent.map { it.product.id to it.at })
        assertEquals(listOf("milk", "soup"), AddAgain.shown(recent, emptyMap(), limit = 2).map { it.id })
        assertTrue(AddAgain.inStock(inventory, "soup"))
        assertFalse(AddAgain.inStock(inventory, "milk"))
    }

    @Test
    fun aRemovedFoodComesBackAfterTheNextAddUseOrThrowAway() {
        val recent = AddAgain.recent(inventoryLog, inventory)
        val hidden = mapOf("soup" to 20L, "tea" to 17L)
        assertEquals(listOf("milk", "tea", "jam"), AddAgain.shown(recent, hidden).map { it.id })
    }

    @Test
    fun anAddThatWasUndoneDoesNotCount() {
        val log = listOf(
            product("jam", "Jam", null),
            batch("j1", "jam", 500, "fridge", "2026-11-01"),
            ChangeBody.ChangeUndone("c1"),
        ).mapIndexed { index, body -> Change("c$index", index.toLong(), "test", body) }
        assertEquals(emptyList<RecentFood>(), AddAgain.recent(log, Inventory.replay(log)))
    }

    @Test
    fun onlyAcceptedLocalPurchasesSetTheLastAreaWhileOtherPhonesStillUpdateRecentFoods() {
        val log = listOf(
            Change("p", 1, "phone", product("milk", "Milk", MeasureUnit.L)),
            Change("b", 2, "phone", batch("milk1", "milk", 1000, "fridge", today.text)),
            Change("c", 3, "phone", batch("milk2", "milk", 2000, "freezer", today.text)),
            Change("d", 4, "phone", ChangeBody.ChangeUndone("c")),
            Change("e", 5, "other", batch("milk3", "milk", 3000, "freezer", today.text)),
            Change("f", 6, "phone", batch("milk1", "milk", 4000, "freezer", today.text)),
        )
        val inventory = Inventory.replay(log)
        assertEquals("f", inventory.rejected.single().changeId)
        for (changes in listOf(log, log.reversed())) {
            val recent = AddAgain.recent(changes, inventory, "phone", BatchSplits.sources(changes))
            assertEquals("fridge", recent.lastAreaId)
            assertEquals(5L, recent.foods.single().at)
        }
    }

    @Test
    fun theFormOfAddAgainHasTheValuesAndAnEstimateFromToday() {
        val milk = inventory.products.single { it.id == "milk" }
        val form = AddFoodForm.again(milk, AddAgain.values(inventory, "milk"), startArea = "fridge", decimalSeparator = ',')
        assertEquals("Milk", form.name)
        assertEquals("freezer", form.storageAreaId)
        assertEquals("1", form.quantity)
        assertEquals(ExpiryInput.Suggested, form.expiry)

        val action = checkNotNull(form.action(inventory.products, inventory.storageAreas, foods, today))
        assertEquals("milk", action.productId)
        assertEquals(1_000L, action.quantity)
        assertEquals(ExpiryDate(date("2027-02-10"), ExpirySource.ESTIMATED), action.expiry)

        val jam = inventory.products.single { it.id == "jam" }
        val jamForm = AddFoodForm.again(jam, AgainValues(null, 1_500), startArea = "fridge", decimalSeparator = ',')
        assertEquals("fridge" to "1,5", jamForm.storageAreaId to jamForm.quantity)
        assertEquals(null, jamForm.action(inventory.products, inventory.storageAreas, foods, today)?.expiry)
    }

    @Test
    fun aRecentFoodThatThePersonSelectsGetsItsValues() {
        val form = AddFoodForm(storageAreaId = "fridge", quantity = "3", expiry = ExpiryInput.None)
            .withSuggestion(Suggestion.OfProduct(inventory.products.single { it.id == "milk" }), foods, inventory.storageAreas)
            .again(AddAgain.values(inventory, "milk"), '.')
        assertEquals(Triple("Milk", "freezer", "1"), Triple(form.name, form.storageAreaId, form.quantity))
        assertEquals(ExpiryInput.None, form.expiry)
    }

    @Test
    fun aRestoredRepeatKeepsTheSelectedProductEvenWhenNamesMatch() {
        val first = Product("a", "Milk", Category.DAIRY, MeasureUnit.L, null, "f-milk")
        val selected = first.copy(id = "b", barcode = "036000291452", note = "For coffee")
        val products = FoodSuggestions.Products(listOf(first, selected))
        val values = AgainValues("fridge", 1_500)
        val form = AddFoodForm.again(selected, values, "fridge", ',')
        val recent = AddFoodForm().selecting(Suggestion.OfProduct(selected), foods, inventory.storageAreas).again(values, ',')
        for (draft in listOf(form, recent)) {
            val restored = Json.decodeFromString<AddFoodForm>(Json.encodeToString(draft))
            assertEquals("1,5", restored.quantity)
            assertEquals("For coffee", restored.note)
            assertEquals(selected, restored.product(products))
            val action = checkNotNull(restored.action(products, inventory.storageAreas, foods, today))
            assertEquals(selected.id, action.productId)
            assertNull(restored.action(listOf(first), inventory.storageAreas, foods, today))
            assertNull(restored.action(listOf(first, selected.copy(name = "Cream")), inventory.storageAreas, foods, today))
            assertNull(restored.editingName("Tea").selectedProductId)
            assertEquals(AddFoodForm(), restored.next())
        }
    }

    @Test
    fun anExhaustedProductUsesOnlyTheNewPackageDateAndTheReviewedQuantityAndArea() {
        val product = Product("milk", "Milk", Category.DAIRY, MeasureUnit.L, "036000291452", "f-milk", "For coffee", "Keep cold")
        val old = Batch(
            "old", product.id, 1_500, "fridge", today.plusDays(-10)!!,
            ExpiryDate(today.plusDays(-2)!!, ExpirySource.PRINTED, DateType.USE_BY),
            openedDate = today.plusDays(-5), frozenDate = today.plusDays(-8), thawedDate = today.plusDays(-6),
        )
        val log = listOf(
            ChangeBody.ProductSaved(product), ChangeBody.BatchAdded(old), ChangeBody.BatchUsed(old.id, old.quantity, today),
        ).mapIndexed { i, body -> Change("c$i", i.toLong(), "phone", body) }
        val inventory = Inventory.replay(log)
        val stock = FoodStock.of(inventory, splitSources = BatchSplits.sources(log))
        assertFalse(product.id in stock.batches.active)
        val code = ScannedCode("0036000291452", today.plusDays(10), DateKind.BEST_BEFORE)
        val known = checkNotNull(stock.products.withBarcode(code.barcode))
        val scan = Scanned(code.barcode, ScanSource.IN_INVENTORY)
        val values = stock.batches.values(known.id, forScan = true)
        val repeat = AddFoodForm.again(known, values, "freezer", ',', scan.withDate(code))
        assertEquals("1,5", repeat.quantity)
        assertEquals("fridge", repeat.storageAreaId)
        val corrected = repeat.withArea("freezer").copy(quantity = "2,25", quantityEdited = true)
        val draft = Json.decodeFromString<AddFoodForm>(Json.encodeToString(corrected))
        fun added(form: AddFoodForm): Batch {
            val action = checkNotNull(form.action(stock.products, inventory.storageAreas, foods, today))
            val plan = InventoryActions.plan(action, inventory, today, foods) { "new" } as Planned.Changes
            return (plan.bodies.single() as ChangeBody.BatchAdded).batch
        }
        val printed = ExpiryDate(checkNotNull(code.date), ExpirySource.PRINTED, DateType.BEST_BEFORE)
        val expected = Batch("new", product.id, 2_250, "freezer", today, printed)
        assertEquals(expected, added(draft))
        assertEquals(expected.copy(expiry = null), added(draft.withExpiry(ExpiryInput.None)))
        assertEquals(expected.copy(expiry = foods.estimate("f-milk", StorageKind.FREEZER, today)), added(draft.withExpiry(ExpiryInput.Suggested)))
        for (source in listOf(null, scan)) {
            val fresh = AddFoodForm.again(known, values, "freezer", ',', source)
            assertEquals(Batch("new", product.id, 1_500, "fridge", today, foods.estimate("f-milk", StorageKind.FRIDGE, today)), added(fresh))
        }
    }
}
