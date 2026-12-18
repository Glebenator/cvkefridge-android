// Check repeat purchase defaults and recent foods.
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
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
