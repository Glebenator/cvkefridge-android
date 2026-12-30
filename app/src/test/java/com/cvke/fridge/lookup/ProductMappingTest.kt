package com.cvke.fridge.lookup

import com.cvke.fridge.core.AfterDateClass
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.FoodSuggestions
import com.cvke.fridge.inventory.Suggestion
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The values of the add form from a looked-up product: the name, the category, the food of the table of foods, and
 * the quantity of the package. The small table has foods with the names, the categories, the keywords, and for milk
 * the aliases of `spec/foods.json`. The cases that name a food of the real table use the real table.
 */
class ProductMappingTest {
    private fun food(id: String, name: String, subtitle: String?, category: Category, vararg keywords: String, aliases: List<String> = emptyList()) =
        Food(id, name, subtitle, category, keywords.toList(), mapOf(StorageKind.FRIDGE to 7), aliases = aliases)

    /** The real table of foods, `spec/foods.json`. The unit tests run in the folder of the `app` module. */
    private val table = FoodTable.decode(File("../spec/foods.json").readText())

    private val foods = FoodTable(
        listOf(
            food("fk-1", "Butter", null, Category.DAIRY, "butter"),
            food("fk-3", "Cheese", "hard such as cheddar, swiss, block parmesan", Category.DAIRY, "cheese", "cheddar", "swiss", "parmesan"),
            food("fk-4", "Cheese", "parmesan; shredded or grated", Category.DAIRY, "cheese", "parmesan", "shredded", "grated"),
            food("fk-7", "Cheese", "soft such as brie, bel paese, goat", Category.DAIRY, "cheese", "brie", "bel paese", "goat"),
            food("fk-21", "Eggs", "in shell", Category.DAIRY, "eggs", "in shell", "egg", "shell"),
            food("fk-23", "Eggs", "hard boiled cooked", Category.DAIRY, "eggs", "egg", "hard boiled cooked", "boiled", "hard boiled"),
            food("fk-27", "Milk", "plain or flavored", Category.DAIRY, "milk", "plain", "flavored", "flavor", aliases = listOf("whole milk", "skim milk")),
            food("fk-33", "Yogurt", null, Category.DAIRY, "yogurt"),
            food("fk-113", "Chicken", "whole", Category.MEAT, "chicken", "whole"),
            food("fk-118", "Chicken parts", "legs or thighs", Category.MEAT, "chicken parts", "legs", "thighs", "chicken", "leg", "thigh"),
            food("fk-216", "Chocolate", "unsweetened and semi-sweet, solid", Category.SNACKS, "chocolate"),
            food("fk-335", "Pasta", "dry, without eggs", Category.GRAINS, "pasta", "dry", "eggs", "egg", "without egg", "without eggs"),
            food("fk-383", "Milk", "canned evaporated or condensed", Category.DAIRY, "milk", "can", "canned", "evaporated", "condensed"),
            food("fk-387", "Peanut butter", "commercial", Category.CONDIMENT, "peanut butter", "butter", "commercial", "peanut"),
            food("fk-468", "Salt", "table, plain, or iodized", Category.BAKING, "salt", "table", "plain", "iodized"),
            food("fk-617", "Tuna", "packet", Category.CANNED, "tuna packet", "tuna", "packet", "retort", "retort packaging"),
            food("fk-618", "Tuna", "canned", Category.CANNED, "canned tuna", "tuna", "canned"),
        ),
    )

    private val hints = StorageHints(
        afterOpening = listOf("after opening"),
        tags = mapOf(StorageKind.FREEZER to setOf("en:frozen-pizzas"), StorageKind.FRIDGE to setOf("en:yogurts")),
    )

    private fun product(
        name: String,
        brands: String? = null,
        quantity: String? = null,
        categories: List<String> = emptyList(),
        storageText: String? = null,
    ) = LookedUpProduct(name, brands, quantity, categories, storageText)

    @Test
    fun theNameHasTheBrandOnlyWhenTheNameDoesNotHaveIt() {
        assertEquals("Nutella", ProductNames.of(product("Nutella", "Ferrero, Nutella")))
        assertEquals("Coca-Cola", ProductNames.of(product("Coca-Cola", "COCA-COLA SERVICES SA/NV")))
        assertEquals("Fage Greek Yogurt", ProductNames.of(product("Greek Yogurt", "Fage")))
        assertEquals("Greek Yogurt", ProductNames.of(product("Greek Yogurt", " , ")))
    }

    @Test
    fun aMessyNameBecomesACleanName() {
        // Tabs, line breaks, and spaces become one space. HTML entities become their characters. Capital letters
        // only get a capital letter at the start of each word.
        assertEquals(
            "Bio&Gut Greek Style Yogurt",
            ProductNames.of(product("GREEK  STYLE\tYOGURT\n", " ,  BIO&amp;GUT  , Hofmolkerei")),
        )
        assertEquals("Ben \"n\" Jerry's Cookie Dough", ProductNames.of(product("Ben &quot;n&quot; Jerry's Cookie Dough")))
        // A name with small letters stays as it is. A name of three capital letters or fewer stays also: it can be an
        // abbreviation.
        assertEquals("UHT Milk", ProductNames.of(product("UHT Milk")))
        assertEquals("BBQ", ProductNames.of(product("BBQ")))
    }

    @Test
    fun aLongNameLosesTheBrandAndThenTheWordsAtTheEnd() {
        val name = "Organic wholegrain sourdough bread with sunflower seeds, pumpkin seeds and linseed"
        assertEquals(82, name.length)
        assertEquals(
            "Organic wholegrain sourdough bread with sunflower seeds, pumpkin seeds and",
            ProductNames.of(product(name, "Baker")),
        )
        val shorter = "Organic wholegrain sourdough bread with sunflower seeds and pumpkin seeds"
        assertEquals(shorter, ProductNames.of(product(shorter, "The Village Bakery of Somewhere")))
        assertEquals("a".repeat(80), ProductNames.of(product("a".repeat(95))))
    }

    @Test
    fun theCategoryComesFromWholeTagsInAFixedOrder() {
        assertEquals(Category.CONDIMENT, ProductCategories.of(listOf("en:breakfasts", "en:spreads", "en:sweet-spreads")))
        assertEquals(Category.BEVERAGE, ProductCategories.of(listOf("en:beverages", "en:sodas", "en:colas")))
        // A drinking yoghurt is a dairy, not a beverage.
        assertEquals(Category.DAIRY, ProductCategories.of(listOf("en:dairies", "en:yogurts", "en:beverages")))
        assertEquals(Category.MEAT, ProductCategories.of(listOf("en:fishes", "en:fatty-fishes")))
        assertEquals(Category.BAKERY, ProductCategories.of(listOf("EN:Breads")))
        assertEquals(Category.PRODUCE, ProductCategories.of(listOf("en:plant-based-foods", "en:fruits", "en:apples")))
        assertEquals(Category.PRODUCE, ProductCategories.of(listOf("en:fruit-based-foods", "en:dried-fruits")))
        assertEquals(Category.GRAINS, ProductCategories.of(listOf("en:pastas", "en:dry-pastas", "en:spaghetti")))
        assertEquals(Category.GRAINS, ProductCategories.of(listOf("en:cereals-and-their-products", "en:rices")))
        assertEquals(Category.BAKING, ProductCategories.of(listOf("en:fats", "en:vegetable-fats", "en:vegetable-oils", "en:olive-oils")))
        assertEquals(Category.SNACKS, ProductCategories.of(listOf("en:snacks", "en:salty-snacks", "en:crisps")))
        assertEquals(Category.MEALS, ProductCategories.of(listOf("en:meals", "en:pizzas", "en:frozen-pizzas")))
        assertEquals(Category.CANNED, ProductCategories.of(listOf("en:canned-foods", "en:canned-plant-based-foods", "en:canned-vegetables")))
        // A part of a tag does not match: a meat analogue is not meat.
        assertNull(ProductCategories.of(listOf("en:meat-analogues", "en:meat-alternatives", "en:plant-based-foods")))
        assertNull(ProductCategories.of(listOf("fr:pates-a-tartiner")))
        assertNull(ProductCategories.of(emptyList()))
    }

    /** The tags of real products, with their parents, show why the order of the rules is as it is (ADR 0017). */
    @Test
    fun theOrderOfTheRulesDecidesForProductsWithTagsOfTwoCategories() {
        // Canned tuna is canned, not meat, so that it finds the food "Tuna, canned".
        assertEquals(Category.CANNED, ProductCategories.of(listOf("en:seafood", "en:fishes", "en:canned-foods", "en:canned-fishes", "en:tunas")))
        // Canned soup is canned, not a meal.
        assertEquals(Category.CANNED, ProductCategories.of(listOf("en:meals", "en:soups", "en:canned-foods", "en:canned-meals", "en:canned-soups")))
        // A pizza with cheese is a meal, not dairy.
        assertEquals(Category.MEALS, ProductCategories.of(listOf("en:meals", "en:pizzas", "en:dairies", "en:cheeses")))
        // Hummus is a meal, not a sauce.
        assertEquals(Category.MEALS, ProductCategories.of(listOf("en:condiments", "en:sauces", "en:dips", "en:spreads", "en:hummus")))
        // Ham is under "prepared meats", which is not under "meats".
        assertEquals(Category.MEAT, ProductCategories.of(listOf("en:meats-and-their-products", "en:prepared-meats", "en:hams")))
        // A croissant and a cookie are bakery, though the taxonomy puts them under the sweet snacks.
        assertEquals(
            Category.BAKERY,
            ProductCategories.of(listOf("en:snacks", "en:sweet-snacks", "en:sweet-pastries-and-pies", "en:viennoiseries", "en:croissants")),
        )
        assertEquals(Category.BAKERY, ProductCategories.of(listOf("en:snacks", "en:sweet-snacks", "en:biscuits-and-cakes", "en:biscuits")))
        // A bread is bakery, though it is under the cereals.
        assertEquals(Category.BAKERY, ProductCategories.of(listOf("en:cereals-and-their-products", "en:breads", "en:tortillas")))
        // Chocolate for cooking is a snack, as the food "Chocolate".
        assertEquals(Category.SNACKS, ProductCategories.of(listOf("en:sweet-snacks", "en:chocolates", "en:cooking-helpers")))
        // Salt and spices are under the condiments, and honey is a spread. They are baking.
        assertEquals(Category.BAKING, ProductCategories.of(listOf("en:condiments", "en:salts", "en:table-salts")))
        assertEquals(Category.BAKING, ProductCategories.of(listOf("en:condiments", "en:herbs-and-spices", "en:spices", "en:cinnamon")))
        assertEquals(Category.BAKING, ProductCategories.of(listOf("en:spreads", "en:sweet-spreads", "en:sweeteners", "en:honeys")))
        // Some spreads have the tag of the fats. They stay condiment.
        assertEquals(Category.CONDIMENT, ProductCategories.of(listOf("en:spreads", "en:fats", "en:sweet-spreads", "en:hazelnut-spreads")))
        // Peanut butter is a spread and a legume product. It is condiment.
        assertEquals(
            Category.CONDIMENT,
            ProductCategories.of(listOf("en:legumes-and-their-products", "en:spreads", "en:nut-butters", "en:peanut-butters")),
        )
        // Butter is dairy, though it is a fat and a spread.
        assertEquals(Category.DAIRY, ProductCategories.of(listOf("en:fats", "en:animal-fats", "en:spreads", "en:dairies", "en:butters")))
    }

    @Test
    fun aFoodMatchesWhenEachWordOfItsNameIsInTheProductName() {
        assertEquals("fk-33", FoodMatch.find("Greek Yogurt", Category.DAIRY, foods)?.id)
        assertEquals("fk-1", FoodMatch.find("Salted Butter", Category.DAIRY, foods)?.id)
        // The food with more words wins.
        assertEquals("fk-387", FoodMatch.find("Smooth Peanut Butter", Category.CONDIMENT, foods)?.id)
        // A word with "s" at the end is the same word.
        assertEquals("fk-23", FoodMatch.find("Hard boiled egg", Category.DAIRY, foods)?.id)
        // A part of a word does not match.
        assertNull(FoodMatch.find("Buttermilk pancakes", Category.DAIRY, foods))
    }

    @Test
    fun theCategoryOfTheTagsLimitsTheFoods() {
        assertEquals("fk-27", FoodMatch.find("Whole Milk", Category.DAIRY, foods)?.id)
        // A food of another category is not a candidate.
        assertNull(FoodMatch.find("Smooth Peanut Butter", Category.BEVERAGE, foods))
        assertNull(FoodMatch.find("Canned Tuna", Category.MEAT, foods))
    }

    /**
     * A scanned product finds its food when the category of the scan rules is the category of the food in the table
     * (ADR 0017).
     */
    @Test
    fun scannedPantryFoodsFindTheirFood() {
        fun foodOf(name: String, tags: List<String>) = FoodMatch.find(name, ProductCategories.of(tags), foods)?.id
        assertEquals(
            "fk-387",
            foodOf("Smooth Peanut Butter", listOf("en:legumes-and-their-products", "en:spreads", "en:nut-butters", "en:peanut-butters")),
        )
        // "Pasta, dry" requires the form. This helper gives only the category of the tags, so the name states it.
        assertEquals("fk-335", foodOf("Dry Spaghetti Pasta", listOf("en:pastas", "en:dry-pastas", "en:spaghetti")))
        assertNull(foodOf("Spaghetti Pasta", listOf("en:pastas", "en:dry-pastas", "en:spaghetti")))
        assertEquals("fk-618", foodOf("Canned Tuna in Water", listOf("en:seafood", "en:fishes", "en:canned-foods", "en:canned-fishes", "en:tunas")))
        assertEquals("fk-468", foodOf("Iodized Table Salt", listOf("en:condiments", "en:salts", "en:table-salts")))
        assertEquals("fk-216", foodOf("Dark Chocolate 70%", listOf("en:snacks", "en:sweet-snacks", "en:chocolates", "en:dark-chocolates")))
        // The product name must have the name of the food: "Spaghetti" alone is not "Pasta".
        assertNull(foodOf("Spaghetti", listOf("en:pastas", "en:dry-pastas", "en:spaghetti")))
    }

    @Test
    fun twoDifferentFoodsInTheNameGiveNoFood() {
        assertNull(FoodMatch.find("Butter Milk Spread", Category.DAIRY, foods))
        assertNull(FoodMatch.find("Cheese and Yogurt Dip", Category.DAIRY, foods))
        assertNull(FoodMatch.find("Cocoa", Category.SNACKS, foods))
        assertNull(FoodMatch.find("", Category.DAIRY, foods))
        // "Pork Sausages" of the real table: "Pork" and "Sausage" are two foods.
        assertNull(FoodMatch.find("Pork Sausages", Category.MEAT, table))
    }

    @Test
    fun theWordsChooseBetweenFoodsWithTheSameNameAndWithNoChoiceThereIsNoFood() {
        assertEquals("fk-4", FoodMatch.find("Grated Parmesan Cheese", Category.DAIRY, foods)?.id)
        assertEquals("fk-7", FoodMatch.find("French Brie Cheese", Category.DAIRY, foods)?.id)
        assertEquals("fk-618", FoodMatch.find("Canned Tuna in Water", Category.CANNED, foods)?.id)
        // No word selects one form. The first food of the name in the table is not the result.
        assertNull(FoodMatch.find("Cheese", Category.DAIRY, foods))
        assertNull(FoodMatch.find("Large Eggs", Category.DAIRY, foods))
        // "in" is in the subtitle "in shell", but it says nothing about the form.
        assertNull(FoodMatch.find("Eggs in a box", Category.DAIRY, foods))
    }

    /**
     * A result of the rule as one text: the identifier of the one food, null for nothing, and [forms] for a list of
     * forms. Thus a case that expects a food, or nothing, fails when the result is a list.
     */
    private fun FoodChoice.key(): String? = when (this) {
        is FoodChoice.One -> food.id
        is FoodChoice.Forms -> forms(*foods.map { it.id }.toTypedArray())
        FoodChoice.None -> null
    }

    /**
     * The text of [key] for a list of forms with these foods, in this order. A list of one food is the result when
     * the app does not give the food by itself, and the person confirms it: the tags give the food and the name does
     * not name it (step 16 of the rule), or only the form of the food is missing (step 15).
     */
    private fun forms(vararg ids: String): String = ids.joinToString(" | ", "forms: ")

    /** The result for the name in the real table, among the foods that the tags of a real product permit ([key]). */
    private fun realFood(name: String, vararg tags: String) = FoodMatch.find(name, tags.toList(), table).key()

    /** Issue 2: an alias is a term, and the words of the product select the form. */
    @Test
    fun aScannedProductGetsTheFormThatItsWordsSelect() {
        // The alias "sliced ham" selects the ham from the deli (14 days), not the canned ham (180 days).
        assertEquals("fk-515", realFood("Honey Roast Sliced Ham", "en:meats-and-their-products", "en:prepared-meats", "en:hams"))
        // The alias "beef mince" selects the ground beef (1 day), not the rib roast (3 days).
        assertEquals("fk-43", realFood("5% Fat Beef Mince", "en:meats-and-their-products", "en:meats", "en:beef", "en:ground-beef"))
        // The alias "double cream" selects the heavy cream (10 days), not the ultrapasteurized cream (30 days).
        assertEquals("fk-14", realFood("Double Cream", "en:dairies", "en:creams"))
        // "Bread" is an alias of the commercial bread. "sliced bread" and "white bread" select it, not the homemade bread.
        assertEquals("fk-195", realFood("Soft White Sliced Bread", "en:plant-based-foods", "en:cereals-and-their-products", "en:breads", "en:white-breads"))
        // An alias gives the food when the product name has no name of a food. "feta" is an alias of the soft cheese
        // (7 days). It fits the shredded cheese also, because "shredded; cheddar, mozzarella, etc." is an open list
        // that has the alias "mozzarella" of the soft cheese (step 7). The person selects the form.
        assertEquals(forms("fk-5", "fk-7"), realFood("Greek Feta", "en:dairies", "en:cheeses"))
        assertEquals("fk-40", realFood("Rump Steak", "en:meats", "en:beef"))
        // "steaks" is an alias of the steaks, and "mince" of the ground beef. Each of the two is a kind of beef that
        // the other food does not have (step 4): the steaks are not offered beside the mince, and there is no food.
        assertNull(realFood("Lean Steak Mince", "en:meats", "en:beef"))
    }

