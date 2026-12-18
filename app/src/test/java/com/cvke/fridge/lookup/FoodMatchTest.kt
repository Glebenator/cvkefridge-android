// Check automatic matches, explicit choices and conflicts with the pinned food table.
package com.cvke.fridge.lookup

import com.cvke.fridge.core.AfterDateClass
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.StorageKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoodMatchTest {
    private companion object {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
    }

    private fun scan(name: String, vararg tags: String) = FoodMatch.find(name, tags.toList(), table)

    private fun one(id: String) = FoodChoice.One(checkNotNull(table.food(id)))

    private fun forms(vararg ids: String) = FoodChoice.Forms(ids.map { checkNotNull(table.food(it)) })

    @Test
    fun aPackageNamesItsFoodByItsNameOrAlias() {
        assertEquals(one("fk-33"), scan("Greek Yogurt", "en:dairies"))
        assertEquals(FoodChoice.None, scan("Greek Style Yogurt", "en:dairies"))
        assertEquals(one("fk-1"), scan("Salted Butter", "en:dairies"))
        assertEquals(one("fk-515"), scan("Honey Roast Sliced Ham", "en:meats-and-their-products", "en:prepared-meats", "en:hams"))
        assertNull(scan("Honey Roast Sliced Ham", "en:hams").food)
        assertEquals(one("fk-43"), scan("5% Fat Beef Mince", "en:ground-beef"))
        assertEquals(one("fk-43"), scan("5% Fat Beef Mince", "en:meats", "en:beef", "en:ground-beef"))
        assertEquals(one("fk-14"), scan("Double Cream", "en:creams"))
        assertEquals(one("fk-14"), scan("Double Cream", "en:dairies", "en:creams"))
        assertEquals(one("fk-195"), scan("Soft White Sliced Bread", "en:breads"))
        assertEquals(forms("fk-195"), scan("Soft White Sliced Bread"))
        assertEquals(one("fk-27"), scan("Whole Milk", "en:dairies"))
        assertEquals(one("fk-23"), scan("Hard boiled egg", "en:eggs"))
        assertEquals(one("fk-4"), scan("Grated Parmesan Cheese", "en:dairies"))
        assertEquals(one("fk-7"), scan("French Brie Cheese", "en:dairies"))
        assertEquals(FoodChoice.None, scan("Buttermilk pancakes", "en:dairies"))
    }

    @Test
    fun pantryFoodsNeedTheRightForm() {
        assertEquals(forms("fk-387", "fk-488", "fk-489"), scan("Smooth Peanut Butter", "en:spreads", "en:peanut-butters"))
        assertEquals(FoodChoice.None, scan("Smooth Peanut Butter", "en:beverages"))
        assertEquals(FoodChoice.None, scan("Canned Tuna", "en:meats"))
        assertEquals(one("fk-618"), scan("Canned Tuna in Water", "en:fishes", "en:canned-foods", "en:tunas"))
        assertEquals(one("fk-618"), scan("Tuna in Olive Oil", "en:canned-foods", "en:fishes", "en:tunas"))
        assertEquals(one("fk-335"), scan("Spaghetti Pasta", "en:pastas", "en:dry-pastas", "en:spaghetti"))
        assertNull(scan("Spaghetti", "en:pastas", "en:dry-pastas", "en:spaghetti").food)
        assertEquals(one("fk-468"), scan("Iodized Table Salt", "en:condiments", "en:salts", "en:table-salts"))
        assertEquals(one("fk-216"), scan("Dark Chocolate 70%", "en:snacks", "en:chocolates", "en:dark-chocolates"))
        assertEquals(FoodChoice.None, scan("Cooked Bacon", "en:meats", "en:bacons"))
        assertEquals(FoodChoice.None, scan("Ready to eat lentils", "en:legumes-and-their-products"))
    }

    @Test
    fun theTagsForPlantMilkDoNotGiveTheMilkOfAnotherPlant() {
        val tags = listOf("en:beverages", "en:plant-based-beverages", "en:milk-substitutes")
        val names = mapOf(
            "Unsweetened Almond Milk" to "fk-427",
            "Organic Soya Milk" to "fk-421",
            "Original Rice Milk" to "fk-428",
            "Coconut Milk Drink" to "fk-429",
        )
        for ((name, id) in names) {
            assertEquals(name, one(id), FoodMatch.find(name, tags, table))
            assertEquals(name, one(id), FoodMatch.find(name, tags.reversed(), table))
        }
        for (name in listOf("Hazelnut Milk", "Oat Drink Barista Edition", "Oatly Oat Milk", "Whole Milk", "Butter")) {
            assertEquals(name, FoodChoice.None, FoodMatch.find(name, tags, table))
        }
        assertEquals(FoodChoice.None, FoodMatch.named("Oat milk", table))
    }

    @Test
    fun incompatibleTagsOverrideTheNameOfAnIngredient() {
        assertEquals(FoodChoice.None, scan("Chicken in Jelly Cat Food", "en:pet-food", "en:cat-food"))
        assertEquals(FoodChoice.None, scan("Chicken", "en:poultries", "en:dog-food"))
        assertEquals(FoodChoice.None, scan("Tuna cat food", "en:fishes", "en:canned-foods"))
        assertEquals(FoodChoice.None, scan("Butter", "en:non-food-products", "en:dairies"))
        assertEquals(FoodChoice.None, scan("Milk Powder", "en:baby-foods", "en:milk-powders"))
        assertEquals(FoodChoice.None, scan("Butter", "en:unknown"))
        assertEquals(FoodChoice.None, scan("Chicken", "en:meals", "en:chickens"))
        assertEquals(FoodChoice.None, scan("Chicken", "en:poultries", "en:soups"))
        assertEquals(FoodChoice.None, scan("Hot Dogs", "en:meats", "en:hot-dogs", "en:meat-alternatives"))
        assertEquals(FoodChoice.None, scan("Cheddar", "en:dairies", "en:cheese-substitutes"))
        assertEquals(one("fk-331"), scan("Garden Peas", "en:frozen-foods", "en:frozen-vegetables", "en:frozen-peas"))
        assertEquals(FoodChoice.None, scan("Garden Peas", "en:plant-based-foods", "en:frozen-foods"))
    }

    @Test
    fun aLongTagListPreservesFormsAndRejectsConflictsAtEitherEnd() {
        for (size in listOf(16, 32, 64)) {
            val related = List(size - 1) { index ->
                ("en:" + "-".repeat(index) + "cheddar-cheese").padEnd(128, '-')
            }
            val tags = listOf("en:dairies") + related
            assertEquals(forms("fk-3", "fk-5"), FoodMatch.find("Acme", tags, table))
            assertEquals(forms("fk-3", "fk-5"), FoodMatch.find("Mature Cheddar", tags.reversed(), table))
            val conflict = tags.dropLast(1) + "en:pet-food"
            assertEquals(FoodChoice.None, FoodMatch.find("Mature Cheddar", conflict, table))
            assertEquals(FoodChoice.None, FoodMatch.find("Mature Cheddar", conflict.reversed(), table))
            val mixed = listOf("en:dairies", "en:cheeses", "en:cheddars") + List(size - 4) { "fr:fromages-regionaux-$it" } +
                "en:cheese-substitutes"
            assertEquals(FoodChoice.None, FoodMatch.find("Mature Cheddar", mixed, table))
        }
        val limit = List(64) { "en:cheddar-cheese-$it".padEnd(128, '-') }
        assertEquals(FoodChoice.None, FoodMatch.find("Cheddar", limit, table))
        assertEquals(FoodChoice.None, FoodMatch.find("Cheddar", limit + "en:dairies", table))
        assertEquals(FoodChoice.None, FoodMatch.find("Cheddar", listOf("en:dairies", "a".repeat(129)), table))
    }

    @Test
    fun tagsRefineTheNameAndCannotSupplyAnUnrelatedFood() {
        val tags = arrayOf("en:meats", "en:hot-dogs")
        assertEquals(one("fk-98"), scan("Hot Dogs", *tags))
        assertEquals(forms("fk-98"), scan("Würstchen", *tags))
        assertEquals(forms("fk-1"), scan("Lurpak", "en:dairies", "en:butters"))
        assertEquals(forms("fk-7"), scan("Brie de Meaux", "en:dairies", "en:cheeses"))
        assertEquals(forms("fk-618"), scan("Tuna with Beans", "en:canned-foods", "en:fishes", "en:tunas"))
        for (name in listOf("Tomato soup", "Bratwurst", "Chocolate cake", "Cheddar", "Tofu wieners")) {
            assertEquals(name, FoodChoice.None, scan(name, *tags))
        }
        assertEquals(one("fk-571"), scan("Pizza", "en:meals", "en:frozen-pizzas"))
        assertEquals(forms("fk-571"), scan("Pizza", "en:meals", "en:pizzas"))
        assertEquals(forms("fk-335"), scan("Pasta", "en:pastas"))
        assertEquals(forms("fk-1"), scan("Salted Butter"))
        assertEquals(FoodChoice.None, scan("Homemade Bread", "en:breads"))
        assertEquals(FoodChoice.None, scan("Leftover pizza", "en:meals"))
        assertEquals(FoodChoice.None, scan("Unknown product"))
        assertEquals(FoodChoice.None, scan(""))
    }

    @Test
    fun formsStaySeparateUntilTheWordsSelectOne() {
        assertEquals(forms("fk-3", "fk-5"), scan("Mature Cheddar", "en:dairies", "en:cheeses", "en:cheddar-cheese"))
        assertEquals(one("fk-3"), scan("Cheddar block", "en:dairies", "en:cheeses"))
        assertEquals(one("fk-5"), scan("Shredded Cheddar Cheese", "en:dairies", "en:cheeses"))
        assertEquals(forms("fk-21", "fk-22", "fk-23"), scan("Large Eggs", "en:eggs"))
        assertEquals(one("fk-21"), scan("Free range eggs", "en:eggs"))
        assertEquals(forms("fk-116", "fk-117"), scan("Chicken Breast", "en:meats", "en:poultries"))
        assertEquals(forms("fk-164", "fk-165", "fk-166", "fk-167"), scan("Smoked salmon", "en:fishes", "en:smoked-salmons"))
        assertEquals(one("fk-165"), scan("Hot smoked salmon vacuum pack", "en:fishes", "en:smoked-salmons"))
        assertEquals(forms("fk-94", "fk-95", "fk-96", "fk-677"), FoodMatch.named("Uncooked fresh ham", table))
        assertEquals(FoodChoice.None, FoodMatch.named("Ham", table))
        assertEquals(FoodChoice.None, FoodMatch.named("Cheese", table))
    }

    @Test
    fun negationPreparationAndWordOrderCanRuleOutAnEstimate() {
        assertEquals(FoodChoice.None, scan("Pizza not frozen", "en:meals", "en:frozen-pizzas"))
        assertEquals(FoodChoice.None, scan("Non-smoked salmon", "en:fishes", "en:smoked-salmons"))
        assertEquals(FoodChoice.None, scan("Egg pasta", "en:pastas", "en:dry-pastas"))
        assertEquals(FoodChoice.None, scan("Pasta with eggs", "en:pastas", "en:dry-pastas"))
        assertEquals(one("fk-335"), scan("Pasta without eggs", "en:pastas", "en:dry-pastas"))
        assertEquals(FoodChoice.None, scan("Dry pasta", "en:pastas", "en:fresh-pastas"))
        assertEquals(FoodChoice.None, scan("Chicken Kiev", "en:meats", "en:chickens"))
        assertEquals(FoodChoice.None, scan("Cooked chicken breast", "en:meats"))
        assertEquals(FoodChoice.None, scan("Chocolate Milk", "en:chocolates"))
        assertNull(scan("Sugar-free milk", "en:dairies", "en:milks").food)
        for (name in listOf("Butter chicken", "Peanut butter", "Butter-free", "Non-dairy butter", "Powdered butter", "Opened butter")) {
            assertEquals(name, FoodChoice.None, scan(name, "en:dairies", "en:butters"))
        }
        val chocolate = Food("a", "Chocolate", null, Category.SNACKS, emptyList(), emptyMap(), aliases = listOf("milk chocolate"))
        val foods = FoodTable(listOf(chocolate))
        assertEquals(FoodChoice.One(chocolate), FoodMatch.named("Milk chocolate", foods))
        assertEquals(FoodChoice.None, FoodMatch.named("Chocolate milk", foods))
        assertEquals(FoodChoice.None, FoodMatch.find("Chocolate milk", listOf("en:snacks"), foods))
        assertEquals(false, FoodMatch.keeps(chocolate, "Chocolate milk", foods))
    }

    @Test
    fun tableOrderAndCommonFlagsOnlyAffectPresentation() {
        val food = Food("a", "Soup", "fresh", Category.MEALS, emptyList(), mapOf(StorageKind.FRIDGE to 2), common = true)
        val frozen = food.copy(id = "b", subtitle = "frozen", days = mapOf(StorageKind.FREEZER to 180), common = false)
        val home = food.copy(id = "c", subtitle = "homemade")
        for (rows in listOf(listOf(food, frozen, home), listOf(home, frozen, food))) {
            val foods = FoodTable(rows)
            assertEquals(FoodChoice.Forms(rows), FoodMatch.named("Soup", foods))
            assertEquals(FoodChoice.Forms(rows.filterNot { it == home }), FoodMatch.find("Soup", listOf("en:meals"), foods))
            assertEquals(FoodChoice.One(frozen), FoodMatch.find("Soup", listOf("en:meals", "en:frozen-foods"), foods))
        }
        val five = FoodTable(List(5) { food.copy(id = it.toString(), subtitle = "Type $it") })
        assertEquals(FoodChoice.None, FoodMatch.named("Soup", five))
        assertEquals(FoodChoice.None, FoodMatch.find("Soup", listOf("en:meals"), five))
    }

    @Test
    fun aPackageStateThatOnlyTheDaysImplyCannotBeConfirmed() {
        val row = Food("a", "Sauce", null, Category.CONDIMENT, emptyList(), mapOf(StorageKind.PANTRY to 180), afterDate = AfterDateClass.STRICT)
        val label = row.copy(subtitle = "commercial, shelf-stable")
        val tags = listOf("en:sauces")
        assertEquals(FoodChoice.None, FoodMatch.find("Sauce", tags, FoodTable(listOf(row))))
        assertEquals(FoodChoice.Forms(listOf(label)), FoodMatch.find("Sauce", tags, FoodTable(listOf(label))))
        assertEquals(FoodChoice.None, FoodMatch.named("Sauce", FoodTable(listOf(label))))
    }
}
