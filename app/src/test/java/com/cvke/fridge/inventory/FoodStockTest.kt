// Check the lifetime of the search indexes and the form during table loading.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.lookup.FoodMatch
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodStockTest {
    private companion object {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        val areas = listOf(StorageArea.fridge, StorageArea.freezer)
        val today = checkNotNull(CalendarDate.parse("2026-12-12"))
        val item = Product("p", "Farm milk", Category.DAIRY, MeasureUnit.L, "036000291452", "fk-27")
        val batch = Batch("b", item.id, 1000, "fridge", today, null)
        val inventory = Inventory(listOf(item), areas, listOf(batch), emptyList(), emptyList(), listOf(batch.id))
    }

    @Test
    fun batchChangesReuseTheProductsAndAReplacementDropsOldNamesAndCodes() {
        val original = FoodStock.of(inventory)
        val first = FoodSuggestions.find("farm", original.products, table)
        assertTrue(Suggestion.OfProduct(item) in first)
        val ended = inventory.copy(products = listOf(item.copy()), batches = listOf(batch.copy(quantity = 0)))
        val updated = FoodStock.of(ended, original)
        assertSame(original.products, updated.products)
        assertTrue(item.id in original.batches.active)
        assertFalse(item.id in updated.batches.active)
        assertTrue(updated.batches.hasBatches(item.id))
        assertEquals(first, FoodSuggestions.find("farm", updated.products, table))

        val new = item.copy(name = "Salted butter", foodId = "fk-1", barcode = "04252614")
        val replaced = FoodStock.of(ended.copy(products = listOf(new)), updated)
        assertNotSame(updated.products, replaced.products)
        assertNull(replaced.products.named(item.name))
        assertNull(replaced.products.withBarcode("0036000291452"))
        assertEquals(new, replaced.products.withBarcode("0042100005264"))
        assertFalse(Suggestion.OfProduct(item) in FoodSuggestions.find("farm", replaced.products, table))
        assertTrue(Suggestion.OfProduct(new) in FoodSuggestions.find("salted", replaced.products, table))
    }

    @Test
    fun exactLookupsStillWorkWhenBuildingOrUsingTheSuggestionIndexIsCancelled() {
        val codes = mapOf(
            "036000291452" to "0036000291452", "04252614" to "0042100005264", "01234565" to "01234565",
            "00012345678905" to "0012345678905", "10012345678902" to "10012345678902",
        )
        val products = List(5000) { i -> item.copy(id = "$i", name = "Farm milk $i", barcode = codes.keys.elementAtOrNull(i)) }
        val index = FoodSuggestions.Products(products)
        fun cancelSearch() {
            var remaining = 15
            assertThrows(CancellationException::class.java) {
                FoodSuggestions.find("farm", index, table) {
                    if (--remaining == 0) throw CancellationException()
                }
            }
            assertSame(products.last(), index.named(" FARM  milk 4999 "))
            for ((raw, code) in codes) assertEquals(raw, index.withBarcode(code)?.barcode)
        }
        cancelSearch()
        assertTrue(Suggestion.OfProduct(products.last()) in FoodSuggestions.find("Farm milk 4999", index, table))
        cancelSearch()
    }

    @Test
    fun aLateSearchCannotChangeTheNameOrOfferAnOldSuggestionAfterTypingTheSameNameAgain() {
        val products = FoodStock.of(inventory).products
        val typed = AddFoodForm().editingName("Milk")
        val old = FoodSearch.run(1, typed, products, table, areas, suggest = true)
        val resolved = old.applyTo(1, typed, table, areas)
        assertTrue(old.canSelect(1, resolved))
        assertFalse(old.canSelect(1, typed))
        assertTrue(Suggestion.OfProduct(item) in old.suggestions)
        val next = resolved.editingName("Butter")
        val again = next.editingName("Milk")
        assertSame(next, old.applyTo(2, next, table, areas))
        assertSame(again, old.applyTo(3, again, table, areas))
        assertNull(again.action(products, areas, table, today))
        val save = FoodSearch.run(3, again, products, table, areas, suggest = false)
        val final = save.applyTo(3, again, table, areas)
        assertFalse(old.canSelect(3, final))
        assertTrue(save.suggestions.isEmpty())
        assertEquals("Milk", checkNotNull(final.action(products, areas, table, today)).name)
    }

    @Test
    fun aTapDefersMatchingAndMergesTheChosenFormWithLaterManualChanges() {
        val products = FoodStock.of(inventory).products
        val scan = AddFoodForm(
            name = "Mature Cheddar", barcode = "3017620422003",
            lookup = AddFoodForm.Lookup(listOf("en:dairies", "en:cheeses"), Category.DAIRY),
        )
        val choice = Suggestion.OfFood(checkNotNull(table.food("fk-5")), "cheddar")
        val selected = scan.selecting(choice, table, areas)
        assertEquals("Cheddar", selected.name)
        assertTrue(selected.choices.isEmpty())
        assertNull(selected.action(products, areas, table, today))
        val edited = selected.withArea("freezer").withNote("For Friday").copy(
            quantity = "300", quantityEdited = true, unit = MeasureUnit.G,
            category = Category.SNACKS, categoryChosen = true,
            expiry = ExpiryInput.Printed(today), dateType = DateType.BEST_BEFORE,
        )
        val result = FoodSearch.run(1, selected, products, table, areas, suggest = false)
        val final = result.applyTo(1, edited, table, areas)
        assertEquals(listOf("fk-3", "fk-5"), final.choices)
        val action = checkNotNull(final.action(products, areas, table, today))
        assertEquals("fk-5", action.foodId)
        assertEquals(300000L, action.quantity)
        assertEquals(MeasureUnit.G, action.unit)
        assertEquals("For Friday", action.note)
        assertEquals(Category.SNACKS, action.category)
        assertEquals("freezer", action.storageAreaId)
        assertEquals(ExpiryDate(today, ExpirySource.PRINTED, DateType.BEST_BEFORE), action.expiry)
        val changed = selected.editingName("Tomato soup")
        assertSame(changed, result.applyTo(2, changed, table, areas))
        val correction = FoodSearch.run(2, changed, products, table, areas, suggest = false)
        assertNull(correction.applyTo(2, changed, table, areas).foodId)
    }

    @Test
    fun aCancelledPackageSearchCannotClearThePendingName() {
        val tags = List(64) { "en:cheddar-cheese-$it" }
        val form = AddFoodForm(lookup = AddFoodForm.Lookup(tags, Category.DAIRY)).editingName("Cheddar")
        val products = FoodStock.of(inventory).products
        var remaining = 10
        assertThrows(CancellationException::class.java) {
            FoodSearch.run(1, form, products, table, areas, suggest = false) {
                if (--remaining == 0) throw CancellationException()
            }
        }
        assertNull(form.action(products, areas, table, today))
    }

    @Test
    fun aProductEditChecksOtherOwnersAndDiscardsAnOldResult() {
        val other = item.copy(id = "different", name = "Farm Yogurt")
        val products = FoodSuggestions.Products(listOf(item, other))
        val form = ProductForm.of(item)
        assertNull(form.copy(name = " FARM  milk ").resolve(item, products, table).error)
        val duplicate = form.copy(name = "Farm\u00a0YOGURT").resolve(item, products, table)
        assertEquals(NameError.IN_USE, duplicate.error)
        val both = FoodSuggestions.Products(listOf(item, other.copy(name = item.name)))
        assertEquals(NameError.IN_USE, form.resolve(item, both, table).error)
        val butter = form.copy(name = "Butter")
        val match = butter.resolve(item, products, table)
        val later = butter.copy(name = "Eggs")
        assertSame(later, later.withMatch(match))
        assertNull(later.action(item, match))
        val edited = butter.copy(category = Category.SNACKS, categoryChosen = true, note = "For Friday")
        val saved = checkNotNull(edited.withMatch(match).action(item, match)).product
        assertEquals("fk-1", saved.foodId)
        assertEquals(Category.SNACKS, saved.category)
        assertEquals("For Friday", saved.note)
        assertThrows(CancellationException::class.java) {
            butter.resolve(item, products, table) { throw CancellationException() }
        }
    }

    @Test
    fun savingWaitsForTheTableAndUsesTheLatestManualFields() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<FoodTable>()
        val catalog = FoodCatalog({
            started.complete(Unit)
            resume.await()
        }, Dispatchers.Default)
        val loading = async { catalog.forForms() }
        started.await()
        assertNull(catalog.loaded)
        val empty = FoodTable(emptyList())
        val typed = AddFoodForm().withName("Butter", empty, areas)
        assertNull(typed.action(emptyList(), areas, empty, today))
        val products = FoodSuggestions.Products(emptyList())
        val edited = typed.copy(
            quantity = "250", unit = MeasureUnit.G, quantityEdited = true,
            category = Category.SNACKS, categoryChosen = true,
            expiry = ExpiryInput.Printed(today), dateType = DateType.USE_BY,
        ).withNote("For Saturday").withArea("freezer")
        resume.complete(table)
        val loaded = loading.await()
        assertSame(table, loaded)
        assertSame(loaded, catalog.requireTable())
        assertSame(loaded, FoodMatch.index(loaded).table)
        val result = FoodSearch.run(1, typed, products, loaded, areas, suggest = false)
        val form = result.applyTo(1, edited, loaded, areas)
        val action = checkNotNull(form.action(products, areas, loaded, today))
        assertEquals("fk-1", action.foodId)
        assertEquals(250000L, action.quantity)
        assertEquals(MeasureUnit.G, action.unit)
        assertEquals(Category.SNACKS, action.category)
        assertEquals("freezer", action.storageAreaId)
        assertEquals("For Saturday", action.note)
        assertEquals(ExpiryDate(today, ExpirySource.PRINTED, DateType.USE_BY), action.expiry)
    }

    @Test
    fun aFailedReadAllowsManualEntryAndTheNextLoadCanRetry() = runBlocking {
        for (failure in listOf(IOException(), IllegalArgumentException())) {
            var failed = true
            val catalog = FoodCatalog({ if (failed) throw failure else table }, Dispatchers.Default)
            val empty = catalog.forForms()
            assertTrue(empty.foods.isEmpty())
            assertNull(catalog.loaded)
            val typed = AddFoodForm().editingName("Butter").withExpiry(ExpiryInput.Chosen(today))
            val products = FoodSuggestions.Products(emptyList())
            val result = FoodSearch.run(1, typed, products, empty, areas, suggest = false)
            val action = checkNotNull(result.applyTo(1, typed, empty, areas).action(products, areas, empty, today))
            assertNull(action.foodId)
            assertEquals("Butter", action.name)
            assertEquals(ExpiryDate(today, ExpirySource.CHOSEN), action.expiry)
            failed = false
            assertSame(table, catalog.forForms())
        }
    }
}
