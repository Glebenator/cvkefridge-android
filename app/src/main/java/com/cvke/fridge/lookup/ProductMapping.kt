// Convert the package name, tags and quantity to values for the add form.
package com.cvke.fridge.lookup

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.inventory.Names
import java.math.BigDecimal

object ProductNames {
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

    private fun capitalizeWords(text: String): String = buildString {
        text.forEachIndexed { index, char ->
            val possessive = char == 'S' && index >= 2 && text[index - 1] in "'’" &&
                text[index - 2].isLetter() && text.getOrNull(index + 1)?.isLetter() != true
            val startsWord = index == 0 || (!text[index - 1].isLetter() && !possessive)
            append(if (startsWord) char.titlecaseChar() else char.lowercaseChar())
        }
    }
}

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

    fun of(tags: List<String>): Category? {
        val all = tags.mapTo(HashSet()) { it.lowercase() }
        return rules.firstOrNull { (_, ruleTags) -> ruleTags.any { it in all } }?.first
    }
}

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

        return best.maxBy { (food, name) ->
            val other = (food.keywords + listOfNotNull(food.subtitle)).flatMap(::stems).toSet() - name
            other.count { it in words }
        }.first
    }
}

object PackQuantity {
    private val pattern = Regex("""^(\d{1,5})(?:[.,](\d{1,2}))?\s*(kg|g|gr|ml|cl|dl|l|lt)\.?(?:\s*[e℮])?$""", RegexOption.IGNORE_CASE)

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

    private val MAX_THOUSANDTHS = BigDecimal(99_999_999)
}