    /** An alias identifies the group of the forms. It does not select its form from a form that it fits also. */
    @Test
    fun anAliasThatFitsASecondFormDoesNotSelectItsForm() {
        val smoked = arrayOf("en:seafood", "en:fishes", "en:smoked-fishes", "en:smoked-salmons")
        // "smoked salmon" is an alias of the cold-smoked fish in a vacuum pack (21 days). The words do not give the
        // smoking method or the package, and the hot-smoked fish (14 days) is smoked also.
        assertEquals(forms("fk-164", "fk-165", "fk-166", "fk-167"), realFood("Scottish Smoked Salmon", *smoked))
        assertEquals(forms("fk-164", "fk-165", "fk-166", "fk-167"), realFood("Smoked Salmon", *smoked))
        // The words of the subtitle select the form.
        assertEquals("fk-165", realFood("Hot Smoked Salmon Vacuum Pack", *smoked))
        assertEquals("fk-167", realFood("Cold Smoked Salmon Vacuum Pack", *smoked))
        // "cheddar" is an alias of the hard cheese (180 days), and the shredded cheese (30 days) can be cheddar.
        assertEquals(forms("fk-3", "fk-5"), realFood("Mature Cheddar", "en:dairies", "en:cheeses", "en:cheddar-cheese"))
        assertEquals(forms("fk-3", "fk-5"), realFood("Mature Cheddar Cheese", "en:dairies", "en:cheeses", "en:cheddar-cheese"))
        assertEquals("fk-3", realFood("Extra Mature Cheddar Block", "en:dairies", "en:cheeses"))
        assertEquals("fk-5", realFood("Shredded Cheddar Cheese", "en:dairies", "en:cheeses"))
        // "mozzarella" is an alias of the soft cheese (7 days), and the shredded cheese can be mozzarella.
        assertEquals(forms("fk-5", "fk-7"), realFood("Mozzarella", "en:dairies", "en:cheeses"))
        // "chicken breast" fits the breast with the bone also. "fillets" is in an alias of the boneless breast only.
        assertEquals(forms("fk-116", "fk-117"), realFood("Chicken Breast", "en:meats", "en:poultries", "en:chickens"))
        assertEquals("fk-117", realFood("British Chicken Breast Fillets", "en:meats", "en:poultries", "en:chickens"))
    }

    /** All the terms in the product name are compared before a food is accepted. */
    @Test
    fun termsOfDifferentFoodsOrFormsInTheNameGiveNoFood() {
        // The name "Canned chicken" (1825 days) and the alias "canned soup" of the canned goods are two foods.
        assertNull(realFood("Canned Chicken Soup", "en:canned-foods", "en:meals", "en:soups"))
        assertEquals("fk-142", realFood("Canned Chicken", "en:canned-foods"))
        // "grated cheese" is an alias of the shredded cheese (30 days), and the parmesan (360 days) is grated also.
        assertEquals(forms("fk-4", "fk-5"), realFood("Parmigiano Reggiano Grated Cheese", "en:dairies", "en:cheeses"))
        assertEquals("fk-4", realFood("Grated Parmesan Cheese", "en:dairies", "en:cheeses"))
        // "grated cheese" is an alias of the shredded cheese and "mozzarella" of the soft cheese (7 days): an alias
        // does not decide against an alias.
        assertNull(realFood("Fresh Mozzarella Grated Cheese", "en:dairies", "en:cheeses"))
        // "skimmed milk" is an alias of the milk, and "milk powder" of the powdered milk (1095 days).
        assertNull(realFood("Skimmed Milk Powder", "en:dairies"))
        // "UHT" describes the shelf-stable milk, and "semi-skimmed milk" is an alias of the plain milk.
        assertEquals(forms("fk-27", "fk-644"), realFood("UHT Semi-Skimmed Milk", "en:dairies", "en:milks"))
    }

    /** A negated word of the product name is not a word for a form, and it is against a form that it describes. */
    @Test
    fun aNegatedWordOfTheProductNameIsAgainstTheFormThatItDescribes() {
        // "No Shell" is against the eggs in the shell (21 days), and no word selects one of the other forms.
        assertNull(realFood("Liquid Eggs No Shell", "en:eggs"))
        // "unpasteurized" is against the pasteurized hummus (90 days), and "commercial" describes only that form.
        assertNull(realFood("Commercial Hummus, unpasteurized", "en:meals", "en:hummus"))
        assertEquals("fk-183", realFood("Hummus, no preservatives", "en:meals", "en:hummus"))
        assertEquals("fk-183", realFood("Hummus not pasteurized", "en:meals", "en:hummus"))
        // The comma ends the negated words: the pasta has eggs, so it is not "Pasta, dry, without eggs" (730 days).
        assertNull(realFood("Pasta without sauce, made with eggs", "en:pastas"))
        assertNull(realFood("Pasta without sauce with eggs", "en:pastas"))
        // A list after the comma is negated to its end.
        assertEquals("fk-335", realFood("Pasta without sauce, cheese, or eggs", "en:pastas", "en:dry-pastas"))
        // The negated word selects the form that negates it also.
        assertEquals("fk-438", realFood("Almonds no shell", "en:snacks", "en:nuts"))
        assertEquals("fk-438", realFood("Almonds, no shell, whole", "en:snacks", "en:nuts"))
        assertEquals("fk-437", realFood("Almonds in shell", "en:snacks", "en:nuts"))
        assertEquals(forms("fk-437", "fk-438"), realFood("Almonds", "en:snacks", "en:nuts"))
        // A word with "un" is a word, and it negates the word in it.
        assertEquals("fk-683", realFood("Uncured Bacon", "en:meats"))
        // The two chorizos of the table that are not fresh are "smoked and processed". The product must state that
        // form also (step 9): a cooked chorizo that is not smoked is not the food that keeps for 365 days in the pantry.
        assertEquals("fk-632", realFood("Cooked Smoked Chorizo", "en:meats"))
        assertEquals("fk-631", realFood("Uncooked Smoked Chorizo", "en:meats"))
        // The words identify the food, and only "smoked" is missing. The subtitle states it, and the person confirms
        // the form (step 15): the food is not the result by itself.
        assertEquals(forms("fk-632"), realFood("Cooked Chorizo", "en:meats"))
        assertEquals(forms("fk-631"), realFood("Uncooked Chorizo", "en:meats"))
        // "No." is not a negation: the full stop ends it.
        assertEquals("fk-1", realFood("No. 1 Salted Butter", "en:dairies", "en:butters"))
    }

    /** Issue 3: a milk substitute is a beverage by its tags, and the table has the plant milks in the category dairy. */
    @Test
    fun aPlantMilkGetsItsFoodWithTheTagsOfAMilkSubstitute() {
        val tags = arrayOf("en:beverages", "en:plant-based-beverages", "en:milk-substitutes")
        fun cases(foods: FoodTable) {
            fun foodOf(name: String) = FoodMatch.find(name, tags.toList(), foods).key()
            // "oat drink" and "oat milk" are aliases of "Soy or rice beverage" in this table. An oat drink has no word
            // of that name, so it is a different kind (step 12 of the rule). It is not in a list of forms also.
            assertNull(foodOf("Oat Drink Barista Edition"))
            assertNull(FoodMatch.find("Oatly Oat Milk", emptyList(), foods).key())
            assertNull(FoodMatch.find("Oatly Oat Milk", tags.toList() + "en:oat-milks", foods).key())
            assertEquals("fk-427", foodOf("Unsweetened Almond Milk"))
            assertEquals("fk-421", foodOf("Organic Soya Milk"))
            assertEquals("fk-428", foodOf("Original Rice Milk"))
            assertEquals("fk-429", foodOf("Coconut Milk Drink"))
            // The words must give the plant. A milk substitute is not a form of the food "Milk".
            assertNull(foodOf("Hazelnut Milk"))
            assertNull(foodOf("Lactose Free Hazelnut Milk"))
            assertNull(foodOf("UHT Milk Alternative"))
        }
        cases(table)
        // A later table has the plant milks in the category beverage. The results are the same.
        val plantMilks = setOf("fk-421", "fk-427", "fk-428", "fk-429")
        cases(FoodTable(table.foods.map { if (it.id in plantMilks) it.copy(category = Category.BEVERAGE) else it }))
        // The alias "soya milk" has more words than the name "Milk", also with the category dairy.
        assertEquals("fk-421", FoodMatch.find("Organic Soya Milk", Category.DAIRY, table)?.id)
        // The category of the form stays the category of the tags.
        val scanned = ScannedFoods.found("1", product("Unsweetened Almond Milk", categories = tags.toList()), table, hints)
        assertEquals("beverage" to "fk-427", scanned.category to scanned.foodId)
        // With other tags, the foods with the name "Milk" are permitted.
        assertEquals("fk-27", realFood("Tesco Whole Milk", "en:dairies", "en:milks"))
    }

    /** The safety rule: a name that fits several forms gets a food only when its words select one form. */
    @Test
    fun aNameThatFitsSeveralFormsGetsNoFoodWhenTheWordsDoNotSelectOne() {
        val ham = arrayOf("en:meats-and-their-products", "en:prepared-meats", "en:hams")
        // Ten forms of ham are fresh. The result is not the first one, and not a canned ham.
        assertNull(realFood("Fresh Ham", *ham))
        assertNull(realFood("Ham", *ham))
        // The only ham of the canned foods is not the result, because "fresh" describes a ham of another category.
        assertNull(realFood("Fresh Ham", "en:canned-foods", "en:meats-and-their-products", "en:hams"))
        // "sliced" selects the ham from the deli, and "cooked" selects other forms.
        assertNull(realFood("Sliced Cooked Ham", *ham))
        assertEquals(forms("fk-113", "fk-517"), realFood("Free Range Chicken", "en:meats", "en:poultries", "en:chickens"))
        assertEquals(forms("fk-21", "fk-22", "fk-23"), realFood("Large Eggs", "en:eggs"))
        assertEquals("fk-21", realFood("Free Range Large Eggs", "en:eggs", "en:chicken-eggs"))
        // The olives from the olive bar (14 days) are not the olives in a jar (360 days), and the other way.
        assertEquals("fk-187", realFood("Olives from olive bar", "en:condiments", "en:olives"))
        assertEquals("fk-352", realFood("Black Olives", "en:condiments", "en:olives"))
        assertEquals(forms("fk-187", "fk-352"), realFood("Olives", "en:condiments", "en:olives"))
        // A product with a barcode is not the homemade bread of the table. "white bread" and "sliced bread" are aliases
        // of the commercial bread, and "Homestyle" is a word of a brand phrase. A name that says "homemade" gets no
        // food: the product is then not the commercial bread.
        assertEquals("fk-195", realFood("Homestyle White Sliced Bread", "en:breads"))
        assertNull(realFood("Homemade White Sliced Bread", "en:breads"))
        // The forms are all of the class "check". The rule is the same: no food, and the person selects the form.
        assertEquals(forms("fk-387", "fk-488", "fk-489"), realFood("Smooth Peanut Butter", "en:legumes-and-their-products", "en:spreads", "en:nut-butters", "en:peanut-butters"))
    }

    @Test
    fun aTermWithMoreWordsComesBeforeATermThatIsAPartOfIt() {
        assertEquals("fk-585", realFood("Whole Grain Oats", "en:cereals-and-their-products", "en:oats"))
        // "butter spread" is an alias of the margarine, and "chicken thighs" of the chicken parts.
        assertEquals("fk-26", realFood("Butter Spread", "en:dairies", "en:spreads"))
        assertEquals("fk-118", realFood("Chicken Thighs", "en:meats", "en:poultries", "en:chickens"))
        // "leftover pasta" is an alias of the cooked pasta. It has more words than the name "Leftovers".
        assertEquals("fk-177", FoodMatch.find("Leftover pasta", Category.LEFTOVERS, table)?.id)
        // "leftover rice" is an alias of the cooked rice (4 days), and "Leftovers, without meat (such as cooked
        // vegetables, rice, or potatoes)" (3 days) has the two words also. The two foods fit equally.
        assertNull(FoodMatch.find("Leftover rice", Category.LEFTOVERS, table))
        // Milk chocolate is chocolate. It is not milk, also with the tags of a dairy.
        assertEquals("fk-216", realFood("Milk Chocolate", "en:snacks", "en:sweet-snacks", "en:chocolates"))
        assertNull(realFood("Milk Chocolate", "en:dairies"))
    }

    /** The singular and the plural of a word are the same word, also with the endings "es" and "ies" ([FoodMatch.stem]). */
    @Test
    fun theSingularAndThePluralOfAWordAreTheSameWord() {
        assertEquals("egg", FoodMatch.stem("eggs"))
        assertEquals("potato", FoodMatch.stem("potatoes"))
        assertEquals("tomato", FoodMatch.stem("tomatoes"))
        assertEquals("peach", FoodMatch.stem("peaches"))
        assertEquals("radish", FoodMatch.stem("radishes"))
        assertEquals("glass", FoodMatch.stem("glasses"))
        assertEquals("box", FoodMatch.stem("boxes"))
        assertEquals("berry", FoodMatch.stem("berries"))
        assertEquals("berry", FoodMatch.stem("berry"))
        // A singular with "ie" or with "e" after "ch" gets the form of its plural.
        assertEquals(FoodMatch.stem("cookie"), FoodMatch.stem("cookies"))
        assertEquals(FoodMatch.stem("quiche"), FoodMatch.stem("quiches"))
        // These words do not change: "ss" is not a plural, and the words are too short.
        assertEquals("swiss", FoodMatch.stem("swiss"))
        assertEquals("gas", FoodMatch.stem("gas"))
        assertEquals("brie", FoodMatch.stem("brie"))
        assertEquals("pie", FoodMatch.stem("pies"))
        assertEquals("sauce", FoodMatch.stem("sauces"))
        assertEquals("cheese", FoodMatch.stem("cheeses"))
        // "Sweet Potatoes" has the alias "sweet potato". It is not the food "Potatoes", which is a part of it.
        val vegetables = arrayOf("en:plant-based-foods", "en:vegetables")
        assertEquals("fk-422", realFood("Sweet Potatoes", *vegetables, "en:sweet-potatoes"))
        assertEquals("fk-297", realFood("Baking Potatoes", *vegetables, "en:potatoes"))
        assertEquals("fk-600", realFood("Cherry Tomatoes", *vegetables, "en:tomatoes"))
        assertEquals("fk-266", realFood("Ripe Peaches", "en:plant-based-foods", "en:fruits", "en:peaches"))
    }

    @Test
    fun onlyTheSpecificTagsOfTheEnglishTaxonomyGiveWords() {
        val tags = listOf("en:Dairies", "en:milks", "en:UHT-milks", "fr:laits-uht", "en:canned-foods", "en:frozen-foods", "en:milks")
        assertEquals(listOf("milks", "uht milks"), ProductCategories.specific(tags))
        assertEquals(setOf("canned", "frozen"), ProductCategories.formWords(tags))
        assertEquals(emptySet<String>(), ProductCategories.formWords(listOf("en:canned-fishes", "en:frozen-peas")))
    }

    /**
     * Step 2 of the rule: the tags are a fixed English vocabulary, and the name can be a brand or a different language.
     * The tags then identify the food. The name does not name it, so the result is the list of that one food, and
     * the person confirms it (step 16).
     */
    @Test
    fun theSpecificTagsGiveTheFoodWhenTheNameDoesNot() {
        // "en:whole-milks" is the alias "whole milk", and "en:cremes-fraiches" is the alias "creme fraiche".
        assertEquals(forms("fk-27"), realFood("Vollmilch 3,5% Fett", "en:dairies", "en:milks", "en:whole-milks"))
        // "Frische" is "fresh" in German ([FoodMatch] has the word). The name is then "Fresh whole milk": the
        // shelf-stable milk and the canned milk are not that product. In this table, "fresh" and "whole" are words of
        // the name of a second food ("Fresh whole lobster", step 10), so there is no food.
        assertNull(realFood("Frische Vollmilch 3,5% Fett", "en:dairies", "en:milks", "en:whole-milks"))
        assertEquals(forms("fk-29"), realFood("Crème Fraîche Épaisse", "en:dairies", "en:creams", "en:cremes-fraiches"))
        // The tag has the name "Milk" and the word "uht" of the description of the shelf-stable milk.
        assertEquals(forms("fk-644"), realFood("H-Milch", "en:dairies", "en:milks", "en:uht-milks"))
        assertEquals(forms("fk-374"), realFood("Honey Nut Cheerios", "en:cereals-and-their-products", "en:breakfast-cereals"))
        assertEquals(forms("fk-335"), realFood("Spaghetti No. 5", "en:pastas", "en:dry-pastas", "en:spaghetti"))
        assertEquals(forms("fk-392"), realFood("Chips paprika", "en:snacks", "en:salty-snacks", "en:crisps", "en:potato-crisps"))
        assertEquals(forms("fk-248"), realFood("Pommes Golden", "en:plant-based-foods", "en:fruits", "en:apples"))
        // The last tag that names a food gives the food. "en:sausages" is one level up, and it is a different food.
        assertEquals(forms("fk-98"), realFood("Wiener Würstchen", "en:meats", "en:prepared-meats", "en:sausages", "en:hot-dogs"))
        // The tags are words as the words of the name are: with "en:semi-skimmed-milks", an alias of the plain milk,
        // and "en:uht-milks", the product is "UHT Semi-Skimmed Milk", and the words do not select one form.
        assertEquals(forms("fk-27", "fk-644"), realFood("Lait Demi-Écrémé UHT", "en:dairies", "en:milks", "en:uht-milks", "en:semi-skimmed-milks"))
        assertEquals(forms("fk-27", "fk-644"), realFood("UHT Semi-Skimmed Milk", "en:dairies", "en:milks"))
        // The words of the name select the form together with the words of the tags.
        assertEquals(forms("fk-195"), realFood("Toastbrot", "en:breads", "en:white-breads", "en:sliced-breads"))
        // The tags give the food, and the name does not name it: the scan has no food, and it has the food as its one choice.
        val milk = ScannedFoods.found("1", product("Vollmilch 3,5% Fett", categories = listOf("en:dairies", "en:milks", "en:whole-milks")), table, hints)
        assertEquals("dairy", milk.category)
        assertNull(milk.foodId)
        assertEquals(listOf("fk-27"), milk.choices)
        // The name names the food: the scan has the food.
        val named = ScannedFoods.found("1", product("Whole Milk", categories = listOf("en:dairies", "en:milks", "en:whole-milks")), table, hints)
        assertEquals("fk-27", named.foodId)
        assertEquals(emptyList<String>(), named.choices)
    }

    /** Step 2 of the rule: a broad tag gives the category only, and a tag for a kind that the table does not know gives no food. */
    @Test
    fun aBroadTagOrATagForAnUnknownKindGivesNoFood() {
        // "en:meats" gives the category. It does not give the word "meat", which describes the pate of meat (7 days,
        // and the pate with no subtitle has 1 day). The word in the name gives it.
        assertEquals(forms("fk-188", "fk-563", "fk-564"), realFood("Pate", "en:meats", "en:pates"))
        assertEquals(forms("fk-188", "fk-563", "fk-564"), realFood("Pâté de campagne", "en:meats", "en:prepared-meats", "en:pates"))
        assertEquals("fk-563", realFood("Meat Pate", "en:meats", "en:pates"))
        // "en:plant-based-foods" and "en:fermented-milk-products" name no food: the name gives the food.
        assertEquals("fk-33", realFood("Greek Yogurt", "en:dairies", "en:fermented-foods", "en:fermented-milk-products"))
        assertEquals(forms("fk-33"), realFood("Joghurt Natur", "en:dairies", "en:fermented-foods", "en:fermented-milk-products", "en:yogurts"))
        // "en:apple-compotes" has the alias "apple", but the food "Apples" does not have the word "compote".
        assertNull(realFood("Compote de pommes", "en:plant-based-foods", "en:fruits", "en:fruit-based-foods", "en:compotes", "en:apple-compotes"))
        // A tag that is not clear does not change the food: "puffed rice cakes" are not the food "Rice".
        assertNull(realFood("Rice Cakes", "en:cereals-and-their-products", "en:rices", "en:puffed-rice-cakes"))
        // "en:oat-flakes" comes after "en:breakfast-cereals" and has the name "Oats": the oat flakes (Haferflocken in
        // German) are not the cereal that is ready to eat, the food of the alias "breakfast cereal".
        assertNull(realFood("Haferflocken", "en:cereals-and-their-products", "en:breakfast-cereals", "en:oat-flakes"))
        // A tag of a different language gives nothing.
        assertNull(realFood("Lait entier", "en:dairies", "fr:whole-milks"))
    }

