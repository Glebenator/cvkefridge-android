// Check how food choices and corrections affect a batch and a saved product.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.lookup.LookedUpProduct
import com.cvke.fridge.lookup.ScanSource
import com.cvke.fridge.lookup.Scanned
import com.cvke.fridge.lookup.ScannedFoods
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodChoiceFormTest {
    private companion object {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        val areas = listOf(StorageArea.fridge, StorageArea.freezer, StorageArea("shelf", "Shelf", StorageKind.PANTRY, false))
        val hints = StorageHints(emptyList(), emptyMap())
        val today = checkNotNull(CalendarDate.parse("2026-12-12"))
        val code = "3017620422003"
    }

    private fun food(id: String) = checkNotNull(table.food(id))

    private fun scanned(name: String, vararg tags: String): AddFoodForm {
        val row = LookedUpProduct(name, null, null, tags.toList(), null)
        return AddFoodForm.scanned(ScannedFoods.found(code, row, table, hints), "fridge", '.').withUsualArea(table, areas)
    }

    private fun AddFoodForm.rename(text: String) = withName(text, table, areas)

    private fun AddFoodForm.choose(id: String) = withChoice(food(id), table, areas)

    private fun AddFoodForm.save(products: List<Product> = emptyList()) = checkNotNull(action(products, areas, table, today))

    @Test
    fun aScanCanBeSavedWithoutAPredictionOrWithEitherForm() {
        val form = scanned("Mature Cheddar", "en:dairies", "en:cheeses", "en:cheddar-cheese")
        assertEquals(listOf("fk-3", "fk-5"), form.choices)
        assertNull(form.foodId)
        assertNull(form.storageAdvice(emptyList(), table))
        assertNull(form.save().foodId)
        assertNull(form.save().expiry)
        val shredded = form.choose("fk-5")
        assertEquals("Mature Cheddar", shredded.save().name)
        assertEquals(ExpiryDate(today.plusDays(30)!!, ExpirySource.ESTIMATED), shredded.save().expiry)
        val block = shredded.choose("fk-3")
        assertEquals(ExpiryDate(today.plusDays(180)!!, ExpirySource.ESTIMATED), block.save().expiry)
        assertEquals(form, block.choose("fk-3"))
        assertEquals(form, form.choose("fk-1"))
        assertEquals("fk-5", shredded.rename("Mature Cheddar 350 g").foodId)
        assertEquals("fk-3", shredded.rename("Mature Cheddar Block").foodId)
        assertNull(shredded.rename("Tomatoes").foodId)
    }

    @Test
    fun choosingAFormAndEditingTheNamePreserveManualValuesAndThePrintedDate() {
        val base = scanned("Cheddar", "en:dairies", "en:cheeses").copy(
            quantity = "325", unit = MeasureUnit.G, quantityEdited = true, category = Category.SNACKS, categoryChosen = true,
            expiry = ExpiryInput.Printed(today), dateType = DateType.USE_BY, storageText = "Keep cool.",
        ).withArea("freezer").withNote("For Friday")
        val selected = base.choose("fk-3")
        val restored = Json.decodeFromString<AddFoodForm>(Json.encodeToString(selected))
        assertEquals(selected, restored)
        for (form in listOf(base, restored, restored.choose("fk-3"), restored.rename("Toast"))) {
            val action = form.save()
            assertEquals(ExpiryDate(today, ExpirySource.PRINTED, DateType.USE_BY), action.expiry)
            assertEquals("freezer", action.storageAreaId)
            assertEquals(325000L, action.quantity)
            assertEquals(MeasureUnit.G, action.unit)
            assertEquals(Category.SNACKS, action.category)
            assertEquals("For Friday", action.note)
            assertEquals("Keep cool.", action.storageText)
            assertEquals(code, action.barcode)
        }
        assertEquals(ExpiryDate(today, ExpirySource.CHOSEN), base.withExpiry(ExpiryInput.Chosen(today)).choose("fk-5").save().expiry)
        assertNull(base.withExpiry(ExpiryInput.None).choose("fk-5").save().expiry)
    }

    @Test
    fun aHintChangesTheAreaButDoesNotSelectAForm() {
        val form = scanned("Cheddar").copy(hintKind = StorageKind.FREEZER, storageText = "Keep frozen.").withUsualArea(table, areas)
        assertEquals("freezer", form.storageAreaId)
        assertNull(form.save().expiry)
        assertEquals("Keep frozen.", form.storageAdvice(emptyList(), table)?.packageText)
        assertNull(form.storageAdvice(emptyList(), table)?.general)
        assertEquals("freezer", form.choose("fk-5").storageAreaId)
        assertEquals(form, form.choose("fk-5").choose("fk-5"))
    }

    @Test
    fun anEditedScanStillNeedsItsOriginalEvidence() {
        val pasta = scanned("Fresh pasta", "en:pastas", "en:fresh-pastas")
        assertEquals("fk-332", pasta.foodId)
        assertNull(pasta.rename("Dry pasta").foodId)
        assertEquals(emptyList<String>(), pasta.rename("Dry pasta").choices)
        val eggplant = scanned("Eggplant", "en:vegetables", "en:eggplants")
        assertEquals("fk-284", eggplant.foodId)
        assertNull(eggplant.rename("Egg").foodId)
        assertEquals(emptyList<String>(), eggplant.rename("Egg").choices)
        val dogs = scanned("Hot Dogs", "en:meats", "en:hot-dogs")
        assertEquals("fk-98", dogs.foodId)
        assertTrue(dogs.rename("Tomato soup").choices.isEmpty())
        assertNull(dogs.rename("Tomato soup").save().expiry)
        val translated = dogs.rename("Würstchen")
        assertNull(translated.foodId)
        assertEquals(listOf("fk-98"), translated.choices)
        assertEquals("fk-98", translated.choose("fk-98").rename("Würstchen XXL").foodId)
        assertNull(translated.choose("fk-98").rename("Tomato soup").foodId)
        val eggs = scanned("Free Range Large Eggs", "en:eggs", "en:chicken-eggs")
        assertEquals("fk-21", eggs.foodId)
        assertNull(eggs.rename("Eggs").foodId)
        assertEquals(listOf("fk-21", "fk-22", "fk-23"), eggs.rename("Eggs").choices)
    }

    @Test
    fun aMissingLookupAllowsManualEntryButAnUntaggedPackageNeedsConfirmation() {
        for (source in listOf(ScanSource.NOT_FOUND, ScanSource.NOT_LOOKED_UP, ScanSource.LOOKUP_PAUSED)) {
            val manual = AddFoodForm.scanned(Scanned(code, source), "fridge", '.').rename("Butter")
            assertEquals("fk-1", manual.foodId)
            assertEquals(code, manual.save().barcode)
            assertEquals(table.estimate("fk-1", StorageKind.FRIDGE, today), manual.save().expiry)
        }
        val form = scanned("Butter").rename("Butter ").rename("Salted Butter")
        assertNull(form.foodId)
        assertEquals(listOf("fk-1"), form.choices)
        assertNull(form.save().expiry)
        assertEquals("fk-1", form.choose("fk-1").rename("Salted Butter 250 g").foodId)
        assertEquals(listOf("fk-387", "fk-488", "fk-489"), form.choose("fk-1").rename("Peanut butter").choices)
        assertEquals("fk-1", form.next().rename("Butter").foodId)
        val oversized = scanned("Butter", "en:dairies", "x".repeat(180))
        assertNull(oversized.rename("Salted butter").foodId)
        assertTrue(oversized.rename("Salted butter").choices.isEmpty())
    }

    @Test
    fun aLateTableResolvesOnlyNamesThatStillNeedIt() {
        val empty = FoodTable(emptyList())
        val early = AddFoodForm().withName("Eggs", empty, areas).withNote("For Friday")
        val ready = early.withTable(table, areas)
        assertEquals(listOf("fk-21", "fk-22", "fk-23"), ready.choices)
        assertEquals("For Friday", ready.note)
        assertNull(early.action(emptyList(), areas, table, today))
        val row = LookedUpProduct("Butter", "Farm", null, listOf("en:dairies"), null)
        val packageForm = AddFoodForm.scanned(ScannedFoods.found(code, row, empty, hints), "fridge", '.')
        assertEquals("Farm Butter", packageForm.name)
        assertEquals("fk-1", packageForm.withTable(table, areas).foodId)
        assertNull(packageForm.rename("Bread").withTable(table, areas).foodId)
        val done = ready.choose("fk-21")
        assertNull(done.editingName("Pumpkin").foodId)
        assertNull(done.editingName("Pumpkin").action(emptyList(), areas, table, today))
        assertEquals(done, done.withTable(table, areas))
    }

    @Test
    fun aCommonNameDoesNotSupplyTheFormOfAnExistingProduct() {
        for ((first, second) in listOf("fk-3" to "fk-5", "fk-5" to "fk-3")) {
            val existing = Product("p", "Cheddar", Category.DAIRY, MeasureUnit.G, null, first, storageText = "Store cold.")
            val stock = listOf(existing)
            val typed = AddFoodForm().rename("Cheddar")
            assertEquals(listOf("fk-3", "fk-5"), typed.choices)
            assertNull(typed.storageAdvice(stock, table))
            assertNull(typed.save(stock).expiry)
            assertNull(typed.save(stock).productId)
            assertNotEquals(existing.name, typed.save(stock).name)
            val suggestions = typed.suggestions(stock, table)
            assertTrue(Suggestion.OfProduct(existing) in suggestions)
            assertFalse(suggestions.any { it is Suggestion.OfFood && it.food.id in typed.choices })
            assertEquals(existing.id, typed.withSuggestion(Suggestion.OfProduct(existing), table, areas).save(stock).productId)
            assertEquals(existing.id, typed.choose(first).save(stock).productId)
            val separate = typed.choose(second).save(stock)
            assertNull(separate.productId)
            assertEquals(second, separate.foodId)
            assertEquals(table.estimate(second, StorageKind.FRIDGE, today), separate.expiry)
            assertNotEquals(existing.name, separate.name)
        }
    }

    @Test
    fun stapleNamesShowOnlyUnselectedFormsAndNeverDuplicateASuggestion() {
        val cases = mapOf(
            "Eggs" to listOf("fk-21", "fk-22", "fk-23"),
            "Chicken" to listOf("fk-113", "fk-517"),
            "Bread" to listOf("fk-195", "fk-574"),
        )
        for ((name, choices) in cases) {
            val form = AddFoodForm().rename(name)
            assertEquals(name, choices, form.choices)
            assertNull(name, form.save().expiry)
            assertFalse(form.suggestions(emptyList(), table).any { it is Suggestion.OfFood && it.food.id in choices })
            for (id in choices) {
                val selected = form.choose(id)
                assertEquals(id, selected.save().foodId)
                assertEquals(form, selected.choose(id))
            }
        }
        val milk = AddFoodForm().rename("Milk")
        assertNull(milk.foodId)
        assertTrue(milk.choices.isEmpty())
        assertEquals("fk-27", (milk.suggestions(emptyList(), table).first() as Suggestion.OfFood).food.id)
    }

    @Test
    fun aSavedNameWithoutAFoodStillOffersTheTableSuggestions() {
        val milk = Product("p", "Milk", Category.DAIRY, MeasureUnit.L, null, null)
        val stock = listOf(milk)
        val form = AddFoodForm().rename("Milk")
        assertEquals(milk.id, form.save(stock).productId)
        assertNull(form.save(stock).expiry)
        val suggestions = form.suggestions(stock, table)
        assertFalse(Suggestion.OfProduct(milk) in suggestions)
        val first = suggestions.first() as Suggestion.OfFood
        assertEquals("fk-27", first.food.id)
        val selected = form.withSuggestion(first, table, areas).save(stock)
        assertNull(selected.productId)
        assertEquals(first.food.id, selected.foodId)
        assertNotEquals(milk.name, selected.name)
    }

    @Test
    fun aRenameCannotKeepAnEstimateFromADifferentFood() {
        val cases = listOf(
            Triple("fk-335", "Eggs", null), Triple("fk-284", "Egg", null),
            Triple("fk-174", "Raw beef meat", null), Triple("fk-461", "Flour", null),
            Triple("fk-479", "Pickle", "fk-353"), Triple("fk-146", "Cat food", null),
            Triple("fk-113", "Chicken thighs", "fk-118"), Triple("fk-1", "Peanut butter", null),
            Triple("fk-335", "Pasta with eggs", null), Triple("fk-82", "Fresh ham", null),
            Triple("fk-338", "Rice pudding", null), Triple("fk-167", "Hot Smoked Salmon Vacuum Pack", null),
        )
        for ((id, name, expected) in cases) {
            val selected = AddFoodForm().withSuggestion(Suggestion.OfFood(food(id)), table, areas)
            assertEquals(name, expected, selected.rename(name).foodId)
            assertEquals(name, expected, savedFood(id, selected.name, name))
        }
        val cheddar = AddFoodForm().withSuggestion(Suggestion.OfFood(food("fk-3")), table, areas)
        assertEquals("fk-3", cheddar.rename("Cheddar").foodId)
        assertEquals("fk-3", cheddar.rename("Cheddar").rename(" Cheddar ").foodId)
    }

    @Test
    fun aSavedProductNeedsTheWordsToSelectItsForm() {
        assertNull(savedFood("fk-3", "Cheddar block", "Cheddar"))
        assertNull(savedFood("fk-21", "Farm free-range egg", "Egg"))
        assertNull(savedFood("fk-1", "Butter", "Butter chicken"))
        assertEquals("fk-1", savedFood("fk-1", "Butter", "Lurpak salted butter"))
        assertNull(savedFood("fk-21", "Eggs", "Eggs without shell"))
        assertNull(savedFood("fk-181", "Hummus", "Commercial hummus, unpasteurized"))
        assertNull(savedFood("fk-335", "Pasta", "Pasta without sauce, made with eggs"))
        assertEquals("fk-3", savedFood("fk-3", "Cheese", "Extra mature cheddar block"))
        assertEquals("fk-21", savedFood("fk-21", "Eggs", "Free-range eggs in shell"))
        assertEquals("fk-82", savedFood("fk-82", "Ham from the can", "ham  from the CAN"))
        assertNull(savedFood(null, "Butter", " butter "))
        assertEquals("fk-26", savedFood(null, "Butter", "Margarine"))
    }

    private fun savedFood(id: String?, old: String, name: String): String? {
        val product = Product("p", old, Category.OTHER, null, null, id)
        val form = ProductForm.of(product).withName(name, product, table)
        return checkNotNull(form.action(product, listOf(product), table)).product.foodId
    }
}
