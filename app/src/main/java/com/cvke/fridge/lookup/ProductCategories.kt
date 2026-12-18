// Use the package tags to restrict the foods that can match a scan.
package com.cvke.fridge.lookup

import com.cvke.fridge.core.Category

object ProductCategories {
    private const val MAX_TAGS = 64
    private const val MAX_TAG_LENGTH = 128

    internal fun canRetain(tags: List<String>): Boolean = tags.size <= MAX_TAGS && tags.all { it.length <= MAX_TAG_LENGTH }

    internal val roots = setOf("en:baby-foods", "en:dietary-supplements")

    internal val rules: List<Pair<Category, Set<String>>> = listOf(
        Category.OTHER to roots,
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

    private val excluded = setOf(
        "en:non-food-products", "en:animal-feed", "en:pet-food", "en:pet-foods", "en:pet-supplies",
        "en:cat-food", "en:cat-foods", "en:dog-food", "en:dog-foods",
    )
    private val broad = rules.flatMapTo(HashSet()) { it.second }
    private val formTags = mapOf("en:canned-foods" to CANNED, "en:frozen-foods" to FROZEN)

    internal fun excluded(tags: List<String>): Boolean = tags.any { it.lowercase() in excluded }

    fun of(tags: List<String>): Category? {
        if (excluded(tags)) return null
        val all = tags.mapTo(HashSet()) { it.lowercase() }
        return rules.firstOrNull { (_, ruleTags) -> ruleTags.any { it in all } }?.first
    }

    internal fun named(tags: List<String>): List<Pair<String, Boolean>> = tags.asSequence()
        .map { it.lowercase() }
        .filter { it.startsWith("en:") && it !in formTags }
        .distinct()
        .map { it.removePrefix("en:").replace('-', ' ') to (it !in broad) }
        .toList()

    internal fun formWords(tags: List<String>): Set<String> = tags.mapNotNullTo(LinkedHashSet()) { formTags[it.lowercase()] }
}

internal class CategoryFilter(tags: List<String>) {
    private val category = ProductCategories.of(tags)
    private val roots = tags.map { it.lowercase() }.filter(ProductCategories.roots::contains)
        .flatMapTo(HashSet()) { tagWords(it) }
    private val replacements = tags.asSequence().map { it.lowercase() }.filter { it.startsWith("en:") }
        .map(::tagWords).filter { it.any(substitutes::contains) }
        .map { it - substitutes - qualifiers }.filter { it.isNotEmpty() }.toList()
    private val milkAlternative = replacements.any { it == setOf("milk") }

    fun permits(entry: FoodEntry): Boolean {
        val inCategory = category == entry.food.category ||
            (category == Category.BEVERAGE && milkAlternative && entry.food.category == Category.DAIRY && "milk" in entry.name)
        return inCategory && (roots.isEmpty() || roots.any(entry.vocabulary::contains)) && !replaces(entry)
    }

    fun permitsSpecificTag(entry: FoodEntry): Boolean =
        category !in restrictedCategories && !replaces(entry)

    private fun replaces(entry: FoodEntry): Boolean {
        if (replacements.isEmpty()) return false
        val label = entry.name + entry.subtitleWords
        val substitute = label.any { it in substitutes || it in plantWords }
        if (milkAlternative && entry.food.category == Category.DAIRY && (entry.name.size < 2 || "milk" !in entry.name)) return true
        return replacements.any { words ->
            entry.name == words || (!substitute && (categoryWords[entry.food.category].orEmpty().containsAll(words) ||
                (entry.name.containsAll(words) && words != setOf("milk"))))
        }
    }

    private companion object {
        val restrictedCategories = setOf(Category.MEAT, Category.MEALS, Category.DAIRY, Category.PRODUCE, Category.OTHER, Category.LEFTOVERS)
        val substitutes = setOf("substitute", "analogue", "analog", "alternative", "imitation", "replacer", "replacement")
        val plantWords = setOf("plant", "vegan", "vegetarian")
        val qualifiers = plantWords + setOf("based", "and", "or", "of", "for", "to")

        fun tagWords(tag: String): Set<String> = foodTokens(tag.removePrefix("en:")).mapTo(HashSet(), ::singular)

        val categoryWords = ProductCategories.rules.associate { (category, tags) ->
            category to tags.flatMapTo(HashSet(), ::tagWords)
        }
    }
}