    /** Step 2 of the rule: when the tags name foods and none of them is about the food of the name, there is no food. */
    @Test
    fun tagsThatConflictWithTheNameGiveNoFood() {
        // "Raisin" is French for grapes, and "raisins" is an alias of "Fruits, dried" (180 days). The name does not
        // state the form "dried", so the name alone gives no food (step 9). With the form, the tag for the grapes
        // conflicts with the dried fruit of the name.
        assertNull(FoodMatch.find("Raisin blanc", Category.PRODUCE, table))
        assertEquals("fk-379", FoodMatch.find("Dried Raisins", Category.PRODUCE, table)?.id)
        assertNull(realFood("Raisin blanc", "en:plant-based-foods", "en:fruits", "en:grapes"))
        assertNull(realFood("Dried Raisins", "en:plant-based-foods", "en:fruits", "en:grapes"))
        // The dried mango is not the fresh mango, and the mango is.
        assertNull(realFood("Dried Mango", "en:plant-based-foods", "en:fruits", "en:dried-fruits", "en:dried-mangoes"))
        assertEquals("fk-265", realFood("Mango", "en:plant-based-foods", "en:fruits", "en:mangoes"))
        // The tags say "Sausage", and no tag is about the hot dogs of the name.
        assertNull(realFood("Hot Dogs", "en:meats", "en:prepared-meats", "en:sausages"))
        assertEquals("fk-98", realFood("Hot Dogs", "en:meats", "en:prepared-meats", "en:sausages", "en:hot-dogs"))
        // A tag one level up that names a different food is ignored when one tag is about the food of the name.
        assertEquals("fk-1", realFood("Butter", "en:dairies", "en:fats", "en:spreads", "en:dairy-spreads", "en:butters"))
        // "en:butters" is one level up from the ghee, which has the keyword "clarified butter". It is not a conflict.
        assertEquals("fk-649", realFood("Ghee", "en:dairies", "en:fats", "en:animal-fats", "en:butters"))
        // "en:grated-cheese" is the alias of the shredded cheese (30 days), and "Emmental" of the hard cheese (180 days).
        // "emmental" fits the shredded cheese also (the open list of step 7). It does not fit the grated parmesan,
        // which is a different kind of cheese (step 4), so the shredded cheese is the food.
        assertEquals("fk-5", realFood("Emmental râpé", "en:dairies", "en:cheeses", "en:emmental", "en:grated-cheese"))
    }

    /** Step 2 of the rule: "en:canned-foods" and "en:frozen-foods" state the form of the product. */
    @Test
    fun aFormTagDescribesAFormAndMakesATermOnlyWithOneTag() {
        // "canned" describes the canned tuna, not the tuna in a packet.
        assertEquals("fk-618", realFood("Tuna Chunks in Brine", "en:canned-foods", "en:seafood", "en:fishes", "en:canned-fishes", "en:tunas"))
        assertNull(FoodMatch.find("Tuna Chunks in Brine", Category.CANNED, table))
        // "frozen" describes the frozen edamame and the frozen bagel.
        assertEquals("fk-641", realFood("Edamame", "en:plant-based-foods", "en:vegetables", "en:frozen-foods"))
        assertEquals(forms("fk-640", "fk-641"), realFood("Edamame", "en:plant-based-foods", "en:vegetables"))
        assertEquals("fk-450", realFood("Bagels", "en:breads", "en:frozen-foods", "en:bagels"))
        // "frozen" and "en:peas" are the alias "frozen peas" of the frozen vegetables. With no form tag, they are the peas.
        assertEquals(forms("fk-331"), realFood("Petits pois", "en:plant-based-foods", "en:vegetables", "en:frozen-foods", "en:peas"))
        assertEquals(forms("fk-273"), realFood("Petits pois", "en:plant-based-foods", "en:vegetables", "en:peas"))
        assertEquals("fk-331", realFood("Garden Peas", "en:plant-based-foods", "en:vegetables", "en:frozen-foods", "en:frozen-vegetables", "en:frozen-peas"))
        // "canned" and "en:tomatoes" are the alias "canned tomatoes".
        assertEquals(forms("fk-373"), realFood("Pomodori pelati", "en:canned-foods", "en:vegetables", "en:tomatoes"))
        // The form word makes no term with a word of the name: the tomato paste is not the alias "canned tomatoes".
        assertEquals("fk-501", realFood("Double Concentrated Tomato Paste", "en:canned-foods", "en:tomato-pastes"))
        // The form word is against a form that negates it: a frozen product is not a food that is "not frozen".
        val drinks = FoodTable(listOf(food("t-1", "Smoothie", "chilled, not frozen", Category.BEVERAGE, "smoothie")))
        assertEquals("t-1", FoodMatch.find("Berry Smoothie", listOf("en:beverages", "en:smoothies"), drinks).key())
        assertNull(FoodMatch.find("Berry Smoothie", listOf("en:beverages", "en:frozen-foods", "en:smoothies"), drinks).key())
    }

    /** Step 10 of the rule: a word that is in the name of a second food is against the result. */
    @Test
    fun aWordForADifferentProductIsAgainstTheResult() {
        val chicken = arrayOf("en:meats", "en:poultries", "en:chickens")
        // "cooked chicken" is an alias of the rotisserie chicken, and "nuggets" is in "Chicken nuggets, patties".
        assertEquals("fk-141", realFood("Cooked Chicken", *chicken))
        assertNull(realFood("Fully Cooked Crispy Chicken Nuggets", *chicken, "en:frozen-foods", "en:chicken-nuggets"))
        // "stuffed" is in "Stuffed, raw chicken breasts".
        assertEquals("fk-117", realFood("British Chicken Breast Fillets", *chicken))
        assertNull(realFood("Stuffed Chicken Breast Fillets", *chicken))
        // "salad" is in "Potato salad", which is a food of a different category.
        assertNull(realFood("Potato Salad", "en:plant-based-foods", "en:vegetables", "en:potatoes"))
        // "cooked" is in "Cooked rice": the rice in a pouch is not the dry rice (730 days).
        assertEquals("fk-338", realFood("Long Grain White Rice", "en:cereals-and-their-products", "en:rices"))
        assertNull(realFood("Cooked White Rice", "en:cereals-and-their-products", "en:rices"))
        // "roasted" is in "Roasted nuts (peanuts, cashews, almonds)".
        assertNull(realFood("Almonds, no shell, roasted", "en:snacks", "en:nuts"))
        // "fruit" from "en:fruit-juices" is in "Fruit Juice in cartons", which has the alias "juice". That alias is a
        // part of "orange juice", so the food is not compared a second time.
        assertEquals("fk-457", realFood("Freshly Squeezed Orange Juice", "en:beverages", "en:fruit-juices", "en:orange-juices"))
        // A word that is in no name of a second food is not against the result.
        assertEquals("fk-33", realFood("Strawberry Yogurt", "en:dairies", "en:yogurts", "en:fruit-yogurts"))
        assertEquals("fk-21", realFood("Free Range Large Eggs", "en:eggs", "en:chicken-eggs"))
    }

    /** Step 4 of the rule: two foods that the words fit equally are forms, and the result is no food, never the longer one. */
    @Test
    fun twoFoodsThatTheWordsFitEquallyGiveNoFood() {
        val cereals = arrayOf("en:cereals-and-their-products", "en:breakfast-cereals")
        // "rolled oats" and "porridge oats" are aliases of the cereal that is cooked (360 days), which gives the
        // oats as an example. "Oats" is the name of a food (120 days). No word selects one of them. With
        // "en:breakfast-cereals", the alias of the cereal that is ready to eat, the name and the tag give two kinds
        // of cereal (step 4): rolled oats are not offered as the cereal that is ready to eat, and there is no food.
        assertNull(realFood("Rolled Oats", *cereals, "en:oats"))
        assertEquals(forms("fk-375", "fk-585"), realFood("Porridge Oats", "en:cereals-and-their-products"))
        assertEquals(forms("fk-375", "fk-585", "fk-586"), FoodMatch.named("Rolled oats", table).key())
        // The words select the oats, and the alias "oatmeal" has no term of a second food.
        assertEquals("fk-585", realFood("Whole Grain Oats", "en:cereals-and-their-products", "en:oats"))
        assertEquals("fk-375", realFood("Oatmeal", "en:cereals-and-their-products"))
        // "Whipped cream" (aerosol can, 21 days) is a name, and "Cream, whipped, sweetened" (1 day) has its words.
        assertEquals(forms("fk-12", "fk-30"), realFood("Whipped Cream", "en:dairies", "en:creams"))
        assertEquals("fk-30", realFood("Whipped Cream Aerosol Can", "en:dairies", "en:creams"))
        assertEquals("fk-12", realFood("Sweetened Whipped Cream", "en:dairies", "en:creams"))
        // "Whole wheat flour" (360 days) is a name, and "Flour, whole wheat" (90 days) has its words.
        assertEquals(forms("fk-223", "fk-459"), realFood("Whole Wheat Flour", "en:flours"))
        // "Butter" does not have the word "peanut", and "Cream" does not have the word "sour".
        assertEquals("fk-489", realFood("Peanut Butter Natural", "en:spreads", "en:nut-butters", "en:peanut-butters"))
        assertEquals("fk-29", realFood("Sour Cream", "en:dairies", "en:creams"))
    }

    /** The words after "without" in a subtitle are not words for the form (fk-174, fk-335), and they are against it. */
    @Test
    fun theWordsAfterWithoutInASubtitleAreNotWordsForTheForm() {
        // The keywords "meat" and "egg" of the leftovers without meat repeat the negated words.
        assertEquals("fk-173", FoodMatch.find("Leftover meat", Category.LEFTOVERS, table)?.id)
        // "chicken" after the term is the name of a different food (step 10), and the leftovers do not have the word.
        assertNull(FoodMatch.find("Leftover chicken meat", Category.LEFTOVERS, table)?.id)
        assertEquals("fk-174", FoodMatch.find("Leftover potatoes", Category.LEFTOVERS, table)?.id)
        // "Pasta, dry, without eggs" is not an egg pasta.
        assertNull(realFood("Egg Pasta", "en:pastas"))
        assertEquals("fk-335", realFood("Durum Wheat Pasta", "en:pastas", "en:dry-pastas"))
        // The words after "without" in the product name are not words of the product.
        assertEquals("fk-335", realFood("Pasta without eggs", "en:pastas", "en:dry-pastas"))
    }

    /** Issue 3: the name alone does not give a food. With no tags, it can give a list of forms (step 14 of the rule). */
    @Test
    fun aProductWithNoCategoryFromItsTagsGetsNoFood() {
        // Pet food is not chicken (1 day, strict).
        assertNull(realFood("Chicken in Jelly Cat Food", "en:pet-food", "en:cat-food"))
        // The tags give no category, and no tag names a food: the name "Garden Peas" alone is not the dried split
        // peas (fk-337, 365 days in the pantry), and not the fresh peas.
        assertNull(realFood("Garden Peas", "en:plant-based-foods", "en:frozen-foods"))
        // With no tags at all, the name gives the forms that it fits, and the person selects one. It gives no food.
        // "Garden" is the word for a vegetable that is picked green: the dried split peas are not offered.
        assertEquals(forms("fk-273"), realFood("Garden Peas"))
        assertEquals(forms("fk-273", "fk-337"), realFood("Peas"))
        assertNull(FoodMatch.find("Milk Chocolate", null, table))
        assertNull(FoodMatch.find("Butter", null, foods))
        val catFood = ScannedFoods.found("1", product("Chicken in Jelly Cat Food", categories = listOf("en:pet-food", "en:cat-food")), table, hints)
        assertNull(catFood.foodId)
        assertNull(catFood.category)
    }

    /**
     * Step 1 of the rule: the last tag that names a food of the table gives that food, also when the food is not in
     * the category of the tags.
     */
    @Test
    fun aSpecificTagGivesAFoodThatIsNotInTheCategoryOfTheTags() {
        // No category from the tags. "en:tofu" names the food "Tofu" (category other).
        assertEquals("fk-168", realFood("Extra Firm Naked Tofu", "en:plant-based-foods", "en:tofu"))
        // The real tags of a tofu give the category grains. The table has the tofu in the category other.
        assertEquals(forms("fk-168"), realFood("Tofu nature", "en:plant-based-foods", "en:legumes-and-their-products", "en:meat-alternatives", "en:tofu"))
        // The tags of a spread give condiment, and the margarine is dairy. The tag gives the food with no word in the
        // name, as the one food to confirm.
        assertEquals(forms("fk-26"), realFood("Pflanzenmargarine", "en:fats", "en:spreads", "en:margarines"))
        assertEquals("fk-26", realFood("Original Spread", "en:fats", "en:spreads", "en:margarines"))
        // "en:frozen-peas" is the alias "frozen peas". "en:granolas" is the name "Granola".
        assertEquals("fk-331", realFood("Garden Peas", "en:plant-based-foods", "en:frozen-foods", "en:frozen-vegetables", "en:frozen-peas"))
        assertEquals("fk-555", realFood("Organic Granola", "en:breakfast-cereals", "en:granolas"))
        // The food comes from a tag, and it is not in the category of the tags. Then the name must not have a term of
        // a second food: "crisps" is an alias of the potato chips, and "Crisp" is the same word.
        assertNull(realFood("Country Crisp Granola", "en:breakfast-cereals", "en:granolas"))
        // The name agrees with "en:basil". "en:herbs" names a different food of the table, and it is ignored.
        assertEquals("fk-509", realFood("Fresh Basil", "en:plant-based-foods", "en:herbs", "en:basil"))
        // The scan has the category of the food when the tags give none, and the category of the tags when they give one.
        val tofu = ScannedFoods.found("1", product("Naked Tofu", categories = listOf("en:plant-based-foods", "en:tofu")), table, hints)
        assertEquals("other" to "fk-168", tofu.category to tofu.foodId)
        val grainTags = listOf("en:plant-based-foods", "en:legumes-and-their-products", "en:meat-alternatives", "en:tofu")
        val ofGrains = ScannedFoods.found("1", product("Naked Tofu", categories = grainTags), table, hints)
        assertEquals("grains" to "fk-168", ofGrains.category to ofGrains.foodId)

        // A tag for a kind that the table does not know gives no food: the smoked tofu is not the tofu.
        assertNull(realFood("Tofu fumé", "en:plant-based-foods", "en:tofu", "en:smoked-tofu"))
        // Only the last tag that names a food gives a food of a different category. A tag before it is one level up:
        // "en:dips" for a hummus is not "Dips, sour cream based" (dairy), and "en:hummus" is a tag of the rules.
        assertNull(realFood("Houmous", "en:condiments", "en:sauces", "en:spreads", "en:dips", "en:hummus"))
        assertEquals("fk-180", realFood("Guacamole", "en:condiments", "en:sauces", "en:dips", "en:guacamoles"))
        // Two clear tags for foods of two categories conflict.
        assertNull(realFood("Käse", "en:dairies", "en:cheeses", "en:tofu"))
        // A product of a category that is not good after its date gets no food that the person can check: a meal
        // with rice is not the dry rice (730 days).
        assertNull(realFood("Reis", "en:meals", "en:rice-dishes", "en:rices"))
        assertNull(realFood("Pilau Rice", "en:meals", "en:rice-dishes", "en:rices"))
        // The canned mango is not the fresh mango, and the canned fruit of the category stays the food.
        assertNull(realFood("Mango", "en:canned-foods", "en:mangoes"))
        assertEquals(forms("fk-373"), realFood("Mango Slices in Syrup", "en:canned-foods", "en:fruits", "en:canned-fruits", "en:mangoes"))
        // "en:fries" names the frozen potato products. Without "en:frozen-foods", the product is not that food.
        assertNull(realFood("Pommes Frites", "en:snacks", "en:chips-and-fries", "en:fries"))
        assertEquals(forms("fk-313"), realFood("Pommes Frites", "en:frozen-foods", "en:chips-and-fries", "en:fries"))
        // A broad word of a different aisle still selects no food (ADR 0017): no specific tag names the milk.
        assertNull(realFood("Milk Chocolate", "en:dairies"))
        assertEquals("fk-216", realFood("Milk Chocolate", "en:snacks", "en:sweet-snacks", "en:chocolates"))
        // The tag of a milk substitute does not give the food "Milk".
        assertNull(realFood("Hafer Barista", "en:plant-based-foods", "en:milk-substitutes", "en:milks"))
    }

    /** The table has no category for baby food and dietary supplements, and a product that is not food gets nothing. */
    @Test
    fun aBabyFoodAndAProductThatIsNotFoodDoNotGetTheFoodOfAnIngredientTag() {
        assertEquals(Category.OTHER, ProductCategories.of(listOf("en:baby-foods", "en:fruits", "en:apples")))
        assertEquals(Category.OTHER, ProductCategories.of(listOf("en:dietary-supplements", "en:dairies")))
        // A fruit pouch for a baby is not the fresh apples (28 days in the fridge).
        assertNull(realFood("Apple Puree Pouch", "en:baby-foods", "en:apples"))
        assertNull(realFood("Apple Puree Pouch", "en:baby-foods", "en:fruits", "en:apples"))
        // An infant formula is not the powdered milk (1095 days).
        assertNull(realFood("Milk Powder", "en:baby-foods", "en:baby-milks", "en:milk-powders"))
        assertNull(ProductCategories.of(listOf("en:non-food-products", "en:sweeteners", "en:honeys")))
        assertNull(realFood("Lip Balm Honey", "en:non-food-products", "en:sweeteners", "en:honeys"))
        assertEquals(forms("fk-345"), realFood("Honig", "en:sweeteners", "en:honeys"))
    }

