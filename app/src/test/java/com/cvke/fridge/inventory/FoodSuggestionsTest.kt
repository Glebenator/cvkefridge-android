// Check the order and spelling of the food suggestions.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Product
import com.cvke.fridge.lookup.FoodMatch
import com.cvke.fridge.lookup.ScannedFoods
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodSuggestionsTest {
    private companion object {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
    }

    private fun ids(query: String, products: List<Product> = emptyList(), foods: FoodTable = table): List<String> =
        FoodSuggestions.find(query, products, foods).map {
            when (it) {
                is Suggestion.OfProduct -> it.product.id
                is Suggestion.OfFood -> it.food.id
            }
        }

    @Test
    fun replacingTheTableChangesMatchesAndSuggestionLabelsTogether() {
        val first = Food("old", "Apple", null, Category.PRODUCE, emptyList(), emptyMap())
        val second = first.copy(id = "new", name = "Pear")
        val original = FoodTable(listOf(first))
        val replacement = FoodTable(listOf(second))
        for ((food, foods) in listOf(first to original, second to replacement, first to original)) {
            FoodSuggestions.prepare(foods)
            val prepared = FoodMatch.index(foods)
            FoodSuggestions.prepare(foods)
            assertSame(prepared, FoodMatch.index(foods))
            assertSame(food, FoodMatch.named(food.name, foods).food)
            assertEquals(listOf(food.id), ids(food.name, foods = foods))
            val other = if (food === first) second else first
            assertTrue(ids(other.name, foods = foods).isEmpty())
        }
    }

    @Test
    fun anAliasFindsTheFood() {
        assertEquals("fk-33", ids("yoghurt").first())
        assertEquals("fk-43", ids("mince").first())
        assertEquals("fk-547", ids("courgette").first())
        assertEquals("fk-151", ids("prawns").first())
        assertTrue("fk-146" in ids("salmon"))
    }

    @Test
    fun aNameComesBeforeAnAliasAndTheSuggestionShowsTheAlias() {
        val found = FoodSuggestions.find("ca", emptyList(), table).filterIsInstance<Suggestion.OfFood>()
        assertTrue(found.map { it.food.name }.take(3).all { it.startsWith("Ca") })
        assertTrue(found.all { it.alias == null })

        val camembert = FoodSuggestions.find("camem", emptyList(), table).first() as Suggestion.OfFood
        assertEquals("fk-7" to "camembert", camembert.food.id to camembert.alias)

        assertEquals(null, (FoodSuggestions.find("chee", emptyList(), table).first() as Suggestion.OfFood).alias)
    }

    @Test
    fun aCommonFoodComesBeforeTheOtherFoodsAndOnlyTwoFoodsHaveTheSameName() {
        assertEquals("fk-27", ids("milk").first())

        val ham = ids("ham")
        assertEquals("fk-515", ham.first())
        assertEquals(2, ham.count { id -> table.food(id)?.name == "Ham" })
        assertEquals("fk-21", ids("eggs").first())
    }

    @Test
    fun aFoodThatThePersonHadComesBeforeACommonFood() {
        val brie = Product("p-brie", "Brie de Meaux", Category.DAIRY, null, barcode = null, foodId = "fk-7")
        assertEquals(listOf("fk-7", "fk-3"), ids("chee", listOf(brie)).take(2))
    }

    @Test
    fun aNameWithOneWrongLetterFindsTheFoodAfterTheFoodsWithNoWrongLetter() {
        assertEquals("Chicken", table.food(ids("chiken").first())?.name)
        assertEquals("fk-481", ids("strawbery").first())
        assertTrue(ids("brocoli").contains("fk-276"))

        assertEquals(emptyList<String>(), ids("xgg"))
    }

    @Test
    fun theChangesCountAddedMissingChangedAndSwappedLetters() {
        assertEquals(1, FoodSuggestions.changes("chiken", "chicken"))
        assertEquals(1, FoodSuggestions.changes("mlik", "milk"))
        assertEquals(1, FoodSuggestions.changes("bread", "breed"))
        assertEquals(2, FoodSuggestions.changes("bread", "brand"))
    }

    @Test
    fun anAliasConnectsATypedNameToTheFood() {
        assertEquals("fk-33", FoodMatch.named("Yoghurt", table).food?.id)
        val yogurt = checkNotNull(table.food("fk-33"))
        assertTrue(FoodMatch.keeps(yogurt, "Greek yoghurt", table))
        assertFalse(FoodMatch.keeps(yogurt, "Bread", table))
    }

    @Test
    fun theOrderOfTheTableStaysWhenNothingElseIsDifferent() {
        val a = Food("a", "Beans", null, Category.OTHER, emptyList(), emptyMap())
        val b = Food("b", "Beans", "dried", Category.OTHER, emptyList(), emptyMap(), common = true)
        val c = Food("c", "Beetroot", null, Category.PRODUCE, emptyList(), emptyMap())
        assertEquals(listOf("b", "a", "c"), ids("be", foods = FoodTable(listOf(a, b, c))))
    }

    @Test
    fun aPlainNameSuggestsTheFreshFoodBeforeTheProcessedForm() {
        val expectations = mapOf(
            "turkey" to "fk-114", "lobster" to "fk-158", "olives" to "fk-352", "corn" to "fk-282",
            "red pepper" to "fk-296", "cherry" to "fk-483", "blackberry" to "fk-253", "cake" to "fk-197",
            "pizza" to "fk-175", "coconut" to "fk-258", "beans" to "fk-273", "bean" to "fk-273",
        )
        for (foods in listOf(table, FoodTable(table.foods.reversed()))) {
            for ((query, expected) in expectations) assertEquals(query, expected, ids(query, foods = foods).firstOrNull())
            assertTrue(ids("fish", foods = foods).first() in listOf("fk-144", "fk-146"))
            assertTrue(ids("peanut", foods = foods).first() in listOf("fk-441", "fk-442"))
        }
        val deli = Product("p", "Lunch slices", Category.MEAT, null, null, "fk-514")
        assertEquals("fk-114", ids("turkey", listOf(deli)).first())
        assertEquals("fk-514", ids("deli turkey").first())
        assertEquals("fk-571", ids("frozen pizza").first())
    }

    @Test
    fun aSpellingCorrectionNeedsACompleteWordOrPhrase() {
        val otherNames = listOf("beer", "custard", "bologna", "sake", "dill", "sweetener", "coke", "Pepsi", "Brot", "leche", "pollo")
        for (query in otherNames) assertEquals(query, emptyList<String>(), ids(query))
        val corrections = mapOf(
            "bred" to "fk-195", "mlik" to "fk-27", "potatos" to "fk-297", "chiken breast" to "fk-117",
            "penut butter" to "fk-387", "creem cheese" to "fk-10", "cheeze" to "fk-3", "swis chard" to "fk-550",
        )
        for ((query, expected) in corrections) assertEquals(query, expected, ids(query).firstOrNull())
        val chicken = FoodSuggestions.find("chiken breast", emptyList(), table).first() as Suggestion.OfFood
        assertEquals("chicken breast", chicken.alias)
        assertTrue(ids("siws chard").isEmpty())
        assertTrue(ids("creem cheeze").isEmpty())
    }

    @Test
    fun wordsThatStateTheFormTakePriority() {
        val cases = mapOf(
            "UHT Milk" to "fk-644", "tea bags" to "fk-410", "beef steak" to "fk-40", "brown rice" to "fk-339",
            "white rice" to "fk-338", "fresh basil" to "fk-509", "lamb chops" to "fk-51", "instant coffee" to "fk-402",
            "lactose-free milk" to "fk-543", "hard boiled eggs" to "fk-23", "shredded cheddar" to "fk-5",
            "cheddar block" to "fk-3", "dry pasta" to "fk-335", "rolled oats" to "fk-375", "maple sy" to "fk-533",
        )
        for ((query, expected) in cases) assertEquals(query, expected, ids(query).firstOrNull())
        assertEquals(listOf("fk-82", "fk-87"), ids("canned ham"))
        for (query in listOf("milk chocolate", "uht cheese", "leftover chicken curry", "opened jar of pesto", "cat food", "oat milk")) {
            assertTrue(query, ids(query).isEmpty())
        }
    }

    @Test
    fun quantitiesAccentsAndPunctuationDoNotHideTheName() {
        val cases = mapOf(
            "2 l milk" to "fk-27", "eggs x12" to "fk-21", "500g chicken breast" to "fk-117", "6 eggs" to "fk-21",
            "1kg rice" to "fk-338", "half an onion" to "fk-294", "organic whole milk" to "fk-27", "müsli" to "fk-555",
            "egg plant" to "fk-284", "ice-cream" to "fk-317", "hot-dog" to "fk-98", "🥛 milk" to "fk-27", "milk 🥛" to "fk-27",
        )
        for ((query, expected) in cases) assertEquals(query, expected, ids(query).firstOrNull())
        assertTrue(ids("pâté").isNotEmpty())
        assertEquals(ids("pate"), ids("pâté"))
        assertEquals(ids("creme fraiche"), ids("crème fraîche"))
        for (query in listOf("café", "jamón", "Philadelphia", "Oatly", "Kerrygold", "Alpro", "Lurpak", "🥛", " ".repeat(100))) {
            assertTrue(query, ids(query).isEmpty())
        }
    }

    @Test
    fun indexedProductsKeepNameAndBarcodeIdentityAndTheBestTwoMatches() {
        val original = Product("p", "Café  milk", Category.BEVERAGE, null, "036000291452", "fk-27")
        val products = listOf(
            original,
            original.copy(id = "c", name = "Milk powder", barcode = "4006-3813 33931", foodId = "fk-465"),
            original.copy(id = "b", name = "Milk carton", barcode = "5449000000996", foodId = null),
            original.copy(id = "a", name = "Milk", barcode = "04006381333931", foodId = null),
        )
        val index = FoodSuggestions.Products(products)
        assertEquals(original, index.named("  café MILK "))
        for (code in listOf("0036000291452", "4006381333931", "5449000000996", "3017620422003")) {
            assertEquals(ScannedFoods.productWithBarcode(products, code), index.withBarcode(code))
        }
        assertEquals("c", index.withBarcode("4006381333931")?.id)
        assertEquals("b", index.withBarcode("5449000000996")?.id)
        assertEquals(listOf("a", "b"), ids("milk", products).take(2))
        assertEquals("p", ids("cafe milk", products).first())
        assertTrue(ids("cafe milk", products).none { it == "fk-27" })
        assertEquals(emptyList<Suggestion>(), FoodSuggestions.find("milk", index, table, limit = 0))
    }
}
