package com.cvke.fridge.inventory

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.lookup.FoodChoice
import com.cvke.fridge.core.Product
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        // The "s" at the end of "swiss" is not that of a plural: "siws" is not "swis" with two letters in the wrong order.
        assertEquals(emptyList<String>(), ids("siws chard"))
        assertEquals("fk-550", ids("swis chard").first())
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

    /** A text that states a food and its form gets that food, also when no name and no alias starts with the text. */
    @Test
    fun aTextThatStatesAFoodAndItsFormGetsThatFood() {
        // The name "Milk" and the word "uht" of the description of the shelf-stable milk.
        assertEquals("fk-644", ids("uht milk").first())
        assertEquals("fk-644", ids("UHT Milk").first())
        assertEquals("fk-410", ids("tea bags").first())
        assertEquals("fk-40", ids("beef steak").first())
        assertEquals("fk-339", ids("brown rice").first())
        assertEquals("fk-338", ids("white rice").first())
        assertEquals("fk-509", ids("fresh basil").first())
        assertEquals("fk-51", ids("lamb chops").first())
        assertEquals("fk-402", ids("instant coffee").first())
        assertEquals("fk-543", ids("lactose-free milk").first())
        assertEquals("fk-23", ids("hard boiled eggs").first())
        // The two forms that the words state are in the list, and the person selects one.
        assertEquals(listOf("fk-82", "fk-87"), ids("canned ham"))
        // A word that the food does not have gives nothing: milk chocolate is not the food "Milk" or "Chocolate".
        assertEquals(emptyList<String>(), ids("milk chocolate"))
        assertEquals(emptyList<String>(), ids("uht cheese"))
    }

    /** The words of the text are words of the name, and the last one can be the start of a word. */
    @Test
    fun theWordsOfANameFindTheFood() {
        // The name is "Genuine" Maple syrup, in a glass bottle and in a plastic bottle.
        assertEquals(listOf("fk-533", "fk-534"), ids("maple syrup"))
        assertEquals(listOf("fk-533", "fk-534"), ids("maple sy"))
        assertEquals("fk-10", ids("cream ch").first())
        assertEquals("fk-422", ids("sweet potatoes").first())
        // A word that is not a word of the name gives nothing.
        assertEquals(emptyList<String>(), ids("maple sugar"))
    }

    /** The singular and the plural are the same word for a typo and for the food of a typed name ([FoodMatch.stem]). */
    @Test
    fun theSingularAndThePluralOfANameAreTheSameName() {
        assertEquals("fk-422", FoodSuggestions.onlyFoodNamed("Sweet potatoes", table)?.id)
        assertEquals("fk-266", FoodSuggestions.onlyFoodNamed("Peach", table)?.id)
        assertEquals("fk-299", FoodSuggestions.onlyFoodNamed("Radish", table)?.id)
        // "tomatos" is "tomato" with one more letter, the singular of the name "Tomatoes".
        assertEquals("fk-306", ids("tomatos").first())
        // The oats fit two foods equally (360 days and 120 days), so the typed name gets no food. The list has the food.
        assertNull(FoodSuggestions.onlyFoodNamed("Rolled oats", table))
        assertEquals("fk-375", ids("rolled oats").first())
    }

    @Test
    fun anAliasConnectsATypedNameToTheFood() {
        assertEquals("fk-33", FoodSuggestions.onlyFoodNamed("Yoghurt", table)?.id)
        assertEquals("fk-118", FoodSuggestions.onlyFoodNamed("Chicken thighs", table)?.id)
        // A name that fits several forms gives no food, and a name with more words than the alias gives none.
        assertNull(FoodSuggestions.onlyFoodNamed("Egg", table))
        assertNull(FoodSuggestions.onlyFoodNamed("Cheddar", table))
        assertNull(FoodSuggestions.onlyFoodNamed("Smoked salmon", table))
        assertNull(FoodSuggestions.onlyFoodNamed("Tesco yoghurt", table))
        // The three results of a typed name: one food, a list of forms in the order of the table, and nothing. A list
        // of forms is not a food.
        assertEquals(FoodChoice.One(checkNotNull(table.food("fk-33"))), FoodSuggestions.ofName("Yoghurt", table))
        assertEquals(listOf("fk-21", "fk-22", "fk-23"), FoodSuggestions.ofName("Egg", table).forms.map { it.id })
        assertEquals(listOf("fk-3", "fk-5"), FoodSuggestions.ofName("Cheddar", table).forms.map { it.id })
        assertNull(FoodSuggestions.ofName("Cheddar", table).food)
        assertEquals(FoodChoice.None, FoodSuggestions.ofName("Tesco yoghurt", table))
        // A food that the person selected stays while the name fits it and other forms equally, so that it is in the
        // list of forms. A food that is not in the list does not stay.
        assertEquals(true, FoodSuggestions.fits(checkNotNull(table.food("fk-5")), "Mature cheddar", table))
        assertEquals(false, FoodSuggestions.fits(checkNotNull(table.food("fk-7")), "Mature cheddar", table))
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
        // The cold-smoked fish is not a hot-smoked fish. Its alias alone keeps it.
        assertFalse(fits("fk-167", "Hot Smoked Salmon Vacuum Pack"))
        assertTrue(fits("fk-167", "Smoked salmon"))
    }

    @Test
    fun aNameWithANegatedWordAgainstTheFoodDoesNotFitTheFood() {
        // The eggs in the shell, with the exact name of the food and "shell" negated.
        assertFalse(fits("fk-21", "Eggs Without Shell"))
        assertFalse(fits("fk-21", "Eggs no shell"))
        assertTrue(fits("fk-21", "Eggs in shell"))
        // The pasteurized hummus (90 days).
        assertFalse(fits("fk-181", "Commercial Hummus, unpasteurized"))
        assertFalse(fits("fk-181", "Hummus not pasteurized"))
        // "Pasta, dry, without eggs" (730 days): the comma ends the negated words, so the pasta has eggs.
        assertFalse(fits("fk-335", "Pasta without sauce, made with eggs"))
        assertTrue(fits("fk-335", "Pasta without eggs"))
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