    /** Step 5 of the rule: a frozen, canned, dried, smoked, or cooked product is not a food that is not in that form. */
    @Test
    fun aProductInAFormIsNotAFoodThatIsNotInThatForm() {
        val vegetables = arrayOf("en:plant-based-foods", "en:vegetables")
        // The form tag, a word of the name, and the first word of a specific tag state the form.
        assertEquals("fk-509", realFood("Fresh Basil", *vegetables))
        assertNull(realFood("Basil", *vegetables, "en:frozen-foods"))
        assertNull(realFood("Frozen Basil", *vegetables))
        val herbs = arrayOf("en:plant-based-foods", "en:condiments", "en:herbs-and-spices", "en:herbs", "en:basils")
        assertNull(realFood("Basilikum", *herbs, "en:frozen-basils"))
        // The lentils of the table are dried (365 days). A cooked product is not that food.
        val lentils = arrayOf("en:legumes-and-their-products", "en:lentils")
        assertEquals("fk-334", realFood("Dried Lentils", *lentils))
        assertNull(realFood("Cooked Puy Lentils", *lentils))
        assertNull(realFood("Linsen", *lentils, "en:cooked-lentils"))
        // The food has days for the fridge, and it does not state the form.
        val fruits = arrayOf("en:plant-based-foods", "en:fruits")
        assertNull(realFood("Canned Peaches", *fruits, "en:peaches"))
        assertNull(realFood("Tinned Peaches", *fruits, "en:peaches"))
        assertNull(realFood("Dried Cranberries", *fruits, "en:berries", "en:cranberries"))
        assertNull(realFood("Frozen Strawberries", *fruits, "en:berries", "en:strawberries"))
        assertEquals("fk-481", realFood("Strawberries", *fruits, "en:berries", "en:strawberries"))
        val bacon = arrayOf("en:meats-and-their-products", "en:prepared-meats", "en:bacon")
        assertNull(realFood("Smoked Back Bacon", *bacon))
        // "unsmoked" negates "smoked": the product states no form.
        assertEquals("fk-79", realFood("Unsmoked Back Bacon", *bacon))
        // A food with days for the pantry only, and with no word for a form, stays the food: "dry" in the name of a
        // wine states the form "dried", and the wine is not a food that is not in that form.
        assertEquals("fk-463", realFood("Dry White Wine", "en:beverages", "en:wines", "en:white-wines", "en:dry-white-wines"))
        // A food states a form with its words, with the category of the canned foods, or with days for the freezer only.
        assertEquals("fk-450", realFood("Frozen Bagels", "en:breads", "en:bagels"))
        assertEquals("fk-501", realFood("Double Concentrated Tomato Paste", "en:canned-foods", "en:tomato-pastes"))
        assertEquals("fk-317", realFood("Vanilla Ice Cream", "en:desserts", "en:frozen-foods", "en:frozen-desserts", "en:ice-creams"))
        // The one sausage that is dry is the result for a dried sausage: the other sausages are not in that form.
        assertEquals(forms("fk-104"), realFood("Saucisson sec", "en:meats", "en:prepared-meats", "en:sausages", "en:dried-sausages"))
        // A form that the product is not in does not make the other form the result. The result must state the
        // form of the product, or the words must select it.
        val juices = FoodTable(
            listOf(
                food("t-1", "Vegetable juice", "shelf-stable", Category.BEVERAGE, "vegetable juice").copy(days = mapOf(StorageKind.PANTRY to 540)),
                food("t-2", "Vegetable juice", "sold refrigerated", Category.BEVERAGE, "vegetable juice"),
                food("t-3", "Vegetable juice", "frozen concentrate", Category.BEVERAGE, "vegetable juice").copy(days = mapOf(StorageKind.FREEZER to 360)),
            ),
        )
        val drinks = listOf("en:beverages", "en:vegetable-juices")
        assertEquals("t-3", FoodMatch.find("Frozen Vegetable Juice", drinks, juices).key())
        assertNull(FoodMatch.find("Frozen Vegetable Juice", drinks, FoodTable(juices.foods.take(2))).key())
        assertEquals(forms("t-1", "t-2", "t-3"), FoodMatch.find("Vegetable Juice", drinks, juices).key())
    }

    /** Step 5 of the rule: a food that a person makes at home is not the food of a product with a barcode. */
    @Test
    fun aScannedProductIsNotAFoodThatAPersonMakesAtHome() {
        // "Coffee, home ground" (90 days) has the word "ground" also. It does not make the ground coffee ambiguous.
        val coffee = arrayOf("en:beverages", "en:coffees", "en:ground-coffees")
        assertEquals("fk-541", realFood("Qualità Rossa Ground Coffee", *coffee))
        assertEquals("fk-541", realFood("Ground Coffee", *coffee))
        // The table has the aioli and the muffin only as homemade foods. The product gets no food, and not the
        // mayonnaise of the tag one level up (90 days in the pantry).
        assertNull(realFood("Aioli", "en:condiments", "en:sauces", "en:mayonnaises"))
        assertNull(realFood("Blueberry Muffins", "en:snacks", "en:sweet-snacks", "en:biscuits-and-cakes", "en:cakes", "en:muffins"))
        // "Coleslaw, homemade, prepared" says "homemade". A word for a shop in the same food is not against that:
        // the food is not the result of a scan, and it is not in the list of a scan with no tags.
        assertNull(realFood("Coleslaw", "en:meals", "en:salads", "en:prepared-salads", "en:coleslaws"))
        assertNull(realFood("Coleslaw"))
        assertEquals("fk-603", FoodMatch.named("Coleslaw", table).key())
        // "Home" in the name of a product is a word of a brand phrase, and not a word of the product. A name that says
        // "homemade", "home-made", or "home made" gets no food: the product is not the commercial food of the table.
        val applesauce = arrayOf("en:canned-foods", "en:fruits", "en:compotes", "en:applesauces")
        assertEquals("fk-370", realFood("Applesauce", *applesauce))
        assertEquals("fk-370", realFood("Grandma's Home Applesauce", *applesauce))
        assertNull(realFood("Grandma's Homemade Applesauce", *applesauce))
        assertNull(realFood("Home-Made Applesauce", *applesauce))
        assertNull(realFood("Home Made Applesauce", *applesauce))
        // A typed name still gets the homemade foods, and the name with a category and no tags also.
        assertEquals("fk-670", FoodMatch.named("Aioli", table).key())
        assertEquals("fk-177", FoodMatch.find("Leftover pasta", Category.LEFTOVERS, table)?.id)
        // The words of the row decide. A food of the leftovers is made at home with no home word.
        val made = FoodTable(
            listOf(
                food("t-1", "Ketchup", "commercial", Category.CONDIMENT, "ketchup"),
                food("t-2", "Homemade ketchup", null, Category.CONDIMENT, "ketchup"),
                food("t-3", "Jerky", "homemade", Category.MEAT, "jerky"),
                food("t-4", "Bread", "homemade", Category.BAKERY, "bread", "bakery bread"),
                food("t-5", "Cooked rice", null, Category.LEFTOVERS, "rice"),
            ),
        )
        val ketchup = listOf("en:condiments", "en:sauces", "en:ketchup")
        assertEquals("t-1", FoodMatch.find("Home Kitchen Tomato Ketchup", ketchup, made).key())
        assertNull(FoodMatch.find("Homemade Tomato Ketchup", ketchup, made).key())
        assertNull(FoodMatch.find("Beef Jerky", listOf("en:meats", "en:dried-meats"), made).key())
        assertEquals("t-3", FoodMatch.named("Jerky", made).key())
        // "Bread, homemade" says "homemade". The keyword "bakery bread" is not against that: the row is not the food
        // of a scan, and it is not in a list of a scan.
        assertNull(FoodMatch.find("Crusty Bread", listOf("en:breads"), made).key())
        assertNull(FoodMatch.find("Crusty Bread", emptyList(), made).key())
        assertEquals("t-4", FoodMatch.named("Bread", made).key())
        assertNull(FoodMatch.find("Rice", listOf("en:meals", "en:cooked-rices"), made).key())
    }

    /** Step 2 of the rule: a word that only a tag one level up gives does not select a form. */
    @Test
    fun aWordOfATagOneLevelUpDoesNotSelectAForm() {
        val juices = arrayOf("en:beverages", "en:fruit-juices")
        // "apple juice" is an alias of the juice in cartons (21 days in the pantry) and the name of the fresh
        // squeezed juice (6 days). "fruit" of "en:fruit-juices" describes the juice in cartons only.
        assertEquals(forms("fk-404", "fk-537"), realFood("Apple Juice", *juices, "en:apple-juices"))
        assertEquals(forms("fk-404", "fk-537"), realFood("Apple Juice", *juices))
        assertEquals(forms("fk-404", "fk-537"), realFood("Apfelsaft", *juices, "en:apple-juices"))
        // A word of the name selects the form.
        assertEquals("fk-455", realFood("Orange Juice Carton", *juices, "en:orange-juices"))
        // "uht" comes from a tag that has the head term "milk" of the name: it selects the shelf-stable milk.
        assertEquals("fk-644", realFood("Milk", "en:dairies", "en:milks", "en:uht-milks"))
        // "semi-skimmed milk" is an alias of the plain milk. "en:uht-milks" does not have that term, and "uht" is
        // against the plain milk only.
        assertEquals(forms("fk-27", "fk-644"), realFood("Semi-Skimmed Milk", "en:dairies", "en:milks", "en:uht-milks"))
        // A word of a tag one level up that the two forms have says nothing: "wheat" describes the two flours, and
        // "white" selects. "en:wheat-flours" does not have the alias "white flour" of the name.
        val flours = FoodTable(
            listOf(
                food("t-1", "Flour", "white", Category.BAKING, "flour", "wheat", aliases = listOf("white flour")),
                food("t-2", "Flour", "whole wheat", Category.BAKING, "flour", "wheat", "whole"),
            ),
        )
        assertEquals("t-1", FoodMatch.find("Plain White Flour", listOf("en:flours", "en:wheat-flours"), flours).key())
        assertEquals("t-2", FoodMatch.find("Whole Wheat Flour", listOf("en:flours", "en:wheat-flours"), flours).key())
        assertEquals(forms("t-1", "t-2"), FoodMatch.find("Flour", listOf("en:flours", "en:wheat-flours"), flours).key())
    }

    /** Step 3 of the rule: a longer term of a food that is not permitted names that food. */
    @Test
    fun aLongerTermOfAFoodOfADifferentCategoryGivesNoFood() {
        val mince = FoodTable(
            listOf(
                food("t-1", "Beef", "ground", Category.MEAT, "beef", "ground", aliases = listOf("mince", "beef mince")),
                food("t-2", "Soy meat substitutes", null, Category.OTHER, "soy", aliases = listOf("vegan mince")),
            ),
        )
        assertEquals("t-1", FoodMatch.find("Lean Beef Mince", listOf("en:meats", "en:beef"), mince).key())
        // The tags are wrong: "vegan mince" is an alias of a food of a different category.
        assertNull(FoodMatch.find("Vegan Mince", listOf("en:meats"), mince).key())
        // With the real table, the soy milk of the beverages is not the food "Milk" with the tags of a dairy.
        val plantMilks = setOf("fk-421", "fk-427", "fk-428", "fk-429")
        val later = FoodTable(table.foods.map { if (it.id in plantMilks) it.copy(category = Category.BEVERAGE) else it })
        assertNull(FoodMatch.find("Soya Milk", listOf("en:dairies", "en:milks", "en:uht-milks"), later).key())
        assertEquals("fk-644", FoodMatch.find("Milk", listOf("en:dairies", "en:milks", "en:uht-milks"), later).key())
    }

    /**
     * A food with the values of a row of the shared table after its next change. `spec/foods.json` is the table before
     * that change, so a case that is different with the two tables uses the real table and these rows.
     */
    private fun row(
        id: String,
        name: String,
        subtitle: String?,
        category: Category,
        days: Map<StorageKind, Int>,
        aliases: List<String> = emptyList(),
        keywords: List<String> = emptyList(),
        afterDate: AfterDateClass = AfterDateClass.CHECK,
    ) = Food(id, name, subtitle, category, keywords, days, aliases = aliases, afterDate = afterDate)

    /** Step 2 of the rule: a form tag completes a term only when the name is not against it. */
    @Test
    fun aFormTagDoesNotCompleteATermAgainstTheName() {
        // The later table has "canned soup" as a keyword of the canned goods, and not as an alias.
        val later = FoodTable(
            listOf(
                row("fk-142", "Canned chicken", null, Category.CANNED, mapOf(StorageKind.PANTRY to 1825), keywords = listOf("canned chicken", "chicken", "canned", "can")),
                row(
                    "fk-372", "Canned goods", "low acid (such as meat, poultry, fish, gravy, stew, soups, beans, carrots, corn, pasta, peas, potatoes, spinach)",
                    Category.CANNED, mapOf(StorageKind.PANTRY to 730),
                    aliases = listOf("canned beans", "baked beans", "tinned beans", "canned black beans"),
                    keywords = listOf("canned goods", "canned", "can", "goods", "soups", "soup", "beans", "bean", "canned soup", "tinned soup"),
                ),
                row("fk-193", "Soup, stews", null, Category.MEALS, mapOf(StorageKind.FRIDGE to 3), listOf("stew", "curry", "fresh soup"), listOf("soup", "stews", "stew"), AfterDateClass.STRICT),
                row("fk-113", "Chicken", "whole", Category.MEAT, mapOf(StorageKind.FRIDGE to 1), keywords = listOf("chicken", "whole"), afterDate = AfterDateClass.STRICT),
            ),
        )
        for (foods in listOf(table, later)) {
            fun foodOf(name: String, vararg tags: String) = FoodMatch.find(name, tags.toList(), foods).key()
            // The product is a soup. "Canned chicken" (1825 days) is not its food: the real table has the alias "canned
            // soup" of a second food, and the later table has "soups" in the subtitle of the canned goods (step 10).
            assertNull(foodOf("Canned Chicken Soup", "en:canned-foods", "en:meals", "en:soups"))
            assertEquals("fk-142", foodOf("Canned Chicken", "en:canned-foods"))
            // "canned" and "en:chickens" are the name "Canned chicken". "Fresh" in the name is against "canned".
            assertNull(foodOf("Fresh Chicken", "en:meats", "en:canned-foods", "en:chickens"))
            assertNull(foodOf("Fresh Black Beans", "en:canned-foods", "en:black-beans"))
            // The name has a term of a second food: a curry in a can is not the canned chicken.
            assertNull(foodOf("Chicken Curry", "en:canned-foods", "en:chickens"))
        }
        // With no word against it, the form tag completes the term.
        assertEquals(forms("fk-142"), FoodMatch.find("Pollo al natural", listOf("en:canned-foods", "en:chickens"), later).key())
        // The words after "in" give the liquid or the sauce that the food is in. They are not a second food: the
        // sardines in olive oil are the canned sardines, and the olive oil is not against them.
        val fish = FoodTable(
            listOf(
                row("fk-619", "Seafood", "canned", Category.CANNED, mapOf(StorageKind.PANTRY to 365), listOf("canned sardines", "tinned sardines"), listOf("seafood", "canned")),
                row("fk-231", "Olive oil", null, Category.BAKING, mapOf(StorageKind.PANTRY to 180), keywords = listOf("olive oil", "oil")),
                row("fk-372", "Canned goods", "low acid", Category.CANNED, mapOf(StorageKind.PANTRY to 730), listOf("canned soup"), listOf("canned", "goods", "soup")),
            ),
        )
        val sardines = listOf("en:canned-foods", "en:seafood", "en:fishes", "en:canned-fishes", "en:sardines")
        assertEquals("fk-619", FoodMatch.find("Sardines in Olive Oil", sardines, fish).key())
        assertEquals(forms("fk-619"), FoodMatch.find("Sardinen", sardines, fish).key())
        // A term of a second food before "in" stays against the food of the tags.
        assertNull(FoodMatch.find("Olive Oil Sardines Soup", sardines, fish).key())
        assertEquals("fk-372", FoodMatch.find("Black Beans", listOf("en:canned-foods", "en:black-beans"), later).key())
        assertEquals(forms("fk-373"), realFood("Pomodori pelati", "en:canned-foods", "en:vegetables", "en:tomatoes"))
    }

