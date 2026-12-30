package com.cvke.fridge.inventory

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Product
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The suggestions of the add form: aliases, common foods, the foods of the person, and a typo. The food that a name keeps. */
class FoodSuggestionsTest {
    /** The real table of foods, `spec/foods.json`. The unit tests run in the folder of the `app` module. */
    private val table = FoodTable.decode(File("../spec/foods.json").readText())

    private fun ids(query: String, products: List<Product> = emptyList(), foods: FoodTable = table): List<String> =
        FoodSuggestions.find(query, products, foods).map {
            when (it) {
                is Suggestion.OfProduct -> it.product.id
                is Suggestion.OfFood -> it.food.id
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
        // "Cabbage" starts with "ca". "Cheese" only has the alias "camembert", so it comes after the names.
        val found = FoodSuggestions.find("ca", emptyList(), table).filterIsInstance<Suggestion.OfFood>()
        assertTrue(found.map { it.food.name }.take(3).all { it.startsWith("Ca") })
        assertTrue(found.all { it.alias == null })

        val camembert = FoodSuggestions.find("camem", emptyList(), table).first() as Suggestion.OfFood
        assertEquals("fk-7" to "camembert", camembert.food.id to camembert.alias)
        // A name that agrees shows no alias.
        assertEquals(null, (FoodSuggestions.find("chee", emptyList(), table).first() as Suggestion.OfFood).alias)
    }

    @Test
    fun aCommonFoodComesBeforeTheOtherFoodsAndOnlyTwoFoodsHaveTheSameName() {
        // Plain milk, not evaporated milk.
        assertEquals("fk-27", ids("milk").first())
        // Ham from the deli, not canned ham. The table has 21 kinds of ham.
        val ham = ids("ham")
        assertEquals("fk-515", ham.first())
        assertEquals(2, ham.count { id -> table.food(id)?.name == "Ham" })
        assertEquals("fk-21", ids("eggs").first())
    }

    @Test
    fun aFoodThatThePersonHadComesBeforeACommonFood() {
        // The person had a product that was not cheddar, with the food of soft cheese.
        val brie = Product("p-brie", "Brie de Meaux", Category.DAIRY, null, barcode = null, foodId = "fk-7")
        assertEquals(listOf("fk-7", "fk-3"), ids("chee", listOf(brie)).take(2))
    }

    @Test
    fun aNameWithOneWrongLetterFindsTheFoodAfterTheFoodsWithNoWrongLetter() {
        assertEquals("Chicken", table.food(ids("chiken").first())?.name)
        assertEquals("fk-481", ids("strawbery").first())
        assertTrue(ids("brocoli").contains("fk-276"))
        // Fewer than 4 characters: no wrong letter is permitted.
        assertEquals(emptyList<String>(), ids("xgg"))
    }

    @Test
    fun theChangesCountAddedMissingChangedAndSwappedLetters() {
        assertEquals(1, FoodSuggestions.changes("chiken", "chicken"))
        assertEquals(1, FoodSuggestions.changes("mlik", "milk"))
        assertEquals(1, FoodSuggestions.changes("bread", "breed"))
        assertEquals(2, FoodSuggestions.changes("bread", "brand"))
    }

    /** Issue 6: a food that is not in the table gets no suggestion for a different food. */
    @Test
    fun aTextThatIsNotATypoOfAWholeWordGetsNoSuggestion() {
        // One changed letter in a short word is a different word: "beef", "cakes".
        assertEquals(emptyList<String>(), ids("beer"))
        assertEquals(emptyList<String>(), ids("coke"))
        // The first letter is different: "mustard", "hake".
        assertEquals(emptyList<String>(), ids("custard"))
        assertEquals(emptyList<String>(), ids("sake"))
        // The start of a longer word is not compared: "bolognese", "fillet", "popsicle", "lychee".
        assertEquals(emptyList<String>(), ids("bologna"))
        assertEquals(emptyList<String>(), ids("dill"))
        assertEquals(emptyList<String>(), ids("Pepsi"))
        assertEquals(emptyList<String>(), ids("leche"))
        // A keyword is not compared: "sweetened".
        assertEquals(emptyList<String>(), ids("sweetener"))
        // One changed letter in a word of 5 letters.
        assertEquals(emptyList<String>(), ids("creem cheese"))
    }

    /** Issue 6: a typo of a name comes first, and a text of two words can have a typo. */
    @Test
    fun aTypoOfACommonFoodGetsThatFoodFirst() {
        assertEquals("fk-195", ids("bred").first())
        assertEquals("fk-27", ids("mlik").first())
        assertEquals("fk-297", ids("potatos").first())
        assertEquals("fk-387", ids("penut butter").first())
        // The alias "chicken breast" of the boneless chicken breast.
        val breast = FoodSuggestions.find("chiken breast", emptyList(), table).first() as Suggestion.OfFood
        assertEquals("fk-117" to "chicken breast", breast.food.id to breast.alias)
        // A typo of a name comes before a typo of an alias: "Orange juice" before the citrus fruit with the alias "orange".
        assertEquals(listOf("fk-455", "fk-456", "fk-256"), ids("oragne"))
        // One changed letter is a typo in a word of 6 or more letters.
        assertEquals("fk-3", ids("cheeze").first())
    }

    @Test
    fun anAliasConnectsATypedNameToTheFood() {
        assertEquals("fk-33", FoodSuggestions.onlyFoodNamed("Yoghurt", table)?.id)
        val yogurt = checkNotNull(table.food("fk-33"))
        assertTrue(FoodSuggestions.fits(yogurt, "Greek yoghurt", table))
        assertFalse(FoodSuggestions.fits(yogurt, "Bread", table))
    }

    private fun fits(foodId: String, name: String) = FoodSuggestions.fits(checkNotNull(table.food(foodId)), name, table)

    /** Issue 5: a keyword of the old food, or a word after "without" in its subtitle, does not keep the food. */
    @Test
    fun aNameForADifferentFoodDoesNotFitTheFood() {
        // Pasta (dry, without eggs).
        assertFalse(fits("fk-335", "Eggs"))
        assertFalse(fits("fk-335", "Pasta with eggs"))
        // Eggplant, with the keyword "egg".
        assertFalse(fits("fk-284", "Egg"))
        // Leftovers (without meat).
        assertFalse(fits("fk-174", "Raw beef meat"))
        // Whole wheat bread, with the keyword "flour".
        assertFalse(fits("fk-461", "Flour"))
        // Prickly pear, with the keyword "pickle".
        assertFalse(fits("fk-479", "Pickle"))
        // Fatty fish, with the keyword "cat".
        assertFalse(fits("fk-146", "Cat food"))
        // A longer name of a different food, and the names of two foods.
        assertFalse(fits("fk-1", "Peanut butter"))
        assertFalse(fits("fk-1", "Butter chicken"))
        assertFalse(fits("fk-338", "Rice pudding"))
    }

    @Test
    fun aNameForADifferentFormDoesNotFitTheFood() {
        // The canned ham (180 days) is not a fresh ham, and "raw" does not select the canned ham.
        assertFalse(fits("fk-82", "Fresh Ham"))
        assertFalse(fits("fk-82", "Raw Ham"))
        // The commercial bread is not a homemade bread.
        assertFalse(fits("fk-195", "Homemade Bread"))
        // The whole chicken is not chicken thighs.
        assertFalse(fits("fk-113", "Chicken thighs"))
    }

    @Test
    fun aNameForTheSameFoodInOtherWordsFitsTheFood() {
        // An alias, the name with other letters, and a word of the subtitle.
        assertTrue(fits("fk-3", "Cheddar"))
        assertTrue(fits("fk-82", "HAMS"))
        assertTrue(fits("fk-144", "Halibut"))
        // A food with no other form keeps words that the table does not have.
        assertTrue(fits("fk-1", "Salted butter"))
        // A food with other forms stays when the words select its form.
        assertTrue(fits("fk-515", "Waitrose Sliced Ham"))
        assertTrue(fits("fk-27", "Tesco whole milk"))
        assertTrue(fits("fk-195", "Hovis White Sliced Bread"))
        assertFalse(fits("fk-195", ""))
    }

    @Test
    fun theOrderOfTheTableStaysWhenNothingElseIsDifferent() {
        val a = Food("a", "Beans", null, Category.OTHER, emptyList(), emptyMap())
        val b = Food("b", "Beans", "dried", Category.OTHER, emptyList(), emptyMap(), common = true)
        val c = Food("c", "Beetroot", null, Category.PRODUCE, emptyList(), emptyMap())
        assertEquals(listOf("b", "a", "c"), ids("be", foods = FoodTable(listOf(a, b, c))))
    }
}
