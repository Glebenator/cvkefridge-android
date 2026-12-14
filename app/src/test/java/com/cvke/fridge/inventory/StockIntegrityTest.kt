// Check the stock, dates and actions that the forms produce after replay.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.*
import com.cvke.fridge.lookup.ScanSource
import com.cvke.fridge.lookup.Scanned
import com.cvke.fridge.reminder.ReminderRules
import com.cvke.fridge.ui.FoodFilter
import com.cvke.fridge.ui.InventoryContent
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class StockIntegrityTest {
    private val today = CalendarDate.parse("2026-12-14")!!
    private val areas = listOf(StorageArea.fridge, StorageArea.freezer, StorageArea("s", "Shelf", StorageKind.PANTRY, false))
    private val product = Product("p", "Spread", Category.OTHER, MeasureUnit.KG, null, null)
    private val batch = Batch("b", "p", 1000, "fridge", today, null)
    private val code = "3017620422003"
    private val log = mutableListOf<Change>()
    private var sequence = 0

    private fun append(vararg bodies: ChangeBody): Inventory {
        log += NewChanges.stamp(bodies.toList(), log, 1L, "local") { "c-" + sequence++ }
        return Inventory.replay(log).also { assertTrue(it.rejected.toString(), it.rejected.isEmpty()) }
    }

    private fun save(action: InventoryAction): Inventory {
        val plan = InventoryActions.plan(action, Inventory.replay(log), today, foods) { "id-" + sequence++ }
        return append(*(plan as Planned.Changes).bodies.toTypedArray())
    }

    @Test
    fun aScannedAmountIsConvertedExactlyOrSavedUnderASeparateName() {
        val units = listOf(MeasureUnit.G, MeasureUnit.KG, MeasureUnit.ML, MeasureUnit.L)
        for (incoming in units) {
            val source = Scanned(code, ScanSource.FOUND, product.name, quantity = 40000L, unit = incoming.key)
            for (existing in units + listOf(MeasureUnit.PCS, null)) {
                val form = AddFoodForm.scanned(source, "fridge", '.')
                val action = form.action(listOf(product.copy(unit = existing)), areas, foods, today)!!
                val expected = when (incoming to existing) {
                    MeasureUnit.G to MeasureUnit.KG, MeasureUnit.ML to MeasureUnit.L -> 40L
                    MeasureUnit.KG to MeasureUnit.G, MeasureUnit.L to MeasureUnit.ML -> 40000000L
                    else -> 40000L.takeIf { incoming == existing }
                }
                if (expected == null) {
                    assertNull(action.productId)
                    assertNotEquals(product.name, action.name)
                    assertEquals(incoming to 40000L, action.unit to action.quantity)
                } else {
                    assertEquals(product.id, action.productId)
                    assertEquals(existing to expected, action.unit to action.quantity)
                }
            }
        }
        val fraction = Scanned(code, ScanSource.FOUND, product.name, quantity = 500, unit = "g")
        val separate = AddFoodForm.scanned(fraction, "fridge", '.').action(listOf(product), areas, foods, today)!!
        assertNull(separate.productId)
        assertEquals(MeasureUnit.G to 500L, separate.unit to separate.quantity)
    }

    @Test
    fun scansWithTheSameNameKeepTheirOwnCodesInstructionsAndAreas() {
        val pizza = product.copy(name = "Pizza", barcode = code, storageText = "Keep chilled")
        append(ChangeBody.ProductSaved(pizza), ChangeBody.BatchAdded(batch))
        val scan = Scanned("4006381333931", ScanSource.FOUND, "Pizza", storageKind = "freezer", storageText = "Keep frozen")
        val form = AddFoodForm.scanned(scan, "fridge", '.').withUsualArea(foods, areas)
        val result = save(form.action(listOf(pizza), areas, foods, today)!!)
        assertEquals(pizza, result.product("p"))
        assertEquals(batch, result.batch("b"))
        val added = result.products.single { it.id != "p" }
        assertEquals(scan.barcode to scan.storageText, added.barcode to added.storageText)
        assertEquals("freezer", result.activeBatches.single { it.productId == added.id }.storageAreaId)
        assertNull(form.product(listOf(pizza.copy(barcode = null))))
        assertNull(form.product(listOf(pizza.copy(storageText = null))))
    }

    @Test
    fun aKnownBarcodeCannotBeSilentlyReassignedByChangingTheName() {
        val original = product.copy(barcode = code)
        val other = product.copy(id = "other", name = "Other", unit = MeasureUnit.G)
        val form = AddFoodForm.again(original, AgainValues("fridge", 1000), "fridge", '.').copy(barcode = code)
        val renamed = form.withName(other.name, foods, areas)
        assertNull(renamed.action(listOf(original, other), areas, foods, today))
    }

    @Test
    fun explicitlyEnteredAmountsKeepTheUnitShownWhileTyping() {
        val existing = product.copy(name = "My blend")
        val form = AddFoodForm(quantity = "3", quantityEdited = true).withName(existing.name, foods, areas)
        val add = form.action(listOf(existing), areas, foods, today)!!
        assertNull(add.productId)
        assertEquals(MeasureUnit.PCS to 3000L, add.unit to add.quantity)
    }

    @Test
    fun staleOrMismatchedActionsCannotChangeAnotherProduct() {
        val other = product.copy(id = "other", name = "Other")
        val stock = append(ChangeBody.ProductSaved(product), ChangeBody.ProductSaved(other), ChangeBody.BatchAdded(batch))
        val take = InventoryAction.Take("other", listOf("b"), 1000, Outcome.USED)
        val add = InventoryAction.AddFood("p", product.name, product.category, MeasureUnit.G, null, 400000, "fridge", null)
        for (action in listOf(take, add)) {
            assertTrue(InventoryActions.plan(action, stock, today, foods) { "new" } is Planned.Refused)
        }
    }

    @Test
    fun aRenameRecalculatesOnlyAutomaticDatesFromTheOriginalDay() {
        val butter = product.copy(name = "Butter", category = Category.DAIRY, foodId = "fk-1")
        val added = today.plusDays(-6)!!
        val original = listOf(
            foods.estimate("fk-1", StorageKind.FRIDGE, added),
            ExpiryDate(today.plusDays(9)!!, ExpirySource.PRINTED, DateType.USE_BY),
            ExpiryDate(today.plusDays(10)!!, ExpirySource.PRINTED, DateType.BEST_BEFORE),
            ExpiryDate(today.plusDays(11)!!, ExpirySource.CHOSEN),
            null,
        ).mapIndexed { n, expiry -> batch.copy(id = n.toString(), dateAdded = added, expiry = expiry) }
        append(ChangeBody.ProductSaved(butter), *original.map { ChangeBody.BatchAdded(it) }.toTypedArray())
        val result = save(ProductForm.of(butter).copy(name = "Buttermilk").action(butter, listOf(butter), foods)!!)
        val tomorrow = today.plusDays(1)!!
        assertEquals("fk-2", result.product("p")!!.foodId)
        assertEquals(ExpiryDate(tomorrow, ExpirySource.ESTIMATED), result.batch("0")!!.expiry)
        for (unchanged in original.drop(1)) assertEquals(unchanged, result.batch(unchanged.id))
        assertEquals("0", InventoryContent.of(result, today, foods).scheduled.getValue(tomorrow).single().id)
        assertEquals(1, ReminderRules.foods(result, today, 2, foods).single().daysLeft)
    }

    @Test
    fun aShelfWithNoEstimateNeverInheritsTheFridgeEstimate() {
        var checked = 0
        for (food in foods.foods) {
            val old = foods.estimate(food.id, StorageKind.FRIDGE, today) ?: continue
            if (foods.estimate(food.id, StorageKind.PANTRY, today) != null) continue
            val item = product.copy(foodId = food.id, category = food.category, name = food.name)
            val stored = batch.copy(expiry = old)
            val form = BatchForm.of(stored, '.').copy(storageAreaId = "s")
            assertNull(food.name, form.action(stored, item, areas, foods, today)!!.edit.expiry)
            checked++
        }
        assertTrue(checked > 0)
    }

    @Test
    fun renamingDropsOldSuggestionsAndKeepsExplicitChoices() {
        val crackers = AddFoodForm().withSuggestion(Suggestion.OfFood(foods.food("fk-377")!!), foods, areas)
        val name = "Grandma's beef stew"
        val stew = crackers.withName(name, foods, areas).withExpiry(ExpiryInput.Printed(today))
        assertEquals(AddFoodForm().withName(name, foods, areas).withExpiry(ExpiryInput.Printed(today)), stew)
        val stock = save(stew.action(emptyList(), areas, foods, today)!!)
        assertNotNull(LaterDateOffer.of(stock.products.single(), stock.activeBatches.single(), StorageKind.FRIDGE, today, foods).reason)
        val milk = AddFoodForm().withSuggestion(Suggestion.OfFood(foods.food("fk-27")!!), foods, areas)
        val soy = milk.copy(categoryChosen = true, category = Category.MEALS).withName("Soy milk", foods, areas)
        assertEquals(AddFoodForm().withName("Soy milk", foods, areas).foodId, soy.foodId)
        assertNotEquals(milk.foodId, soy.foodId)
        assertEquals(Category.MEALS, soy.category)
    }

    @Test
    fun cheeseAliasesKeepSeparateIdentitiesInEitherOrderEvenAfterUse() {
        val kinds = listOf("cheddar" to 180, "brie" to 7)
        for (order in listOf(kinds, kinds.reversed())) {
            log.clear()
            for ((alias, days) in order) {
                val products = Inventory.replay(log).products
                val match = FoodSuggestions.find(alias.take(if (alias == "cheddar") 4 else 3), products, foods).filterIsInstance<Suggestion.OfFood>().first { it.alias == alias }
                val form = AddFoodForm().withSuggestion(match, foods, areas)
                val stock = save(form.action(products, areas, foods, today)!!)
                val saved = stock.products.single { it.name.equals(alias, ignoreCase = true) }
                val added = stock.activeBatches.single()
                assertEquals(match.food.id, saved.foodId)
                assertEquals(saved.id, added.productId)
                assertEquals(today.plusDays(days), added.expiry!!.date)
                append(ChangeBody.BatchUsed(added.id, added.quantity, today))
            }
            assertEquals(2, Inventory.replay(log).products.size)
        }
    }

    @Test
    fun sameDayAddsUseRecordedOrderAndRestoreTheOriginalQuantityAfterUse() {
        val stock = append(
            ChangeBody.ProductSaved(product), ChangeBody.BatchAdded(batch.copy(id = "zz")),
            ChangeBody.BatchAdded(batch.copy(id = "aa", quantity = 3000, storageAreaId = "freezer")),
            ChangeBody.BatchUsed("aa", 1000, today),
        )
        assertEquals(AgainValues("freezer", 3000), AddAgain.values(stock, "p"))
    }

    @Test
    fun eachFilteredRowHasExactlyTheMatchingIdsAndAmount() {
        val dates = listOf(-4, 0, 1, 10, null)
        for (mask in 1 until (1 shl dates.size)) {
            log.clear()
            val batches = dates.mapIndexedNotNull { n, days ->
                if ((mask and (1 shl n)) == 0) null else batch.copy(
                    id = n.toString(), quantity = 1000L * (n + 1),
                    expiry = days?.let { ExpiryDate(today.plusDays(it)!!, ExpirySource.PRINTED) },
                )
            }
            val stock = append(ChangeBody.ProductSaved(product), *batches.map { ChangeBody.BatchAdded(it) }.toTypedArray())
            val view = InventoryContent.of(stock, today, foods)
            for (wanted in listOf(Freshness.EXPIRED, Freshness.EXPIRING)) {
                val rows = view.filtered(FoodFilter(freshness = setOf(wanted))).rows
                val matching = batches.filter { Freshness.of(dates[it.id.toInt()]) == wanted }
                assertEquals(matching.map { it.id }, rows.flatMap { it.batchIds })
                assertEquals(matching.sumOf { it.quantity }, rows.sumOf { it.quantity })
            }
        }
    }

    @Test
    fun searchIncludesTheDisplayedCategoryWords() {
        val stock = append(ChangeBody.ProductSaved(product.copy(category = Category.DAIRY)), ChangeBody.BatchAdded(batch))
        val view = InventoryContent.of(stock, today, foods)
        val labels = mapOf(Category.DAIRY to "Dairy and eggs")
        assertEquals("p", view.filtered(FoodFilter(query = "eggs"), labels).rows.single().productId)
    }

    companion object {
        private val foods = FoodTable.decode(File("../spec/foods.json").readText())
    }
}