    /** Step 9 of the rule: a food that states a form in its name or its subtitle needs that form from the product. */
    @Test
    fun aFoodThatStatesAFormNeedsThatFormFromTheProduct() {
        val pizza = arrayOf("en:meals", "en:pizzas")
        // "Pizza, frozen" (360 days in the freezer) is the only pizza of the meals. A chilled pizza has the same words:
        // the food is not the result by itself. The subtitle states the form, and the person confirms it (step 15).
        assertEquals(forms("fk-571"), realFood("Pizza Margherita", *pizza))
        // A word for the fridge section is against the frozen pizza: nothing, and no list.
        assertNull(realFood("Chilled Pizza Margherita", *pizza))
        assertNull(realFood("Pizza Margherita Fresca", *pizza))
        assertNull(realFood("Fresh Pizza Margherita", *pizza))
        assertNull(realFood("Refrigerated Pizza", *pizza))
        // A form tag, a specific tag, and a word of the name state the form. "Margherita" is the last word, and the
        // app does not know it: the person confirms the food (step 16). "Pizza" alone gets the food.
        assertEquals("fk-571", realFood("Pizza", *pizza, "en:frozen-foods"))
        assertEquals(forms("fk-571"), realFood("Pizza Margherita", *pizza, "en:frozen-foods"))
        assertEquals(forms("fk-571"), realFood("Pizza Margherita", *pizza, "en:frozen-pizzas"))
        assertEquals(forms("fk-571"), realFood("Frozen Pizza Margherita", *pizza))
        // "Lentils, dried" (365 days in the pantry). Cooked lentils and lentils in a can have the same words.
        val lentils = arrayOf("en:legumes-and-their-products", "en:lentils")
        assertEquals(forms("fk-334"), realFood("Lentils", *lentils))
        assertEquals(forms("fk-334"), realFood("Green Lentils", *lentils))
        // Cooked lentils, lentils that are ready to eat, and lentils in a liquid are not the dried lentils: nothing,
        // and no list. A tag for dried lentils does not give the food to a name that is against it.
        assertNull(realFood("Cooked Lentils", *lentils))
        assertNull(realFood("Ready-to-Eat Lentils", *lentils))
        assertNull(realFood("Ready to eat lentils"))
        assertNull(realFood("Lentils in Brine", *lentils))
        assertNull(realFood("Lentils in Water", *lentils))
        assertNull(realFood("Lentils in Brine"))
        assertNull(realFood("Lentils in Brine", *lentils, "en:dried-lentils"))
        assertNull(realFood("Ready-to-Eat Lentils", *lentils, "en:dried-lentils"))
        // A name that itself states "dried" is not against the dried food.
        assertEquals(realFood("Dried Apricots", "en:dried-fruits", "en:dried-apricots"), realFood("Ready to Eat Dried Apricots", "en:dried-fruits", "en:dried-apricots"))
        assertEquals(forms("fk-379"), realFood("Ready to Eat Dried Apricots", "en:dried-fruits", "en:dried-apricots"))
        assertEquals("fk-334", realFood("Dried Green Lentils", *lentils))
        assertEquals("fk-334", realFood("Dry Lentils", *lentils))
        assertEquals(forms("fk-334"), realFood("Linsen", *lentils, "en:dried-lentils"))
        // "Pasta, dry": "en:dry-pastas" states the form.
        assertEquals(forms("fk-335"), realFood("Durum Wheat Pasta", "en:pastas"))
        assertEquals("fk-335", realFood("Durum Wheat Pasta", "en:pastas", "en:dry-pastas"))
        // "Milk, shelf-stable": "UHT" in a tag or in the name states the form.
        assertEquals(forms("fk-644"), realFood("H-Milch", "en:dairies", "en:milks", "en:uht-milks"))
        assertEquals("fk-644", realFood("UHT Milk", "en:dairies", "en:milks"))
        // "Bacon, fully cooked" has the class "strict" and days for the pantry only (180): it is a shelf-stable food,
        // and "cooked" does not state that form.
        assertNull(realFood("Cooked Crispy Bacon", "en:meats", "en:cooked-bacons"))
        assertNull(realFood("Cooked Bacon", "en:meats", "en:bacons"))
        // A typed name with no suggestion obeys the same rule. The person selects the food from the suggestions.
        assertNull(FoodMatch.named("Lentils", table).key())
        assertNull(FoodMatch.named("Pizza", table).key())
        assertNull(FoodMatch.named("Pasta", table).key())
        assertEquals("fk-334", FoodSuggestions.find("Lentils", emptyList(), table).filterIsInstance<Suggestion.OfFood>().first().food.id)

        // The rows of the later table, with their aliases.
        val later = FoodTable(
            listOf(
                row("fk-334", "Lentils", "dried", Category.GRAINS, mapOf(StorageKind.PANTRY to 365), listOf("dried lentils", "dry lentils", "red lentils", "green lentils"), listOf("lentils", "dried")),
                row(
                    "fk-338", "Rice", "white or wild, dry; not cooked or microwave", Category.GRAINS, mapOf(StorageKind.PANTRY to 730),
                    listOf("white rice", "basmati rice"), listOf("rice", "white", "wild", "dry"),
                ),
                row("fk-178", "Cooked rice", null, Category.LEFTOVERS, mapOf(StorageKind.FRIDGE to 4), listOf("leftover rice"), listOf("rice"), AfterDateClass.STRICT),
                row(
                    "fk-348", "Ketchup, cocktail, or chili sauce", "commercial, shelf-stable", Category.CONDIMENT, mapOf(StorageKind.PANTRY to 365),
                    listOf("ketchup", "tomato ketchup"), listOf("ketchup", "sauce", "commercial"),
                ),
                row("cf-4", "Iced tea", "bottled or canned, shelf-stable", Category.BEVERAGE, emptyMap(), listOf("ice tea"), listOf("iced tea")),
                row("t-1", "Cheese", "hard such as smoked gouda", Category.DAIRY, mapOf(StorageKind.FRIDGE to 180), keywords = listOf("cheese", "hard", "gouda")),
            ),
        )
        fun later(name: String, vararg tags: String) = FoodMatch.find(name, tags.toList(), later).key()
        // An alias with no word for the form does not state the form: lentils in a can are green lentils also.
        assertNull(FoodMatch.named("Lentils", later).key())
        assertNull(FoodMatch.named("Green Lentils", later).key())
        assertEquals("fk-334", FoodMatch.named("Dried lentils", later).key())
        assertEquals("fk-334", FoodMatch.named("Dry lentils", later).key())
        // The words identify the dry rice, and only the form is missing: the person confirms it (step 15). Cooked
        // rice is not that food: nothing, and no list.
        val rices = arrayOf("en:cereals-and-their-products", "en:rices", "en:basmati-rices")
        assertEquals(forms("fk-338"), later("Pure Basmati Rice", *rices))
        assertEquals("fk-338", later("Dry Basmati Rice", *rices))
        assertNull(later("Cooked Basmati Rice", *rices))
        assertNull(later("Microwave Basmati Rice", *rices))
        // "leftover" states "cooked", and a negated word states nothing: the dry rice does not require "cooked".
        assertEquals("fk-178", FoodMatch.named("Leftover rice", later).key())
        assertEquals("fk-178", FoodMatch.named("Cooked rice", later).key())
        // The table cannot show that a ketchup has only one form, so the rule has no exception: the ketchup is not
        // the result by itself. A scan gets the list of that one food, and the label shows "shelf-stable".
        assertEquals(forms("fk-348"), later("Tomato Ketchup", "en:condiments", "en:sauces", "en:ketchup"))
        assertNull(later("Chilled Tomato Ketchup", "en:condiments", "en:sauces", "en:ketchup"))
        assertNull(FoodMatch.named("Ketchup", later).key())
        // One of two words with "or" between them is not a required form: "bottled or canned". The product states
        // "shelf-stable" with "long life". With no word for that form, the person confirms it (step 15).
        assertEquals(forms("cf-4"), later("Ice Tea Peach", "en:beverages", "en:iced-teas"))
        assertEquals(forms("cf-4"), later("Long Life Ice Tea Peach", "en:beverages", "en:iced-teas"))
        // A word after "such as" is an example, and not a required form.
        assertEquals("t-1", later("Hard Cheese", "en:dairies", "en:cheeses"))
    }

    /** The words of one form are one vocabulary for the stated and for the negated words, in the name and in the tags. */
    @Test
    fun theWordsOfAFormAreOneVocabularyForStatedAndNegatedWords() {
        // "Pasta, dry" (730 days): "not dried" and "not dry" are against the food.
        assertNull(FoodMatch.named("Pasta not dried", table).key())
        assertNull(FoodMatch.named("Pasta not dry", table).key())
        assertNull(realFood("Pasta not dried", "en:pastas", "en:dry-pastas"))
        assertEquals("fk-335", realFood("Dried Pasta", "en:pastas"))
        // "tinned" is "canned". A negated word does not select the form that stays: a fresh tuna is "not tinned" also.
        assertEquals("fk-618", realFood("Tinned Tuna", "en:canned-foods", "en:seafood", "en:fishes", "en:tunas"))
        assertNull(FoodMatch.named("Tuna not tinned", table).key())
        assertNull(FoodMatch.named("Tuna not canned", table).key())
        // The name negates the form that a tag states.
        assertNull(realFood("Pizza Not Frozen", "en:meals", "en:pizzas", "en:frozen-foods"))
        assertNull(realFood("Pizza Not Frozen", "en:meals", "en:pizzas", "en:frozen-pizzas"))
        // "fresh" in a tag is against "dry" in the name.
        assertEquals("fk-332", realFood("Fresh pasta", "en:pastas", "en:fresh-pastas"))
        assertNull(realFood("Dry pasta", "en:pastas", "en:fresh-pastas"))
        val later = FoodTable(
            listOf(
                row("fk-332", "Fresh pasta", null, Category.GRAINS, mapOf(StorageKind.FRIDGE to 1), listOf("chilled pasta"), listOf("fresh pasta", "pasta"), AfterDateClass.STRICT),
                row("fk-335", "Pasta", "dry, without eggs", Category.GRAINS, mapOf(StorageKind.PANTRY to 730), listOf("dry pasta", "dried pasta"), listOf("pasta", "dry", "eggs", "egg")),
            ),
        )
        assertNull(FoodMatch.find("Dry pasta", listOf("en:pastas", "en:fresh-pastas"), later).key())
        assertEquals("fk-335", FoodMatch.find("Dry pasta", listOf("en:pastas", "en:dry-pastas"), later).key())
        assertNull(FoodMatch.named("Pasta not dried", later).key())
    }

    /** Step 2 of the rule: the order of the tags has no effect, and a tag for an ingredient gives no food. */
    @Test
    fun theOrderOfTheTagsHasNoEffectAndATagForAnIngredientGivesNoFood() {
        fun <T> orders(list: List<T>): List<List<T>> =
            if (list.size <= 1) listOf(list) else list.flatMap { first -> orders(list - first).map { listOf(first) + it } }
        fun inEachOrder(name: String, vararg tags: String) = orders(tags.toList()).mapTo(HashSet()) { FoodMatch.find(name, it, table).key() }
        // Two specific tags for two foods, and a name that has no term of a food.
        assertEquals(setOf(null), inEachOrder("Bon Délice", "en:meals", "en:tofu", "en:fresh-pastas"))
        assertEquals(setOf(null), inEachOrder("Bon Délice", "en:dairies", "en:butters", "en:tofu"))
        assertEquals(setOf(null), inEachOrder("Würstchen", "en:meats", "en:sausages", "en:hot-dogs"))
        assertEquals(setOf(forms("fk-404", "fk-537")), inEachOrder("Apfelsaft", "en:beverages", "en:fruit-juices", "en:apple-juices"))
        // The name and one clear tag agree on a food.
        assertEquals(setOf("fk-98"), inEachOrder("Hot Dogs", "en:meats", "en:sausages", "en:hot-dogs"))
        assertEquals(setOf("fk-1"), inEachOrder("Butter", "en:dairies", "en:butters", "en:tofu"))
        // One tag has the words of the other tag: the tags are about one food.
        assertEquals(setOf(forms("fk-644")), inEachOrder("H-Milch", "en:dairies", "en:milks", "en:uht-milks"))
        assertEquals(setOf(forms("fk-27")), inEachOrder("Vollmilch 3,5% Fett", "en:dairies", "en:milks", "en:whole-milks"))
        assertEquals(setOf(forms("fk-27", "fk-644")), inEachOrder("Lait Demi-Écrémé UHT", "en:dairies", "en:milks", "en:uht-milks", "en:semi-skimmed-milks"))
        // A tag one level up: "Fatty fish" has the word "tuna", and "en:fermented-milk-products" is a group of products.
        assertEquals(setOf(forms("fk-618")), inEachOrder("Thon au naturel", "en:canned-foods", "en:fatty-fishes", "en:tunas"))
        assertEquals(setOf(forms("fk-33")), inEachOrder("Joghurt Natur", "en:dairies", "en:fermented-milk-products", "en:yogurts"))
        // A tag for a food that the product is not in the form of is not a tag for a different food.
        assertEquals(setOf(forms("fk-373")), inEachOrder("Pesche sciroppate", "en:canned-foods", "en:canned-fruits", "en:peaches"))

        // A brand name with the tag for the tofu alone gets the tofu as the one food to confirm.
        assertEquals(forms("fk-168"), realFood("Bon Délice", "en:tofu"))
        assertEquals(forms("fk-168"), realFood("Bon Délice", "en:plant-based-foods", "en:tofu"))
        // A ready meal, a baby food, and a dietary supplement: the tag is for an ingredient.
        assertNull(realFood("Supreme Pork and Tofu Dinner", "en:meals", "en:tofu"))
        assertNull(realFood("Beef Lasagne", "en:meals", "en:fresh-pastas"))
        assertNull(realFood("Ravioli Ricotta e Spinaci", "en:meals", "en:pasta-dishes", "en:stuffed-pastas", "en:fresh-pastas", "en:ravioli"))
        assertNull(realFood("Organic Tofu Baby Purée", "en:baby-foods", "en:tofu"))
        assertNull(realFood("Organic Tofu", "en:baby-foods", "en:tofu"))
        assertNull(realFood("Calcium Tofu Capsules", "en:dietary-supplements", "en:tofu"))
        // The name has a term of a second food, and the food comes from a tag of a different category.
        assertNull(realFood("Supreme Pork and Tofu Dinner", "en:tofu"))
        assertNull(realFood("Country Crisp Strawberry Granola", "en:breakfast-cereals", "en:granolas"))
        // The category of the tags is "strict": no food of a different category.
        val tofu = checkNotNull(table.food("fk-168"))
        assertEquals(false, ProductCategories.permitsOutside(listOf("en:meats"))(tofu))
        assertEquals(false, ProductCategories.permitsOutside(listOf("en:meals"))(tofu))
        assertEquals(false, ProductCategories.permitsOutside(listOf("en:baby-foods"))(tofu))
        assertEquals(true, ProductCategories.permitsOutside(listOf("en:plant-based-foods"))(tofu))
        assertEquals(true, ProductCategories.permitsOutside(listOf("en:legumes-and-their-products"))(tofu))
        // A product of a root gets only a food with a word of the tag of the root.
        assertEquals(false, checkNotNull(ProductCategories.permits(listOf("en:baby-foods")))(tofu))
        assertEquals(false, checkNotNull(ProductCategories.permits(listOf("en:dietary-supplements")))(tofu))
        val babyFood = row("fk-364", "Baby food, strained fruit", null, Category.OTHER, emptyMap(), listOf("baby food"), listOf("fruit", "apple"))
        assertEquals(true, checkNotNull(ProductCategories.permits(listOf("en:baby-foods")))(babyFood))
    }

    /** Step 11 of the rule: a word for a preparation or for a substitute is against a food that does not have the word. */
    @Test
    fun aWordForAPreparationOrASubstituteIsAgainstAFoodThatDoesNotHaveIt() {
        val potatoes = arrayOf("en:plant-based-foods", "en:vegetables", "en:potatoes")
        assertEquals("fk-297", realFood("Baking Potatoes", *potatoes))
        // The whole potatoes keep for 30 days in the pantry. A mashed potato is a different food.
        assertNull(realFood("Mashed Potato", "en:vegetables", "en:mashed-potatoes"))
        assertNull(realFood("Mashed Potato", *potatoes))
        assertNull(realFood("Baked Potato", *potatoes))
        // The word is in a specific tag that has a term of the food.
        assertNull(realFood("Kartoffeln", *potatoes, "en:mashed-potatoes"))
        assertEquals(forms("fk-297"), realFood("Kartoffeln", *potatoes))
        assertNull(realFood("Fried Onions", "en:plant-based-foods", "en:vegetables", "en:onions"))
        assertNull(realFood("Marinated Chicken Thighs", "en:meats", "en:poultries", "en:chickens"))
        // A substitute is not the food.
        val hotDogs = arrayOf("en:meats", "en:hot-dogs")
        assertEquals("fk-98", realFood("Hot Dogs", *hotDogs))
        assertNull(realFood("Vegan Hot Dogs", *hotDogs))
        assertNull(realFood("Vegetarian Hot Dogs", *hotDogs))
        assertNull(realFood("Plant-Based Hot Dogs", *hotDogs))
        assertNull(realFood("Meat-Free Hot Dogs", *hotDogs))
        assertNull(realFood("Hot Dogs", *hotDogs, "en:vegetarian-hot-dogs"))
        assertNull(realFood("Dairy Free Butter", "en:dairies", "en:butters"))
        assertNull(realFood("Cheese Flavour Crisps", "en:snacks", "en:crisps", "en:potato-crisps"))
        assertNull(FoodMatch.find("Greek Style Yogurt", Category.DAIRY, foods))
        // The margarine of this table does not have "plant-based". The later table has the alias "plant-based spread".
        val spread = arrayOf("en:fats", "en:spreads", "en:margarines")
        assertNull(realFood("Original Plant-Based Spread", *spread))
        val later = FoodTable(listOf(row("fk-26", "Margarine", null, Category.DAIRY, mapOf(StorageKind.FRIDGE to 180), listOf("plant-based spread"), listOf("margarine"))))
        assertEquals("fk-26", FoodMatch.find("Original Plant-Based Spread", spread.toList(), later).key())
        // A food that has the word stays the result. A word for a form is not against a food that states the form.
        assertEquals("fk-372", realFood("Baked Beans", "en:canned-foods", "en:canned-legumes", "en:baked-beans"))
        assertEquals("fk-141", realFood("Cooked Chicken", "en:meats", "en:poultries", "en:chickens"))
        assertEquals("fk-27", FoodMatch.find("Strawberry Flavoured Milk", Category.DAIRY, foods)?.id)

        // A name that says "homemade" is not the commercial food. "Homestyle" and "Home" are words of a brand phrase.
        val mayonnaise = arrayOf("en:condiments", "en:sauces", "en:mayonnaises")
        assertEquals("fk-350", realFood("Mayonnaise", *mayonnaise))
        assertEquals("fk-350", realFood("Homestyle Mayonnaise", *mayonnaise))
        assertNull(realFood("Homemade Mayonnaise", *mayonnaise))
        assertNull(realFood("Home-Made Mayonnaise", *mayonnaise))
        assertNull(realFood("Home Made Mayonnaise", *mayonnaise))
        // The word for "homemade" in the language of the name: French, German, Spanish, and Italian.
        assertNull(realFood("Mayonnaise maison", *mayonnaise))
        assertNull(realFood("Hausgemachte Mayonnaise", *mayonnaise))
        assertNull(realFood("Mayonesa casera", *mayonnaise))
        assertNull(realFood("Maionese casalinga", *mayonnaise))
        assertEquals(forms("fk-313"), realFood("Home Chips", "en:frozen-foods", "en:chips-and-fries", "en:fries"))

        // A tag selects a food through a complete term. "en:dips" is the name "Dips" of "Dips, sour cream based" in this
        // table: with a name in a different language, no word of the subtitle is stated, and there is no food.
        assertNull(realFood("Taramasalata", "en:dips"))
        assertNull(realFood("Baba Ganoush", "en:condiments", "en:sauces", "en:dips"))
        // A tag that has an alias of a food names the food itself, and the subtitle is then no condition: the later
        // table has the alias "frozen fried potatoes" of the frozen potato products.
        val fries = FoodTable(
            listOf(
                row(
                    "fk-313", "Frozen potato products", "fries, hashbrowns, tater tots", Category.PRODUCE, mapOf(StorageKind.FREEZER to 360),
                    listOf("fries", "oven chips", "frozen fried potatoes"), listOf("frozen potato products", "fries", "hashbrowns", "tater tots"),
                ),
            ),
        )
        assertEquals(forms("fk-313"), FoodMatch.find("Home Chips Straight Cut", listOf("en:frozen-foods", "en:frozen-fried-potatoes"), fries).key())
        assertNull(FoodMatch.find("Home Chips Straight Cut", listOf("en:fried-potatoes"), fries).key())
        // After a change of the name of that food, "dips" is one general word of a longer name, and the tag gives nothing.
        val dips = FoodTable(listOf(row("fk-16", "Sour cream dip", null, Category.DAIRY, mapOf(StorageKind.FRIDGE to 14), keywords = listOf("dips", "dip", "sour", "cream"))))
        assertNull(FoodMatch.find("Taramasalata", listOf("en:dips"), dips).key())
        assertNull(FoodMatch.find("Taramasalata", listOf("en:dairies", "en:dips"), dips).key())
        assertEquals("fk-16", FoodMatch.find("Sour Cream Dip", listOf("en:dairies", "en:dips"), dips).key())
    }

