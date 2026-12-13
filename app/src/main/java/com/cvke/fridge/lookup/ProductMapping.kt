package com.cvke.fridge.lookup

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.inventory.Names
import java.math.BigDecimal

/** Turn Open Food Facts fields into editable values for the add form. */
object ProductNames {
    /** Add the first brand if it fits and the name does not already include a brand. */
    fun of(product: LookedUpProduct): String {
        val name = clean(product.name)
        val brands = product.brands.orEmpty().split(',').map(::clean).filter { it.isNotEmpty() }
        val nameWords = FoodMatch.words(name).toSet()
        val brandInName = brands.any { brand -> FoodMatch.words(brand).firstOrNull()?.let { it in nameWords } == true }
        val withBrand = brands.firstOrNull()?.takeUnless { brandInName }?.let { "$it $name" }
        return withBrand?.takeIf { it.length <= Names.MAX_FOOD_LENGTH } ?: Names.truncate(name, Names.MAX_FOOD_LENGTH)
    }

    private val entities = mapOf("&amp;" to "&", "&quot;" to "\"", "&#39;" to "'", "&apos;" to "'", "&lt;" to "<", "&gt;" to ">")

    private val controls = Regex("""\p{Cc}""")

    private fun clean(text: String): String {
        val decoded = entities.entries.fold(text.replace(controls, " ")) { value, (entity, char) -> value.replace(entity, char) }
        val plain = Names.clean(decoded)
        val letters = plain.filter(Char::isLetter)
        return if (letters.length > 3 && letters.none(Char::isLowerCase)) capitalizeWords(plain) else plain
    }

    /** "COCA-COLA ZERO" becomes "Coca-Cola Zero". */
    private fun capitalizeWords(text: String): String = buildString {
        text.forEachIndexed { index, char ->
            val startsWord = index == 0 || !text[index - 1].isLetter()
            append(if (startsWord) char.titlecaseChar() else char.lowercaseChar())
        }
    }
}

/** The first matching tag wins, so canned tuna is canned and pizza with cheese is a meal (ADR 0017). */
object ProductCategories {
    private val rules: List<Pair<Category, Set<String>>> = listOf(
        Category.CANNED to setOf("en:canned-foods"),
        Category.MEALS to setOf("en:meals", "en:sandwiches", "en:hummus"),
        Category.DAIRY to setOf("en:dairies", "en:eggs"),
        Category.MEAT to setOf("en:meats-and-their-products", "en:meats", "en:poultries", "en:fishes", "en:seafood"),
        Category.BEVERAGE to setOf("en:beverages"),
        Category.BAKERY to setOf("en:breads", "en:biscuits-and-cakes", "en:pastries", "en:viennoiseries"),
        Category.SNACKS to setOf("en:snacks", "en:confectioneries", "en:chocolates", "en:desserts", "en:nuts"),
        Category.BAKING to setOf(
            "en:vegetable-oils", "en:animal-fats", "en:sweeteners", "en:herbs-and-spices", "en:salts", "en:flours",
            "en:cooking-helpers",
        ),
        Category.CONDIMENT to setOf("en:condiments", "en:sauces", "en:spreads"),
        Category.GRAINS to setOf("en:cereals-and-their-products", "en:pastas", "en:legumes-and-their-products", "en:seeds"),
        Category.PRODUCE to setOf("en:fruits", "en:vegetables", "en:fruit-based-foods", "en:vegetables-based-foods"),
    )

    /** The category of the tags, or null when no rule matches. Case has no effect. */
    fun of(tags: List<String>): Category? {
        val all = tags.mapTo(HashSet()) { it.lowercase() }
        return rules.firstOrNull { (_, ruleTags) -> ruleTags.any { it in all } }?.first
    }
}

/**
 * Finds the food of the table of foods that a product name clearly names, for the expiry estimate.
 *
 * 1. A food is a candidate when each word of its name is a word of the product name. A word with an "s" at the end is
 *    the same as the word without it ("Eggs" and "egg").
 * 2. When the category tags give a category, only the foods of that category are candidates. "Milk chocolate" is
 *    then not milk.
 * 3. The candidates with the most words in their name stay ("Peanut butter" before "Butter").
 * 4. When these candidates have different names, the name is not clear, and there is no food.
 * 5. When they have the same name, the food with the most other words of the product name in its subtitle and its
 *    keywords is the result. With equal numbers, the first food in the table, which is the usual form of the food.
 */
object FoodMatch {
    fun words(text: String): List<String> = Names.words(text)

    private fun stem(word: String): String =
        if (word.length > 3 && word.endsWith('s') && !word.endsWith("ss")) word.dropLast(1) else word

    private fun stems(text: String): Set<String> = words(text).mapTo(HashSet(), ::stem)

    fun find(productName: String, category: Category?, foods: FoodTable): Food? {
        val words = stems(productName)
        if (words.isEmpty()) return null
        val candidates = foods.foods.mapNotNull { food ->
            if (category != null && food.category != category) return@mapNotNull null
            val name = stems(food.name)
            if (name.isNotEmpty() && words.containsAll(name)) food to name else null
        }
        val most = candidates.maxOfOrNull { it.second.size } ?: return null
        val best = candidates.filter { it.second.size == most }
        if (best.distinctBy { (food, _) -> Names.clean(food.name).lowercase() }.size > 1) return null
        // maxBy keeps the first food in table order on a tie.
        return best.maxBy { (food, name) ->
            val other = (food.keywords + listOfNotNull(food.subtitle)).flatMap(::stems).toSet() - name
            other.count { it in words }
        }.first
    }
}

/** The quantity of a package, from its text on Open Food Facts. */
object PackQuantity {
    private val pattern = Regex("""^(\d{1,5})(?:[.,](\d{1,2}))?\s*(kg|g|gr|ml|cl|dl|l|lt)\.?(?:\s*[e℮])?$""", RegexOption.IGNORE_CASE)

    /**
     * The quantity in thousandths and the unit, when the text is one number and one unit of weight or volume, for
     * example "400 g", "1,5 L", or "70 cl" (700 ml). Other texts are not reliable, and the result is null: more than
     * one package ("6 x 330 ml"), other units ("12 oz"), and numbers with 3 decimals ("1.000 g" can be 1 g or 1000 g).
     */
    fun parse(text: String): Pair<Long, MeasureUnit>? {
        val match = pattern.matchEntire(text.trim()) ?: return null
        val (whole, fraction, unitText) = match.destructured
        val number = BigDecimal(if (fraction.isEmpty()) whole else "$whole.$fraction")
        val (factor, unit) = when (unitText.lowercase()) {
            "kg" -> 1 to MeasureUnit.KG
            "g", "gr" -> 1 to MeasureUnit.G
            "ml" -> 1 to MeasureUnit.ML
            "cl" -> 10 to MeasureUnit.ML
            "dl" -> 100 to MeasureUnit.ML
            else -> 1 to MeasureUnit.L
        }
        val thousandths = number.multiply(BigDecimal(factor)).movePointRight(3)
        if (thousandths.signum() <= 0 || thousandths > MAX_THOUSANDTHS) return null
        return thousandths.longValueExact() to unit
    }

    /** The largest quantity of a form: 99999.999. */
    private val MAX_THOUSANDTHS = BigDecimal(99_999_999)
}
