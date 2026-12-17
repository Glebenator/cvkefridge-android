// Check the values that a product lookup gives to the add form.
package com.cvke.fridge.lookup

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.core.StorageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProductMappingTest {
    private fun food(id: String, name: String, subtitle: String?, category: Category, vararg keywords: String) =
        Food(id, name, subtitle, category, keywords.toList(), mapOf(StorageKind.FRIDGE to 7))

    private val foods = FoodTable(
        listOf(
            food("fk-1", "Butter", null, Category.DAIRY, "butter"),
            food("fk-3", "Cheese", "hard such as cheddar, swiss, block parmesan", Category.DAIRY, "cheese", "cheddar", "swiss", "parmesan"),
            food("fk-4", "Cheese", "parmesan; shredded or grated", Category.DAIRY, "cheese", "parmesan", "shredded", "grated"),
            food("fk-7", "Cheese", "soft such as brie, bel paese, goat", Category.DAIRY, "cheese", "brie", "bel paese", "goat"),
            food("fk-21", "Eggs", "in shell", Category.DAIRY, "eggs", "in shell", "egg", "shell"),
            food("fk-23", "Eggs", "hard boiled cooked", Category.DAIRY, "eggs", "egg", "hard boiled cooked", "boiled", "hard boiled"),
            food("fk-27", "Milk", "plain or flavored", Category.DAIRY, "milk", "plain", "flavored", "flavor"),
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
        assertEquals(
            "Bio&Gut Greek Style Yogurt",
            ProductNames.of(product("GREEK  STYLE\tYOGURT\n", " ,  BIO&amp;GUT  , Hofmolkerei")),
        )
        assertEquals("Ben \"n\" Jerry's Cookie Dough", ProductNames.of(product("Ben &quot;n&quot; Jerry's Cookie Dough")))

        assertEquals("UHT Milk", ProductNames.of(product("UHT Milk")))
        assertEquals("BBQ", ProductNames.of(product("BBQ")))
    }

    @Test
    fun aPossessiveBrandKeepsItsLowercaseEnding() {
        assertEquals("Goodfella's Pizza", ProductNames.of(product("PIZZA", "GOODFELLA'S")))
        assertEquals("Farmer’s Oats", ProductNames.of(product("FARMER’S OATS")))
        assertEquals("O'Neill's Bread", ProductNames.of(product("BREAD", "O&#39;NEILL&#39;S")))
        assertEquals("Coca-Cola Zero", ProductNames.of(product("COCA-COLA ZERO")))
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

        assertNull(ProductCategories.of(listOf("en:meat-analogues", "en:meat-alternatives", "en:plant-based-foods")))
        assertNull(ProductCategories.of(listOf("fr:pates-a-tartiner")))
        assertNull(ProductCategories.of(emptyList()))
    }

    @Test
    fun theOrderOfTheRulesDecidesForProductsWithTagsOfTwoCategories() {
        assertEquals(Category.CANNED, ProductCategories.of(listOf("en:seafood", "en:fishes", "en:canned-foods", "en:canned-fishes", "en:tunas")))

        assertEquals(Category.CANNED, ProductCategories.of(listOf("en:meals", "en:soups", "en:canned-foods", "en:canned-meals", "en:canned-soups")))

        assertEquals(Category.MEALS, ProductCategories.of(listOf("en:meals", "en:pizzas", "en:dairies", "en:cheeses")))

        assertEquals(Category.MEALS, ProductCategories.of(listOf("en:condiments", "en:sauces", "en:dips", "en:spreads", "en:hummus")))

        assertEquals(Category.MEAT, ProductCategories.of(listOf("en:meats-and-their-products", "en:prepared-meats", "en:hams")))

        assertEquals(
            Category.BAKERY,
            ProductCategories.of(listOf("en:snacks", "en:sweet-snacks", "en:sweet-pastries-and-pies", "en:viennoiseries", "en:croissants")),
        )
        assertEquals(Category.BAKERY, ProductCategories.of(listOf("en:snacks", "en:sweet-snacks", "en:biscuits-and-cakes", "en:biscuits")))

        assertEquals(Category.BAKERY, ProductCategories.of(listOf("en:cereals-and-their-products", "en:breads", "en:tortillas")))

        assertEquals(Category.SNACKS, ProductCategories.of(listOf("en:sweet-snacks", "en:chocolates", "en:cooking-helpers")))

        assertEquals(Category.BAKING, ProductCategories.of(listOf("en:condiments", "en:salts", "en:table-salts")))
        assertEquals(Category.BAKING, ProductCategories.of(listOf("en:condiments", "en:herbs-and-spices", "en:spices", "en:cinnamon")))
        assertEquals(Category.BAKING, ProductCategories.of(listOf("en:spreads", "en:sweet-spreads", "en:sweeteners", "en:honeys")))

        assertEquals(Category.CONDIMENT, ProductCategories.of(listOf("en:spreads", "en:fats", "en:sweet-spreads", "en:hazelnut-spreads")))

        assertEquals(
            Category.CONDIMENT,
            ProductCategories.of(listOf("en:legumes-and-their-products", "en:spreads", "en:nut-butters", "en:peanut-butters")),
        )

        assertEquals(Category.DAIRY, ProductCategories.of(listOf("en:fats", "en:animal-fats", "en:spreads", "en:dairies", "en:butters")))
    }

    @Test
    fun aFoodMatchesWhenEachWordOfItsNameIsInTheProductName() {
        assertEquals("fk-33", FoodMatch.find("Greek Style Yogurt", Category.DAIRY, foods)?.id)
        assertEquals("fk-1", FoodMatch.find("Salted Butter", Category.DAIRY, foods)?.id)

        assertEquals("fk-387", FoodMatch.find("Smooth Peanut Butter", null, foods)?.id)

        assertEquals("fk-21", FoodMatch.find("Free range egg", Category.DAIRY, foods)?.id)

        assertNull(FoodMatch.find("Buttermilk pancakes", null, foods))
    }

    @Test
    fun theCategoryOfTheTagsLimitsTheFoods() {
        assertEquals("fk-27", FoodMatch.find("Whole Milk", Category.DAIRY, foods)?.id)

        assertNull(FoodMatch.find("Smooth Peanut Butter", Category.BEVERAGE, foods))
        assertNull(FoodMatch.find("Canned Tuna", Category.MEAT, foods))
    }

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

        assertNull(foodOf("Spaghetti", listOf("en:pastas", "en:dry-pastas", "en:spaghetti")))
    }

    @Test
    fun twoDifferentFoodsInTheNameGiveNoFood() {
        assertNull(FoodMatch.find("Milk Chocolate", null, foods))
        assertNull(FoodMatch.find("Butter Chicken", null, foods))
        assertNull(FoodMatch.find("Cocoa", null, foods))
        assertNull(FoodMatch.find("", null, foods))
    }

    @Test
    fun theKeywordsChooseBetweenFoodsWithTheSameName() {
        assertEquals("fk-4", FoodMatch.find("Grated Parmesan Cheese", Category.DAIRY, foods)?.id)
        assertEquals("fk-7", FoodMatch.find("French Brie Cheese", Category.DAIRY, foods)?.id)

        assertEquals("fk-3", FoodMatch.find("Cheese", Category.DAIRY, foods)?.id)
        assertEquals("fk-21", FoodMatch.find("Large Eggs", Category.DAIRY, foods)?.id)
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

        assertEquals("dairy", ScannedFoods.found("1", product("Whole milk"), foods, hints).category)
        assertNull(ScannedFoods.found("1", product("Mystery snack"), foods, hints).category)
    }

    @Test
    fun aFoundProductGetsTheStorageKindOfItsStorageHint() {
        fun kind(product: LookedUpProduct) = ScannedFoods.found("1", product, foods, hints).storageKind

        assertEquals("freezer", kind(product("Ristorante Mozzarella", categories = listOf("en:meals", "en:frozen-pizzas"))))

        assertEquals("fridge", kind(product("Pizza dough", categories = listOf("en:frozen-pizzas"), storageText = "Keep at +4°C")))
        assertEquals("freezer", kind(product("Peas", storageText = "Bei -18 °C mindestens haltbar bis: siehe Seite")))

        assertNull(kind(product("Whole milk", categories = listOf("en:dairies"), storageText = "After opening keep at 7°C")))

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