    /** [FoodMatch.stem]: a singular word with "s" at its end stays, and a plural with "ves" is the word with "f". */
    @Test
    fun aSingularWithSStaysAndAPluralWithVesIsTheWordWithF() {
        assertEquals("leaf", FoodMatch.stem("leaves"))
        assertEquals("leaf", FoodMatch.stem("leaf"))
        // "leave" is a different word.
        assertEquals("leave", FoodMatch.stem("leave"))
        assertEquals("loaf", FoodMatch.stem("loaves"))
        assertEquals("half", FoodMatch.stem("halves"))
        assertEquals("olive", FoodMatch.stem("olives"))
        assertEquals("clove", FoodMatch.stem("cloves"))
        assertEquals("hummus", FoodMatch.stem("hummus"))
        assertEquals("asparagus", FoodMatch.stem("asparagus"))
        assertEquals("couscous", FoodMatch.stem("couscous"))
        // A plural with "is" loses its "s": "kiwis" is "kiwi".
        assertEquals("kiwi", FoodMatch.stem("kiwis"))
        // "bass" is not a plural, "lentils" is "lentil", and "molasses" is one word that is no second word.
        assertEquals("bass", FoodMatch.stem("bass"))
        assertEquals(FoodMatch.stem("lentil"), FoodMatch.stem("lentils"))
        assertEquals("molass", FoodMatch.stem("molasses"))
        assertEquals(false, FoodMatch.stem("molasses") == FoodMatch.stem("molar"))
        // "bay leaves" is the alias "bay leaf".
        val herbs = FoodTable(listOf(row("t-1", "Bay leaf", null, Category.BAKING, mapOf(StorageKind.PANTRY to 730), keywords = listOf("bay leaf"))))
        assertEquals("t-1", FoodMatch.named("Bay leaves", herbs).key())
    }

    /** Step 13 of the rule (ADR 0019 in the cvkefridge repository): a match gives one food, a list of forms, or nothing. */
    @Test
    fun aMatchGivesOneFoodAListOfFormsOrNothing() {
        val eggs = listOf("en:eggs")
        // One food: the words select the form.
        assertEquals(FoodChoice.One(checkNotNull(table.food("fk-21"))), FoodMatch.find("Free Range Large Eggs", eggs + "en:chicken-eggs", table))
        // A list of forms: the words fit three forms of the eggs equally. A list is not a food.
        val forms = FoodMatch.find("Large Eggs", eggs, table)
        assertEquals(listOf("fk-21", "fk-22", "fk-23"), forms.forms.map { it.id })
        assertNull(forms.food)
        // Nothing: two foods in the name, and a name with no food of the table.
        assertEquals(FoodChoice.None, FoodMatch.find("Pork Sausages", listOf("en:meats"), table))
        assertEquals(FoodChoice.None, FoodMatch.find("Nutella", listOf("en:spreads"), table))
        // The typed name has the same three results.
        assertEquals(FoodChoice.One(checkNotNull(table.food("fk-1"))), FoodMatch.named("Butter", table))
        assertEquals(forms("fk-21", "fk-22", "fk-23"), FoodMatch.named("Egg", table).key())
        assertEquals(forms("fk-3", "fk-5"), FoodMatch.named("Cheddar", table).key())
        assertEquals(FoodChoice.None, FoodMatch.named("Tesco yoghurt", table))
        // A list has not more than 4 foods. The table has more hams and more cheeses: the result is nothing.
        assertNull(realFood("Ham", "en:meats-and-their-products", "en:prepared-meats", "en:hams"))
        assertNull(FoodMatch.named("Ham", table).key())
        assertNull(FoodMatch.named("Cheese", table).key())
        // The words that fit some forms better give only these forms: the four hams that are fresh and uncooked.
        assertEquals(forms("fk-94", "fk-95", "fk-96", "fk-677"), FoodMatch.named("Uncooked fresh ham", table).key())
        assertNull(FoodMatch.named("Fresh ham", table).key())
    }

    /** Step 13 of the rule: the list is in the order of the table, and a row that the words contradict is not in it. */
    @Test
    fun aListOfFormsIsInTheOrderOfTheTableAndHasNoContradictedForm() {
        val spread = listOf(
            row("t-1", "Hummus", "commercial, pasteurized", Category.MEALS, mapOf(StorageKind.FRIDGE to 90), keywords = listOf("hummus")),
            row("t-2", "Hummus", "homemade", Category.MEALS, mapOf(StorageKind.FRIDGE to 5), keywords = listOf("hummus")),
            row("t-3", "Hummus", "traditional, not pasteurized", Category.MEALS, mapOf(StorageKind.FRIDGE to 7), keywords = listOf("hummus")).copy(common = true),
            row("t-4", "Hummus", "frozen", Category.MEALS, mapOf(StorageKind.FREEZER to 180), keywords = listOf("hummus")),
        )
        val tags = listOf("en:meals", "en:hummus")
        fun typed(name: String, foods: List<Food>) = FoodMatch.named(name, FoodTable(foods)).key()
        fun scanned(name: String, foods: List<Food>, vararg more: String) = FoodMatch.find(name, tags + more, FoodTable(foods)).key()
        // The order is the order of the table. The days, `common`, and the place of a food in the list have no effect.
        assertEquals(forms("t-1", "t-2", "t-3", "t-4"), typed("Hummus", spread))
        assertEquals(forms("t-4", "t-3", "t-2", "t-1"), typed("Hummus", spread.reversed()))
        // A scanned product is not the homemade food: that row is not in the list of a scan.
        assertEquals(forms("t-1", "t-3", "t-4"), scanned("Hummus", spread))
        assertEquals(forms("t-4", "t-3", "t-1"), scanned("Hummus", spread.reversed()))
        // A negated word of the name is against a row: "not pasteurized" removes the pasteurized hummus.
        assertEquals(forms("t-2", "t-3", "t-4"), typed("Hummus not pasteurized", spread))
        // A product in a form is not a row that is not in that form: the frozen hummus is the one food.
        assertEquals("t-4", scanned("Hummus", spread, "en:frozen-foods"))
        // The name negates the form that a tag states: nothing, and not a list of the other rows.
        assertNull(scanned("Hummus Not Frozen", spread, "en:frozen-foods"))
        // A word for a substitute or a preparation is against each row: nothing, and not a list.
        assertNull(scanned("Hummus Flavour Crisps", spread))
        assertNull(typed("Roasted Hummus", spread))
        // More than 4 rows fit: nothing.
        val fifth = row("t-5", "Hummus", "with oil", Category.MEALS, mapOf(StorageKind.FRIDGE to 7), keywords = listOf("hummus"))
        assertNull(typed("Hummus", spread + fifth))
        // One row fits, and the words do not state the form that it requires. A typed name gets nothing: the
        // suggestions show the food. A scan with tags gets the list of that one food (step 15), and never the food.
        assertNull(typed("Hummus", listOf(spread[3])))
        assertEquals(forms("t-4"), scanned("Hummus", listOf(spread[3])))
        assertEquals("t-4", scanned("Frozen hummus", listOf(spread[3])))
        // A word against the form gives nothing, and not that list.
        assertNull(scanned("Chilled hummus", listOf(spread[3])))
        assertNull(scanned("Hummus not frozen", listOf(spread[3])))
    }

    /** Step 14 of the rule: a scanned product with no tags gets a list from its name, also of one food, and never a food. */
    @Test
    fun aScanWithNoTagsGetsAListFromItsNameAndNeverAFood() {
        // The name identifies one food: the list has that food, and the person must select it.
        assertEquals(forms("fk-1"), realFood("Salted Butter"))
        assertEquals(forms("fk-1"), realFood("Butter"))
        // The name fits several forms: the list has them.
        assertEquals(forms("fk-3", "fk-5"), realFood("Mature Cheddar"))
        assertEquals(forms("fk-164", "fk-165", "fk-166", "fk-167"), realFood("Smoked Salmon"))
        // The list shows the subtitle, so the name does not need to state the form that the food requires.
        assertEquals(forms("fk-571"), realFood("Pizza Margherita"))
        // Nothing: two foods in the name, more than 4 forms, a name that says "homemade", and no food of the table.
        assertNull(realFood("Chicken in Jelly Cat Food"))
        assertNull(realFood("Milk Chocolate"))
        assertNull(realFood("Ham"))
        assertNull(realFood("Homemade Butter"))
        assertNull(realFood("Nutella"))
        // A food that a person makes at home is not in the list of a scan. The typed name gets it.
        assertNull(realFood("Aioli"))
        assertEquals("fk-670", FoodMatch.named("Aioli", table).key())
        // The words after "in" give the liquid or the sauce. A name with no term before "in" gets no list: the
        // chickpeas in water are not the bottled water (fk-413). "Almonds in shell" has the term before "in".
        assertEquals("fk-413", FoodMatch.named("Water", table).key())
        assertNull(realFood("Chickpeas in Water"))
        assertEquals(forms("fk-437"), realFood("Almonds in shell"))
        // Tags that give no category are tags of a product that the table does not have: there is no list.
        assertNull(realFood("Chicken in Jelly Cat Food", "en:pet-food", "en:cat-food"))
        assertNull(realFood("Butter", "en:pet-food"))
        // The scan has the forms as its choices, and no food and no category.
        val butter = ScannedFoods.found("1", product("Salted Butter"), table, hints)
        assertEquals(Triple(null, null, listOf("fk-1")), Triple(butter.foodId, butter.category, butter.choices))
        val cheddar = ScannedFoods.found("1", product("Mature Cheddar", categories = listOf("en:dairies", "en:cheeses", "en:cheddar-cheese")), table, hints)
        assertEquals(Triple(null, "dairy", listOf("fk-3", "fk-5")), Triple(cheddar.foodId, cheddar.category, cheddar.choices))
        val eggs = ScannedFoods.found("1", product("Free Range Large Eggs", categories = listOf("en:eggs", "en:chicken-eggs")), table, hints)
        assertEquals(Triple("fk-21", "dairy", emptyList<String>()), Triple(eggs.foodId, eggs.category, eggs.choices))
    }

    /** Step 7 of the rule: an open list of examples ("etc.") gives kinds of a food with the same name. */
    @Test
    fun anAliasFitsAFormWithAnOpenListOfExamplesOfTheSameFood() {
        // The rows of the later table: "comte" and "gouda" are aliases of the hard cheese (180 days).
        val later = FoodTable(
            listOf(
                row(
                    "fk-3", "Cheese", "hard such as cheddar, swiss, block parmesan", Category.DAIRY, mapOf(StorageKind.FRIDGE to 180),
                    listOf("cheddar", "gouda", "comte", "comté", "hard cheese"), listOf("cheese", "hard", "cheddar", "swiss", "block", "parmesan"), AfterDateClass.STRICT,
                ),
                row(
                    "fk-5", "Cheese", "shredded; cheddar, mozzarella, etc.", Category.DAIRY, mapOf(StorageKind.FRIDGE to 30),
                    listOf("grated cheese", "shredded cheese"), listOf("cheese", "shredded", "cheddar", "mozzarella"), AfterDateClass.STRICT,
                ),
                row(
                    "fk-7", "Cheese", "soft such as brie, bel paese, goat", Category.DAIRY, mapOf(StorageKind.FRIDGE to 7),
                    listOf("brie", "feta", "mozzarella"), listOf("cheese", "soft", "brie", "goat"), AfterDateClass.STRICT,
                ),
                row("fk-374", "Cereal", "ready-to-eat", Category.GRAINS, mapOf(StorageKind.PANTRY to 180), listOf("cornflakes"), listOf("cereal", "ready", "eat")),
                row("fk-375", "Cereal", "cook before eating (oatmeal, etc.)", Category.GRAINS, mapOf(StorageKind.PANTRY to 360), listOf("porridge"), listOf("cereal", "cook", "oatmeal")),
            ),
        )
        fun later(name: String, vararg tags: String) = FoodMatch.find(name, tags.toList(), later).key()
        val cheeses = arrayOf("en:dairies", "en:cheeses")
        // "râpé" is "grated" in French, and "Scheiben" is "slices" in German ([FoodMatch] has these words). The
        // grated comté is the shredded cheese, and not the cheese in a block (180 days). The table has no gouda in
        // slices: the block and the shredded cheese are not offered for it.
        assertEquals("fk-5", later("Comté râpé", *cheeses, "en:comte"))
        assertNull(later("Gouda Scheiben", *cheeses, "en:goudas"))
        assertNull(later("Gouda Slices", *cheeses, "en:goudas"))
        // A word that the app does not know selects no form: the shredded cheese gives kinds of the hard cheese.
        assertEquals(forms("fk-3", "fk-5"), later("Gouda Jung", *cheeses, "en:goudas"))
        assertEquals(forms("fk-3", "fk-5"), FoodMatch.named("Gouda", later).key())
        assertEquals(forms("fk-5", "fk-7"), later("Greek Feta", *cheeses))
        // An alias with a word that describes its own form only does not fit the shredded cheese: "brie" is in the
        // subtitle of the soft cheese.
        assertEquals(forms("fk-7"), later("Brie de Meaux", *cheeses, "en:brie"))
        // A word of the description selects the form.
        assertEquals("fk-3", later("Gouda Block", *cheeses))
        assertEquals("fk-5", later("Shredded Gouda", *cheeses))
        // The list of the cereal that is cooked has no alias of the cereal that is ready to eat: "cornflakes" is that cereal.
        assertEquals("fk-374", later("Cornflakes", "en:cereals-and-their-products"))
        // With the real table, the word and the tag for a grated cheese select the shredded forms. This table does
        // not have the comté as an alias, so the grated parmesan is a form also.
        assertEquals(forms("fk-4", "fk-5"), realFood("Comté râpé", *cheeses, "en:french-cheeses", "en:comte", "en:grated-cheese"))
    }

    /** Step 5 of the rule: a product that is open or thawed is only a food that has that word. The table has no such food. */
    @Test
    fun aProductThatIsOpenOrThawedIsNotAFoodAsTheShopSellsIt() {
        val tuna = arrayOf("en:canned-foods", "en:tunas")
        assertEquals("fk-618", realFood("Canned Tuna", *tuna))
        // The canned tuna keeps for 1,095 days in the pantry. An opened can does not.
        assertNull(realFood("Opened Canned Tuna", *tuna))
        assertNull(realFood("Open Tin Tuna", *tuna))
        assertEquals("fk-644", realFood("UHT Milk", "en:dairies", "en:uht-milks"))
        assertNull(realFood("Opened UHT Milk", "en:dairies", "en:uht-milks"))
        assertNull(realFood("Opened Peanut Butter", "en:spreads", "en:peanut-butters"))
        // The word of a different language is the same word.
        assertEquals(forms("fk-33"), realFood("Yaourt", "en:dairies", "en:yogurts"))
        assertNull(realFood("Yaourt ouvert", "en:dairies", "en:yogurts"))
        // A thawed product is not the frozen food, and not the fresh food.
        val pizza = arrayOf("en:meals", "en:frozen-foods", "en:pizzas")
        assertEquals("fk-571", realFood("Pizza", *pizza))
        assertNull(realFood("Thawed Frozen Pizza", *pizza))
        assertNull(realFood("Previously Frozen Pizza", *pizza))
        assertNull(realFood("Defrosted Pizza", *pizza))
        assertNull(realFood("Defrosted Prawns", "en:seafood", "en:prawns"))
        assertNull(realFood("Thawed Chicken Breast", "en:meats", "en:poultries", "en:chickens", "en:chicken-breasts"))
        // A typed name gets no food and no list, and a food that the person selected does not stay.
        assertNull(FoodMatch.named("Opened milk", table).key())
        assertNull(FoodMatch.named("Thawed frozen pizza", table).key())
        assertEquals(false, FoodSuggestions.fits(checkNotNull(table.food("fk-618")), "Opened canned tuna", table))
        // A food that has the word is the food of such a product.
        val opened = FoodTable(
            listOf(
                row("t-1", "Tuna", "canned", Category.CANNED, mapOf(StorageKind.PANTRY to 1095), keywords = listOf("tuna", "canned")),
                row("t-2", "Tuna", "canned, opened", Category.CANNED, mapOf(StorageKind.FRIDGE to 3), keywords = listOf("tuna", "canned", "opened")),
            ),
        )
        assertEquals("t-2", FoodMatch.find("Opened Canned Tuna", tuna.toList(), opened).key())
        // The name "Canned Tuna" does not say if the can is open: the person selects the form.
        assertEquals(forms("t-1", "t-2"), FoodMatch.find("Canned Tuna", tuna.toList(), opened).key())
    }

    /** Steps 2 and 5 of the rule: a word for a state is against a form that such a product is not in, for a food and for a list. */
    @Test
    fun aWordForAStateIsAgainstAFormThatTheProductIsNotIn() {
        // "fresh" and "en:uht-milks" are against each other: no food, and no list of the two milks.
        assertNull(realFood("Fresh Milk", "en:dairies", "en:milks", "en:uht-milks"))
        assertNull(realFood("Refrigerated UHT Milk", "en:dairies", "en:milks", "en:uht-milks"))
        assertNull(realFood("Fresh Pasta", "en:pastas", "en:dry-pastas"))
        // A chilled juice is not the frozen concentrate. The two other juices stay the choice.
        val juice = arrayOf("en:beverages", "en:fruit-juices", "en:orange-juices")
        assertEquals(forms("fk-455", "fk-456", "fk-457"), realFood("Orange Juice", *juice))
        assertEquals(forms("fk-455", "fk-457"), realFood("Chilled Orange Juice", *juice))
        // A name that states a form and negates it is not clear: nothing, with the form tag and with no form tag.
        assertNull(realFood("Frozen Pizza Not Frozen", "en:meals", "en:pizzas"))
        assertNull(realFood("Frozen Pizza Not Frozen", "en:meals", "en:frozen-foods", "en:pizzas"))
        assertNull(realFood("Dried Not Dried Lentils", "en:legumes-and-their-products", "en:lentils"))
        assertNull(realFood("Canned Tuna not canned", "en:fishes", "en:tunas"))
        // The words of a different language for "fresh" are the same word: the frozen pizza is not offered.
        assertNull(realFood("Pizza Margherita Fresca", "en:meals", "en:pizzas"))
        assertNull(realFood("Pizza fraîche", "en:meals", "en:pizzas"))
    }

