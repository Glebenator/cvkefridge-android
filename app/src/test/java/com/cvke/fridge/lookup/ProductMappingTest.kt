// Check the values that a product lookup gives to the add form.
package com.cvke.fridge.lookup

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.core.StorageKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProductMappingTest {
    private companion object {
        val foods = FoodTable.decode(File("../spec/foods.json").readText())
    }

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
        assertEquals(
            Scanned("4006381333931", ScanSource.FOUND, "Bio&Gut Greek Strained Yogurt", "dairy", "fk-33", null, null, "fridge", tags = messy.categories),
            ScannedFoods.found("4006381333931", messy, foods, hints),
        )

        assertEquals(Scanned("1", ScanSource.FOUND, "Whole milk", choices = listOf("fk-27")), ScannedFoods.found("1", product("Whole milk"), foods, hints))
        assertNull(ScannedFoods.found("1", product("Mystery snack"), foods, hints).category)
    }

    @Test
    fun excessiveEvidenceCannotGiveAPartialMatchOrFillTheSavedForm() {
        for (tags in listOf(List(70) { "en:dairies" }, listOf("en:dairies", "en:" + "x".repeat(200)))) {
            val result = ScannedFoods.found("1", product("Butter", categories = tags), foods, hints)
            assertNull(result.tags)
            assertNull(result.foodId)
            assertEquals(emptyList<String>(), result.choices)
        }
        val name = "Butter " + " ".repeat(90) + "chicken"
        val result = ScannedFoods.found("1", product(name, categories = listOf("en:dairies")), foods, hints)
        assertNull(result.foodId)
        assertEquals(emptyList<String>(), result.choices)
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
