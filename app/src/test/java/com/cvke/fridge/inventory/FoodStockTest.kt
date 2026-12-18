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
        val pending = checkNotNull(typed.pendingName)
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
        val form = edited.withMatch(typed.resolve(pending, loaded), loaded, areas)
        val action = checkNotNull(form.action(emptyList(), areas, loaded, today))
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
            val match = typed.resolve(checkNotNull(typed.pendingName), empty)
            val action = checkNotNull(typed.withMatch(match, empty, areas).action(emptyList(), areas, empty, today))
            assertNull(action.foodId)
            assertEquals("Butter", action.name)
            assertEquals(ExpiryDate(today, ExpirySource.CHOSEN), action.expiry)
            failed = false
            assertSame(table, catalog.forForms())
        }
    }
}