    /** Step 10 of the rule: a word after the term that names a different product is against the food of the ingredient. */
    @Test
    fun aWordAfterTheTermThatNamesADifferentProductIsAgainstTheIngredient() {
        val carrots = arrayOf("en:vegetables", "en:carrots")
        val apples = arrayOf("en:fruits", "en:apples")
        assertEquals("fk-279", realFood("Carrots", *carrots))
        assertEquals("fk-248", realFood("Pink Lady Apples", *apples))
        // The noun after the ingredient is the product: a sauce, a jam, and chips are not the raw produce.
        assertNull(realFood("Carrot Sauce", *carrots))
        assertNull(realFood("Carrot Jam", *carrots))
        assertNull(realFood("Carrot Cake", *carrots))
        assertNull(realFood("Apple Jam", *apples))
        assertNull(realFood("Apple Chips", *apples))
        assertNull(realFood("Apple Pie", *apples))
        assertNull(realFood("Apple Crumble", *apples))
        assertNull(realFood("Tomato Soup", "en:vegetables", "en:tomatoes"))
        assertNull(realFood("Tomato Chutney", "en:vegetables", "en:tomatoes"))
        assertNull(realFood("Mango Smoothie", "en:fruits", "en:mangoes"))
        assertNull(realFood("Banana Bread", "en:fruits", "en:bananas"))
        assertNull(realFood("Orange Marmalade", "en:fruits", "en:oranges"))
        assertNull(realFood("Almond Butter", "en:snacks", "en:nuts", "en:almonds"))
        // An alias of a food after the name of the product is not such a word: a pizza with mozzarella is a pizza.
        assertEquals("fk-571", realFood("Pizza Mozzarella", "en:meals", "en:pizzas", "en:frozen-pizzas"))
        // The smoked fish keeps for 14 to 21 days, and a salad with it for 3 days.
        val salmon = arrayOf("en:fishes", "en:smoked-salmons")
        assertEquals(forms("fk-164", "fk-165", "fk-166", "fk-167"), realFood("Smoked Salmon", *salmon))
        assertNull(realFood("Smoked Salmon Salad", *salmon))
        assertNull(realFood("Smoked Salmon Pâté", *salmon))
        assertNull(realFood("Smoked Salmon spread", *salmon))
        // A typed name is the same: the chicken is not offered for a soup.
        assertEquals(forms("fk-113", "fk-517"), FoodMatch.named("Free range chicken", table).key())
        assertNull(FoodMatch.named("Chicken Soup", table).key())
        assertNull(FoodMatch.named("Chicken Salad Sandwich", table).key())
        assertNull(FoodMatch.named("Apple pie", table).key())
        // A word before the term gives the kind or the taste of the product, and the last noun is the product.
        val yogurt = arrayOf("en:dairies", "en:fermented-milk-products", "en:yogurts")
        assertEquals("fk-33", realFood("Strawberry Yogurt", *yogurt))
        assertNull(realFood("Yogurt Strawberry", *yogurt))
        // A word that is a name for each product of the category names no different product.
        assertEquals("fk-618", realFood("Tuna Fish", "en:canned-foods", "en:fishes", "en:tunas"))
    }

    /** The words after "with" are not a part of a term, and they state and select no form. */
    @Test
    fun theWordsAfterWithGiveNoTermAndNoForm() {
        // "milk powder" is an alias of the powdered milk (1,095 days). "Milk with oat powder" is not that food, and
        // "Milk" alone fits more than 4 forms.
        assertEquals("fk-465", realFood("Milk Powder", "en:dairies", "en:milks"))
        assertNull(realFood("Milk with oat powder", "en:dairies", "en:milks"))
        assertNull(realFood("Milch mit Hafer Powder", "en:dairies", "en:milks"))
        assertNull(FoodMatch.named("Milk with oat powder", table).key())
        // The food before "with" stays the food of the product. The words after "with" have a second food ("granola",
        // "salt"), so the person confirms the food.
        assertEquals(forms("fk-33"), realFood("Yogurt with Granola", "en:dairies", "en:yogurts"))
        assertEquals(forms("fk-1"), realFood("Butter with Sea Salt", "en:dairies", "en:butters"))
        // The words after "with" do not state the form that a food requires: only the label can confirm it.
        assertEquals(forms("fk-334"), realFood("Lentils with dried tomatoes", "en:legumes-and-their-products", "en:lentils"))
        assertEquals(forms("fk-334"), realFood("Dried Lentils with tomatoes", "en:legumes-and-their-products", "en:lentils"))
        // They stay words against a food that negates them.
        assertNull(realFood("Pasta with eggs", "en:pastas", "en:dry-pastas"))
    }

    /** Step 11 of the rule: more words for a preparation, for a cut, and for a substitute, in the name and in the tags. */
    @Test
    fun aPreparedACutOrASubstituteProductIsNotTheFoodThatItIsMadeFrom() {
        assertNull(realFood("Grilled Potatoes", "en:vegetables", "en:potatoes"))
        assertNull(realFood("Steamed Broccoli", "en:vegetables", "en:broccoli"))
        assertNull(realFood("Roasted Almonds", "en:snacks", "en:nuts", "en:almonds"))
        // "Puréed" and "Purée" are one word.
        assertEquals("fk-251", realFood("Fairtrade Bananas", "en:fruits", "en:bananas"))
        assertNull(realFood("Puréed Bananas", "en:fruits", "en:bananas"))
        assertNull(realFood("Banana Purée", "en:fruits", "en:bananas"))
        assertNull(realFood("Pureed Bananas", "en:fruits", "en:bananas"))
        // A cut food of the produce or of the dairy is not the whole food.
        assertNull(realFood("Grated Carrot", "en:vegetables", "en:carrots"))
        assertNull(realFood("Sliced Apples", "en:fruits", "en:apples"))
        assertNull(realFood("Diced Onion", "en:vegetables", "en:onions"))
        // A cut does not change a canned food, and the meat from the deli is in slices.
        assertEquals(forms("fk-373"), realFood("Mango Slices in Syrup", "en:canned-foods", "en:fruits", "en:canned-fruits", "en:mangoes"))
        assertEquals("fk-516", realFood("Milano Salami Slices", "en:meats", "en:prepared-meats", "en:salamis"))
        // A substitute in more words and languages.
        val hotDogs = arrayOf("en:meats", "en:hot-dogs")
        assertNull(realFood("Meatless Hot Dogs", *hotDogs))
        assertNull(realFood("Veggie Hot Dogs", *hotDogs))
        assertNull(realFood("Végétalien Hot Dogs", *hotDogs))
        assertNull(realFood("Vegane Hot Dogs", *hotDogs))
        assertNull(realFood("Hot Dogs vegetarisch", *hotDogs))
        assertNull(realFood("Hot Dogs vegetal", *hotDogs))
        // A tag for a product in place of a food: the product is not a food of the meat, and not the food "Cheese".
        assertNull(realFood("Hot Dogs", *hotDogs, "en:meat-substitutes"))
        assertNull(realFood("Hot Dogs", *hotDogs, "en:meat-analogues"))
        assertNull(realFood("Wiener Würstchen", *hotDogs, "en:meat-alternatives"))
        assertEquals(forms("fk-3", "fk-5"), realFood("Cheddar", "en:dairies", "en:cheeses"))
        assertNull(realFood("Cheddar", "en:dairies", "en:cheeses", "en:cheese-substitutes"))
        assertNull(realFood("Butter", "en:dairies", "en:butters", "en:butter-substitutes"))
        // A food that is itself in place of a food stays the food of such a tag.
        assertEquals(forms("fk-17", "fk-310"), realFood("Egg Substitute", "en:dairies", "en:eggs", "en:egg-substitutes"))
        assertEquals(forms("fk-242"), realFood("Sugar", "en:sweeteners", "en:sugars", "en:sugar-substitutes"))
    }

    /** Step 5 of the rule: a negated word is compared with each ending and spelling, and with the name of the food. */
    @Test
    fun aNegationIsAgainstAFoodInEachEndingAndSpellingOfTheWord() {
        val cheeses = arrayOf("en:dairies", "en:cheeses")
        assertEquals(forms("fk-3", "fk-5"), FoodMatch.named("Cheddar", table).key())
        // "without shredding" is against the shredded cheese. A negated word does not select the form that stays.
        assertNull(FoodMatch.named("Cheddar without shredding", table).key())
        assertNull(realFood("Cheddar no shred", *cheeses))
        // The name negates the name of the food.
        assertNull(realFood("Cheddar not cheese", *cheeses))
        assertNull(realFood("Pasta not pasta", "en:pastas"))
        // A negated word of an alias is not against the food: the butter has the aliases for the two kinds.
        assertEquals("fk-1", realFood("Unsalted Butter", "en:dairies", "en:butters"))
        // British and American spelling are one word, with "un" also.
        assertNull(realFood("Unpasteurised Commercial Hummus", "en:hummus"))
        assertNull(realFood("Unpasteurized Commercial Hummus", "en:hummus"))
        assertNull(realFood("Non-pasteurised Commercial Hummus", "en:hummus"))
        // The name negates a word of the tag that names the food: nothing, and not the food of the tag.
        assertNull(realFood("Unpasteurised Crab Meat", "en:fishes", "en:pasteurized-crab-meats"))
        assertNull(realFood("Unpasteurized Crab Meat", "en:fishes", "en:pasteurized-crab-meats"))
        assertNull(realFood("Non-Smoked Salmon", "en:fishes", "en:smoked-salmons"))
        // Two words that describe two different forms are against each other: no list of the two.
        val salmon = arrayOf("en:fishes", "en:smoked-salmons")
        assertEquals(forms("fk-165", "fk-167"), realFood("Smoked Salmon Vacuum Pack", *salmon))
        assertEquals("fk-165", realFood("Hot Smoked Salmon Vacuum Pack", *salmon))
        assertNull(realFood("Hot Cold Smoked Salmon Vacuum Pack", *salmon))
        assertNull(FoodMatch.named("Hot cold smoked salmon", table).key())
    }

    /** Step 4 of the rule: an alias names a kind of the food, and a form of a different kind is not the food and not in the list. */
    @Test
    fun aKindOfAFoodIsNotAFormOfADifferentKind() {
        // The rows of the later table.
        val later = FoodTable(
            listOf(
                row(
                    "fk-3", "Cheese", "hard such as cheddar, swiss, block parmesan", Category.DAIRY, mapOf(StorageKind.FRIDGE to 180),
                    listOf("cheddar", "parmesan", "gouda", "emmental", "comte", "comté"), listOf("cheese", "cheddar", "swiss", "parmesan"),
                ),
                row("fk-4", "Cheese", "parmesan; shredded or grated", Category.DAIRY, emptyMap(), listOf("parmesan", "grated parmesan"), listOf("cheese", "parmesan", "shredded", "grated")),
                row(
                    "fk-5", "Cheese", "shredded; cheddar, mozzarella, etc.", Category.DAIRY, mapOf(StorageKind.FRIDGE to 30),
                    listOf("cheddar", "grated cheese", "shredded cheese"), listOf("cheese", "shredded", "cheddar", "mozzarella", "grated"), AfterDateClass.STRICT,
                ),
                row("fk-6", "Cheese", "processed slices", Category.DAIRY, mapOf(StorageKind.FRIDGE to 21), listOf("processed cheese"), listOf("cheese", "slices", "slice")),
                row("fk-40", "Beef", "steaks", Category.MEAT, mapOf(StorageKind.FRIDGE to 3), listOf("sirloin", "rump steak", "beef steak"), listOf("beef", "steaks", "steak"), AfterDateClass.STRICT),
                row(
                    "fk-43", "Beef", "ground; raw, not cooked", Category.MEAT, mapOf(StorageKind.FRIDGE to 1),
                    listOf("mince", "beef mince", "steak mince"), listOf("beef", "ground"), AfterDateClass.STRICT,
                ),
            ),
        )
        fun later(name: String, vararg tags: String) = FoodMatch.find(name, tags.toList(), later).key()
        val cheeses = arrayOf("en:dairies", "en:cheeses")
        // "gouda" is a kind of the hard cheese. The grated parmesan is a different kind: it is not offered for a gouda.
        assertEquals("fk-5", later("Shredded Gouda", *cheeses))
        assertEquals("fk-5", later("Emmental râpé", *cheeses, "en:emmental", "en:grated-cheese"))
        assertEquals("fk-5", later("Comté râpé", *cheeses))
        // The parmesan is the kind of the two parmesan rows, and "grated" selects one.
        assertEquals("fk-4", later("Grated Parmesan", *cheeses))
        // The processed cheese is not a gouda, and the block is not in slices: nothing for a gouda in slices.
        assertNull(later("Gouda Slices", *cheeses))
        assertNull(later("Gouda Scheiben", *cheeses))
        assertNull(later("Gouda en tranches", *cheeses))
        // "steak mince" is the ground beef. The steaks do not have "mince": they are not offered beside the mince.
        assertEquals("fk-43", later("Lean Steak Mince", "en:meats", "en:beef"))
        assertEquals("fk-40", later("Rump Steak", "en:meats", "en:beef"))
        // Two kinds in one name are against each other.
        assertNull(later("Sirloin Mince", "en:meats", "en:beef"))
    }

    /** A product name that says "homemade" in a different language gets no food. The lists of words are open. */
    @Test
    fun aNameThatSaysHomemadeInADifferentLanguageGetsNoFood() {
        val mayonnaise = arrayOf("en:sauces", "en:mayonnaises")
        assertEquals(forms("fk-350"), realFood("Mayonesa", *mayonnaise))
        // Phrases: "made in the house" in Spanish, Italian, and Portuguese.
        assertNull(realFood("Mayonesa hecha en casa", *mayonnaise))
        assertNull(realFood("Maionese fatta in casa", *mayonnaise))
        assertNull(realFood("Maionese feita em casa", *mayonnaise))
        // One word, with its endings: Polish, Swedish, German, Dutch, Danish, Finnish, and Hungarian.
        assertNull(realFood("Majonez domowy", *mayonnaise))
        assertNull(realFood("Majonäs hemgjord", *mayonnaise))
        assertNull(realFood("Hausgemachte Mayonnaise", *mayonnaise))
        assertNull(realFood("Huisgemaakte mayonaise", *mayonnaise))
        assertNull(realFood("Hjemmelavet mayonnaise", *mayonnaise))
        assertNull(realFood("Kotitekoinen majoneesi", *mayonnaise))
        assertNull(realFood("Házi majonéz", *mayonnaise))
        assertNull(realFood("Mayonnaise fait maison", *mayonnaise))
        // "casa" alone is a word of a brand, and it says nothing.
        assertEquals(forms("fk-350"), realFood("Casa Fiesta Mayonesa", *mayonnaise))
    }

    /** Step 15 of the rule: a scan with tags gets a list of one food only when the label of the food states the missing form. */
    @Test
    fun aScanWithTagsGetsAListOfOneFoodOnlyWhenTheLabelStatesTheMissingForm() {
        val later = FoodTable(
            listOf(
                row(
                    "fk-348", "Ketchup, cocktail, or chili sauce", "commercial, shelf-stable", Category.CONDIMENT, mapOf(StorageKind.PANTRY to 365),
                    listOf("ketchup", "tomato ketchup"), listOf("ketchup", "sauce", "commercial"),
                ),
                row("cf-19", "Homemade ketchup", null, Category.CONDIMENT, emptyMap(), keywords = listOf("homemade ketchup"), afterDate = AfterDateClass.STRICT),
                row("fk-107", "Bacon", "fully cooked", Category.MEAT, mapOf(StorageKind.PANTRY to 180), keywords = listOf("bacon", "cooked"), afterDate = AfterDateClass.STRICT),
            ),
        )
        fun later(name: String, vararg tags: String) = FoodMatch.find(name, tags.toList(), later)
        val ketchup = arrayOf("en:condiments", "en:sauces", "en:ketchup")
        // The words identify the ketchup, and the subtitle states "shelf-stable": a list of one food, and no food.
        val choice = later("Tomato Ketchup", *ketchup)
        assertEquals(forms("fk-348"), choice.key())
        assertNull(choice.food)
        // The product states the form: the food.
        assertEquals("fk-348", later("Shelf-Stable Tomato Ketchup", *ketchup).key())
        // A word against the food gives nothing: the conflicts are before the list.
        assertNull(later("Chilled Tomato Ketchup", *ketchup).key())
        assertNull(later("Opened Tomato Ketchup", *ketchup).key())
        assertNull(later("Tomato Ketchup not shelf-stable", *ketchup).key())
        assertNull(later("Vegan Tomato Ketchup Style Dip", *ketchup).key())
        assertNull(later("Ketchup Crisps", *ketchup).key())
        assertNull(later("Homemade Tomato Ketchup", *ketchup).key())
        // "Bacon, fully cooked" is shelf-stable by its days only. Its label does not state that form: nothing.
        assertNull(later("Cooked Bacon", "en:meats", "en:bacons").key())
        // A list of several foods is the same: the real table has that bacon (180 days in the pantry) beside the
        // bacon and the uncured bacon. The person cannot see its form, so it is not offered for "Bacon".
        assertEquals(forms("fk-79", "fk-683"), realFood("Bacon", "en:meats", "en:bacons"))
        assertEquals(forms("fk-79", "fk-683"), FoodMatch.named("Bacon", table).key())
        // A typed name gets no list of one food.
        assertNull(FoodMatch.named("Ketchup", later).key())
    }

    /** Step 16 of the rule: the name identifies the food, and the tags only refine. */
    @Test
    fun theNameIdentifiesTheFoodAndTheTagsOnlyRefine() {
        val hotDogs = arrayOf("en:meats", "en:hot-dogs")
        // The name has the name or an alias of the food: the food by itself.
        assertEquals("fk-98", realFood("Hot dogs", *hotDogs))
        assertEquals("fk-98", realFood("Wieners", *hotDogs))
        assertEquals(forms("fk-98"), realFood("Wiener Würstchen", *hotDogs))
        assertEquals("fk-98", realFood("Hot Dogs Jumbo", *hotDogs))
        assertEquals("fk-1", realFood("Butter", "en:dairies", "en:butters"))
        assertEquals("fk-1", realFood("Butter 250 g", "en:dairies", "en:butters"))
        // The name identifies no food, and the tags identify one: a list of one food, and no food by itself. The
        // name is a brand, or it is in a language that the table does not know.
        for (name in listOf("Würstchen", "Würstchen XXL", "Saucisses de Strasbourg")) {
            val choice = FoodMatch.find(name, hotDogs.toList(), table)
            assertEquals(name, forms("fk-98"), choice.key())
            assertNull(name, choice.food)
        }
        assertEquals(forms("fk-1"), realFood("Lurpak", "en:dairies", "en:butters"))
        // The last word of the name is after the term, and the app does not know it: it can be the noun of a
        // different product, so the person confirms the food.
        assertEquals(forms("fk-98"), realFood("Wiener Würstchen", *hotDogs))
        assertEquals(forms("fk-1"), realFood("Butter Lurpak", "en:dairies", "en:butters"))
        // The words after "with" have a second food: a product of two foods is not a food by itself.
        assertEquals("fk-618", realFood("Tuna Chunks in Brine", "en:canned-foods", "en:fishes", "en:tunas"))
        assertEquals(forms("fk-618"), realFood("Tuna with Beans", "en:canned-foods", "en:fishes", "en:tunas"))
        // The name names a product that is not the food of the tags: nothing. "Bratwurst" is a food of the table.
        assertNull(realFood("Tomato soup", *hotDogs))
        assertNull(realFood("Carrot soup", *hotDogs))
        assertNull(realFood("Chocolate cake", *hotDogs))
        assertNull(realFood("Cheddar", *hotDogs))
        assertNull(realFood("Bratwurst", *hotDogs))
        assertNull(realFood("Wiener Würstchen Tomato Soup", *hotDogs))
        assertNull(realFood("Wiener Würstchen with Tomato Soup", *hotDogs))
        // A dish with the name of a food in it is not that food, and it is not offered.
        assertNull(realFood("Chicken Kiev", "en:meats", "en:chickens"))
        assertNull(realFood("Chicken Mozzarella Bake", "en:meats", "en:chickens"))
        assertNull(realFood("Onion Rings", "en:vegetables", "en:onions"))
        assertNull(realFood("Rice with frozen vegetables", "en:cereals-and-their-products", "en:rices"))
        // A thing that the product has on it is not a different product.
        assertEquals("fk-571", realFood("Pizza Mozzarella", "en:meals", "en:pizzas", "en:frozen-pizzas"))
        // A list is the same: the tags give it to a name that names no product, and not to a different product.
        val cheeses = arrayOf("en:dairies", "en:cheeses", "en:cheddar-cheese")
        assertEquals(forms("fk-3", "fk-5"), realFood("Käse", *cheeses))
        assertEquals(forms("fk-3", "fk-5"), realFood("Cheddar", *cheeses))
        assertNull(realFood("Tomato soup", *cheeses))
        // A tag for the products that are made from tofu or seitan, and a tag for a vegetarian product, are against
        // the hot dogs of meat. The tag for the tofu itself is a tag for a different food, and the name decides.
        assertNull(realFood("Hot Dogs", *hotDogs, "en:seitan-products"))
        assertNull(realFood("Hot Dogs", *hotDogs, "en:tofu-based-products"))
        assertNull(realFood("Wiener Würstchen", *hotDogs, "en:tofu-based-products"))
        assertNull(realFood("Hot Dogs", *hotDogs, "en:vegetarian-sausages"))
        assertNull(realFood("Tofu Wieners", *hotDogs))
        assertEquals("fk-98", realFood("Hot Dogs", *hotDogs, "en:tofu"))
    }

