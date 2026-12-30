package com.cvke.fridge.lookup

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.core.StorageKind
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
        assertEquals("fk-33", FoodMatch.find("Greek Style Yogurt", Category.DAIRY, foods)?.id)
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
        assertEquals("fk-335", foodOf("Spaghetti Pasta", listOf("en:pastas", "en:dry-pastas", "en:spaghetti")))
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

    /** The category of the tags of real products, and the food of the name in the real table. */
    private fun realFood(name: String, vararg tags: String) = FoodMatch.find(name, ProductCategories.of(tags.toList()), table)?.id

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
        // An alias gives the food when the product name has no name of a food.
        assertEquals("fk-3", realFood("Mature Cheddar", "en:dairies", "en:cheeses", "en:cheddar-cheese"))
        assertEquals("fk-167", realFood("Scottish Smoked Salmon", "en:seafood", "en:fishes", "en:smoked-fishes", "en:smoked-salmons"))
        // Two aliases of two foods: the name is not clear.
        assertNull(realFood("Lean Steak Mince", "en:meats", "en:beef"))
        // An alias says more than a keyword: the keyword "cheddar" of the shredded cheese does not stop the hard cheese.
        assertEquals("fk-3", realFood("Mature Cheddar Cheese", "en:dairies", "en:cheeses", "en:cheddar-cheese"))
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
        assertNull(realFood("Free Range Chicken", "en:meats", "en:poultries", "en:chickens"))
        assertNull(realFood("Large Eggs", "en:eggs"))
        assertEquals("fk-21", realFood("Free Range Large Eggs", "en:eggs", "en:chicken-eggs"))
        // The olives from the olive bar (14 days) are not the olives in a jar (360 days), and the other way.
        assertEquals("fk-187", realFood("Olives from olive bar", "en:condiments", "en:olives"))
        assertEquals("fk-352", realFood("Black Olives", "en:condiments", "en:olives"))
        assertNull(realFood("Olives", "en:condiments", "en:olives"))
        // "homemade" is against the commercial bread, and "white" and "sliced" are against the homemade bread.
        assertNull(realFood("Homemade White Sliced Bread", "en:breads"))
        // The forms are all of the class "check". The rule is the same: no food.
        assertNull(realFood("Smooth Peanut Butter", "en:legumes-and-their-products", "en:spreads", "en:nut-butters", "en:peanut-butters"))
    }

    @Test
    fun aNameComesBeforeAnAliasOfAnotherFoodWithMoreWords() {
        // "Oats" (120 days) is a name. "rolled oats" is an alias of the cooked cereal (360 days).
        assertEquals("fk-585", realFood("Rolled Oats", "en:cereals-and-their-products", "en:breakfast-cereals", "en:oats"))
        // Milk chocolate is chocolate. It is not milk, also with the tags of a dairy.
        assertEquals("fk-216", realFood("Milk Chocolate", "en:snacks", "en:sweet-snacks", "en:chocolates"))
        assertNull(realFood("Milk Chocolate", "en:dairies"))
    }

    /** The words after "without" in a subtitle are not words for the form (fk-174, fk-335), and they are against it. */
    @Test
    fun theWordsAfterWithoutInASubtitleAreNotWordsForTheForm() {
        // The keywords "meat" and "egg" of the leftovers without meat repeat the negated words.
        assertEquals("fk-173", FoodMatch.find("Leftover chicken meat", Category.LEFTOVERS, table)?.id)
        assertEquals("fk-174", FoodMatch.find("Leftover rice", Category.LEFTOVERS, table)?.id)
        // "Pasta, dry, without eggs" is not an egg pasta.
        assertNull(realFood("Egg Pasta", "en:pastas"))
        assertEquals("fk-335", realFood("Durum Wheat Pasta", "en:pastas", "en:dry-pastas"))
        // The words after "without" in the product name are not words of the product.
        assertEquals("fk-335", realFood("Pasta without eggs", "en:pastas"))
    }

    /** Issue 3: the name alone does not give a food. */
    @Test
    fun aProductWithNoCategoryFromItsTagsGetsNoFood() {
        // Pet food is not chicken (1 day, strict).
        assertNull(realFood("Chicken in Jelly Cat Food", "en:pet-food", "en:cat-food"))
        // Frozen peas are not dried split peas (fk-337, 365 days in the pantry).
        assertNull(realFood("Garden Peas", "en:plant-based-foods", "en:frozen-foods", "en:frozen-vegetables", "en:frozen-peas"))
        assertNull(FoodMatch.find("Milk Chocolate", null, table))
        assertNull(FoodMatch.find("Butter", null, foods))
        val catFood = ScannedFoods.found("1", product("Chicken in Jelly Cat Food", categories = listOf("en:pet-food", "en:cat-food")), table, hints)
        assertNull(catFood.foodId)
        assertNull(catFood.category)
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
            Scanned("3017620422003", ScanSource.FOUND, "Nutella", "condiment", null, 400_000, "g"),
            ScannedFoods.found("3017620422003", product("Nutella", "Ferrero, Nutella", "400 g e", listOf("en:spreads")), foods, hints),
        )
        val messy = product("GREEK  STYLE\tYOGURT\n", " ,  BIO&amp;GUT  , Hofmolkerei", "6 x 150 g", listOf("en:dairies", "en:yogurts", "en:beverages"))
        assertEquals(
            Scanned("4006381333931", ScanSource.FOUND, "Bio&Gut Greek Style Yogurt", "dairy", "fk-33", null, null, "fridge"),
            ScannedFoods.found("4006381333931", messy, foods, hints),
        )
        // With no tags, there is no category and no food: the name alone does not give a food.
        assertEquals(Scanned("1", ScanSource.FOUND, "Whole milk"), ScannedFoods.found("1", product("Whole milk"), foods, hints))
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