    /** Review 4, finding 1: a word after a word that removes it is against the form with that word. */
    @Test
    fun aWordThatIsRemovedIsAgainstTheFormThatHasIt() {
        // "shell removed", "shell-less", and "without shell" are against the eggs in the shell. No word selects one of
        // the two forms that stay.
        for (name in listOf("Eggs, shell removed", "Shell-less Eggs", "Eggs without shell")) {
            assertEquals(name, forms("fk-22", "fk-23"), realFood(name, "en:eggs"))
        }
        assertEquals("fk-21", realFood("Eggs in shell", "en:eggs"))
        // The almonds with no shell negate the word also: they are the result.
        for (name in listOf("Almonds shell removed", "Almonds, shell removed", "Shell-less Almonds")) {
            assertEquals(name, "fk-438", realFood(name, "en:snacks", "en:nuts"))
        }
        // "boneless" negates "bone", and "bone-in" is one phrase.
        assertEquals("fk-64", realFood("Boneless Pork Chops", "en:meats", "en:porks"))
        assertEquals("fk-63", realFood("Bone-in Pork Chops", "en:meats", "en:porks"))
        // "free" negates the word for a part only, and "free range" is not a negation.
        assertEquals("fk-21", realFood("Free Range Eggs", "en:eggs"))
        assertEquals(forms("fk-22", "fk-23"), realFood("Shell free eggs", "en:eggs"))
    }

    /** Review 4, finding 2: a leftover is a state of a food. A scan gives nothing, with the entry point of the app. */
    @Test
    fun aScannedLeftoverGetsNoFood() {
        assertEquals(forms("fk-113", "fk-517"), realFood("Chicken", "en:meats", "en:chickens"))
        assertNull(realFood("Leftover chicken meat", "en:meats", "en:chickens"))
        assertNull(realFood("Leftover chicken breast", "en:meats", "en:chickens", "en:chicken-breasts"))
        assertNull(realFood("Leftovers", "en:meals"))
        assertNull(realFood("Leftover Pizza", "en:meals", "en:pizzas"))
        assertNull(realFood("Leftover chicken"))
        // The word in French and in Spanish.
        assertNull(realFood("Restes de poulet", "en:meats", "en:chickens"))
        assertNull(realFood("Sobras de pollo", "en:meats", "en:chickens"))
        // The scan of the app has no food and no choice.
        val scan = ScannedFoods.found("1", product("Leftover chicken meat", categories = listOf("en:meats", "en:chickens")), table, hints)
        assertNull(scan.foodId)
        assertEquals(emptyList<String>(), scan.choices)
        // A typed name gets only a food that has the word.
        assertEquals("fk-175", FoodMatch.named("Leftover pizza", table).key())
        assertNull(FoodMatch.named("Leftover chicken breast", table).key())
    }

    /** Review 4, finding 3: a pouch, a packet, and a sachet are one package, and it is not a can. */
    @Test
    fun aPackageInTheNameComesBeforeTheTagOfTheCannedFoods() {
        val tuna = arrayOf("en:fishes", "en:tunas", "en:canned-foods")
        assertEquals("fk-618", realFood("Canned Tuna", *tuna))
        // "Tuna, packet" (540 days) and "Tuna, canned" (1,095 days).
        assertEquals("fk-617", realFood("Tuna Pouch", *tuna))
        assertEquals("fk-617", realFood("Tuna Packet", *tuna))
        assertEquals("fk-617", realFood("Tuna Sachet", *tuna))
        // A name that states the two packages is not clear.
        assertNull(realFood("Canned Tuna in a Pouch", *tuna))
        assertNull(realFood("Tinned Tuna Pouch", *tuna))
        // A specific tag that states the can is against the pouch of the name.
        assertNull(realFood("Tuna Pouch", "en:fishes", "en:canned-tunas", "en:canned-foods"))
    }

    /** Review 4, finding 4: the forms of a verb in a negation, "uncooked", and a powder that is chilled or reconstituted. */
    @Test
    fun theWordsOfANameAreAgainstAFormInMoreWords() {
        val pizza = arrayOf("en:meals", "en:pizzas", "en:frozen-foods")
        assertEquals("fk-571", realFood("Pizza", *pizza))
        assertNull(realFood("Pizza without freezing", *pizza))
        assertNull(realFood("Never Frozen Pizza", *pizza))
        assertNull(realFood("Pizza sans frozen", *pizza))
        assertNull(realFood("Smoked Salmon without smoking", "en:fishes", "en:smoked-salmons"))
        assertNull(realFood("Pasta without drying", "en:pastas", "en:dry-pastas"))
        // "uncooked" is "raw": such a product is not canned.
        val chicken = arrayOf("en:meats", "en:chickens", "en:canned-foods")
        assertEquals("fk-142", realFood("Canned Chicken", *chicken))
        assertNull(realFood("Uncooked Canned Chicken", *chicken))
        assertNull(realFood("Raw Canned Tuna", "en:canned-foods", "en:fishes", "en:tunas"))
        // A powder is not chilled, and a reconstituted milk is not the powder (1,095 days).
        val milk = arrayOf("en:dairies", "en:milks")
        assertEquals("fk-465", realFood("Milk Powder", *milk))
        assertNull(realFood("Chilled Powdered Milk", *milk))
        assertNull(realFood("Refrigerated Milk Powder", *milk))
        assertNull(realFood("Reconstituted Milk Powder", *milk))
    }

    /** Review 4, finding 5: "bone-in" is one phrase, and a food in a sauce is a prepared dish. */
    @Test
    fun boneInIsOnePhraseAndAFoodInASauceIsADish() {
        val breasts = arrayOf("en:meats", "en:chicken-breasts")
        assertEquals(forms("fk-116", "fk-117"), realFood("Chicken Breasts", *breasts))
        // "in" of "bone-in" is not the word before a liquid, and the boneless food is not offered.
        assertEquals("fk-116", realFood("Bone-in Chicken Breasts", *breasts))
        assertEquals("fk-116", realFood("Bone In Chicken Breasts", *breasts))
        assertEquals("fk-117", realFood("Boneless Chicken Breasts", *breasts))
        assertNull(FoodMatch.named("Bone-in Chicken Breasts", table).key())
        // A sauce after "in" or after "with" is a prepared dish: the raw foods are not offered.
        assertNull(realFood("Chicken Breasts in Tomato Sauce", *breasts))
        assertNull(realFood("Chicken Breasts with Tomato Sauce", *breasts))
        assertNull(realFood("Chicken with Tomato Sauce", "en:meats", "en:chickens"))
        assertNull(realFood("Hot Dogs with Cheese Sauce", "en:meats", "en:hot-dogs"))
        assertNull(realFood("Tuna in Tomato Sauce", "en:canned-foods", "en:fishes", "en:tunas"))
        // A liquid that the food is packed in is not a sauce.
        assertEquals(forms("fk-116", "fk-117"), realFood("Chicken Breasts in Brine", *breasts))
        assertEquals("fk-618", realFood("Tuna in Olive Oil", "en:canned-foods", "en:fishes", "en:tunas"))
        assertEquals("fk-618", realFood("Tuna in Spring Water", "en:canned-foods", "en:fishes", "en:tunas"))
    }

    /** Review 4, finding 7: a claim about a thing that is not added, or about the source, has only its own words. */
    @Test
    fun aClaimNegatesOnlyItsOwnWords() {
        val apple = arrayOf("en:beverages", "en:fruit-juices", "en:apple-juices")
        val juice = realFood("Apple Juice", *apple)
        assertEquals(forms("fk-404", "fk-537"), juice)
        assertEquals(juice, realFood("No Sugar Added Apple Juice", *apple))
        assertEquals(juice, realFood("No Added Sugar Apple Juice", *apple))
        assertEquals(juice, realFood("Apple Juice No Sugar Added", *apple))
        // "not from concentrate" is against the concentrate only.
        val orange = arrayOf("en:beverages", "en:fruit-juices", "en:orange-juices")
        assertEquals(forms("fk-455", "fk-456", "fk-457"), realFood("Orange Juice", *orange))
        assertEquals(forms("fk-455", "fk-457"), realFood("Not From Concentrate Orange Juice", *orange))
        assertEquals(forms("fk-455", "fk-457"), realFood("Orange Juice Not From Concentrate", *orange))
        // A negation with no claim has the words after it, as before.
        assertNull(realFood("Not Frozen Pizza", "en:meals", "en:pizzas", "en:frozen-foods"))
    }

    /** Review 4, finding 8: the order of the words. The last word of a name is its noun. */
    @Test
    fun theOrderOfTheWordsDistinguishesTwoProducts() {
        // "White Eggs" are eggs, and "Egg Whites" are the whites. "White" before the noun does not select the
        // whites of "Eggs, raw whites, yolks".
        assertEquals("fk-22", realFood("Egg Whites", "en:eggs"))
        assertEquals(forms("fk-21", "fk-22", "fk-23"), realFood("White Eggs", "en:eggs"))
        assertEquals(forms("fk-21", "fk-22", "fk-23"), realFood("Large White Eggs", "en:eggs"))
        assertEquals(forms("fk-21", "fk-22", "fk-23"), FoodMatch.named("White Eggs", table).key())
        // A term has its noun as its last word: "milk chocolate" is a chocolate, and "chocolate milk" is a milk.
        val later = FoodTable(
            listOf(
                row("cf-7", "Milk chocolate", "solid", Category.SNACKS, mapOf(StorageKind.PANTRY to 365), keywords = listOf("milk chocolate", "chocolate")),
                row("fk-27", "Milk", "plain or flavored", Category.DAIRY, mapOf(StorageKind.FRIDGE to 7), listOf("whole milk"), listOf("milk"), AfterDateClass.STRICT),
            ),
        )
        val chocolates = listOf("en:snacks", "en:sweet-snacks", "en:chocolates")
        assertEquals("cf-7", FoodMatch.find("Milk Chocolate", chocolates, later).key())
        assertNull(FoodMatch.find("Chocolate Milk", chocolates, later).key())
        assertEquals("cf-7", FoodMatch.named("Milk chocolate", later).key())
        assertNull(FoodMatch.named("Chocolate milk", later).key())
        assertEquals(false, FoodMatch.keeps(later.foods[0], "Chocolate milk", later))
        assertEquals(true, FoodMatch.keeps(later.foods[0], "Milk chocolate", later))
    }

    /** Review 4, class 9: a cut is against a food of each category that is whole. */
    @Test
    fun aCutIsAgainstAWholeFoodOfEachCategory() {
        val almonds = arrayOf("en:snacks", "en:nuts", "en:almonds")
        assertEquals(forms("fk-437", "fk-438"), realFood("Almonds", *almonds))
        assertNull(realFood("Ground Almonds", *almonds))
        assertNull(realFood("Sliced Almonds", *almonds))
        assertNull(realFood("Ground Almonds"))
        assertNull(FoodMatch.named("Ground Almonds", table).key())
        // The food has the word, or a shop prepared the food, or the food is in a form that a cut does not change.
        assertEquals("fk-541", realFood("Ground Coffee", "en:beverages", "en:coffees", "en:ground-coffees"))
        assertEquals("fk-43", realFood("Ground Beef", "en:meats", "en:beef"))
        assertEquals("fk-516", realFood("Milano Salami Slices", "en:meats", "en:prepared-meats", "en:salamis"))
        assertEquals("fk-373", realFood("Chopped Tomatoes", "en:canned-foods", "en:vegetables", "en:tomatoes"))
        assertEquals(forms("fk-164", "fk-165", "fk-166", "fk-167"), realFood("Smoked Salmon Slices", "en:fishes", "en:smoked-salmons"))
        // A cut does not select a form. The commercial hummus is a food that a factory prepared, and the cut is
        // against the traditional hummus only: the commercial hummus is not the result because of that.
        val hummus = arrayOf("en:meals", "en:hummus")
        assertEquals(forms("fk-181", "fk-183"), realFood("Hummus", *hummus))
        assertNull(realFood("Crushed Garlic Hummus", *hummus))
        assertNull(realFood("Sliced Hummus", *hummus))
        assertEquals("fk-181", realFood("Commercial Hummus", *hummus))
    }

    /** Review 4, finding 6: the table with no foods, which the screens have before the app read the table, is not kept. */
    @Test
    fun aTableWithNoFoodsDoesNotTakeThePlaceOfThePreparedTable() {
        FoodMatch.prepare(table)
        assertEquals(true, FoodMatch.isPrepared(table))
        val empty = FoodTable(emptyList())
        assertNull(FoodMatch.named("Eggs", empty).key())
        assertNull(FoodMatch.find("Eggs", listOf("en:eggs"), empty).key())
        assertEquals(emptyList<Food>(), FoodMatch.stated("eggs", empty))
        assertEquals(true, FoodMatch.isPrepared(table))
        assertEquals(false, FoodMatch.isPrepared(empty))
    }

    /** The plural with "ves" of a word with "fe". */
    @Test
    fun knivesIsThePluralOfKnife() {
        assertEquals(FoodMatch.stem("knife"), FoodMatch.stem("knives"))
        assertEquals("olive", FoodMatch.stem("olives"))
        assertEquals("chive", FoodMatch.stem("chives"))
    }

    @Test
    fun theQuantityOfAPackageIsReadOnlyWhenItIsReliable() {
        assertEquals(400_000L to MeasureUnit.G, PackQuantity.parse("400 g e"))
        assertEquals(400_000L to MeasureUnit.G, PackQuantity.parse("400 g ℮"))
        assertEquals(500_000L to MeasureUnit.G, PackQuantity.parse("500g"))
        assertEquals(250_000L to MeasureUnit.G, PackQuantity.parse("250 gr."))
        assertEquals(1_500L to MeasureUnit.L, PackQuantity.parse("1,5 L"))
        assertEquals(1_000L to MeasureUnit.KG, PackQuantity.parse(" 1 kg "))
        assertEquals(330_000L to MeasureUnit.ML, PackQuantity.parse("330 ml"))
        assertEquals(700_000L to MeasureUnit.ML, PackQuantity.parse("70 cl"))
        assertEquals(200_000L to MeasureUnit.ML, PackQuantity.parse("2 dl"))
        assertNull(PackQuantity.parse("6 x 150 g"))
        assertNull(PackQuantity.parse("144 fl oz"))
        assertNull(PackQuantity.parse("1.000 g"))
        assertNull(PackQuantity.parse("0 g"))
        assertNull(PackQuantity.parse("100000 g"))
        assertNull(PackQuantity.parse("12 eggs"))
        assertNull(PackQuantity.parse(""))
    }

    @Test
    fun aFoundProductGivesTheValuesOfTheForm() {
        assertEquals(
            Scanned("3017620422003", ScanSource.FOUND, "Nutella", "condiment", null, 400_000, "g", tags = listOf("en:spreads")),
            ScannedFoods.found("3017620422003", product("Nutella", "Ferrero, Nutella", "400 g e", listOf("en:spreads")), foods, hints),
        )
        val messy = product("GREEK  STRAINED\tYOGURT\n", " ,  BIO&amp;GUT  , Hofmolkerei", "6 x 150 g", listOf("en:dairies", "en:yogurts", "en:beverages"))
        // The scan keeps the tags, for a name edit in the add form.
        assertEquals(
            Scanned(
                "4006381333931", ScanSource.FOUND, "Bio&Gut Greek Strained Yogurt", "dairy", "fk-33", null, null, "fridge",
                tags = listOf("en:dairies", "en:yogurts", "en:beverages"),
            ),
            ScannedFoods.found("4006381333931", messy, foods, hints),
        )
        // With no tags, there is no category and no food: the name alone does not give a food.
        // The name can give the forms that the person selects from: here the one food that the name identifies.
        assertEquals(
            Scanned("1", ScanSource.FOUND, "Whole milk", choices = listOf("fk-27")),
            ScannedFoods.found("1", product("Whole milk"), foods, hints),
        )
        assertEquals("fk-27", ScannedFoods.found("1", product("Whole milk", categories = listOf("en:dairies", "en:milks")), foods, hints).foodId)
        assertNull(ScannedFoods.found("1", product("Mystery snack"), foods, hints).category)
    }

    @Test
    fun aFoundProductGetsTheStorageKindOfItsStorageHint() {
        fun kind(product: LookedUpProduct) = ScannedFoods.found("1", product, foods, hints).storageKind
        // The name has no food of the table. The tags give the freezer.
        assertEquals("freezer", kind(product("Ristorante Mozzarella", categories = listOf("en:meals", "en:frozen-pizzas"))))
        // The storage text comes before the tags.
        assertEquals("fridge", kind(product("Pizza dough", categories = listOf("en:frozen-pizzas"), storageText = "Keep at +4°C")))
        assertEquals("freezer", kind(product("Peas", storageText = "Bei -18 °C mindestens haltbar bis: siehe Seite")))
        // A product with no hint has no storage kind. The food of its name gives the storage area later, in the form.
        assertNull(kind(product("Whole milk", categories = listOf("en:dairies"), storageText = "After opening keep at 7°C")))
        // The scan keeps the storage text in the form that the app saves.
        assertEquals(
            "Bei -18 °C lagern.",
            ScannedFoods.found("1", product("Peas", storageText = " Bei -18 °C\nlagern. "), foods, hints).storageText,
        )
    }

    @Test
    fun aBarcodeOfAProductInTheInventoryFindsTheProduct() {
        val upcA = Product("p-1", "Cola", Category.BEVERAGE, null, barcode = "036000291452", foodId = null)
        val ean = Product("p-2", "Water", Category.BEVERAGE, null, barcode = "5449000000996", foodId = null)
        val none = Product("p-3", "Rice", Category.OTHER, null, barcode = null, foodId = null)
        val products = listOf(none, upcA, ean)
        assertEquals(upcA, ScannedFoods.productWithBarcode(products, "0036000291452"))
        assertEquals(ean, ScannedFoods.productWithBarcode(products, "5449000000996"))
        assertNull(ScannedFoods.productWithBarcode(products, "3017620422003"))
    }
}
