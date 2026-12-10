package com.cvke.fridge.lookup

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.inventory.Names
import java.math.BigDecimal

// The rules that change a product of Open Food Facts into the values of the add form. The shared specification has
// no rules for this yet. They are in the app as the smallest rules that work, and they must go into the
// specification, so that the iOS app fills in the same values. Each rule compares whole words or whole tags, never a
// part of a word (section 2 of the plan in the cvkefridge repository).

/** The name of a looked-up product for the inventory. */
object ProductNames {
    /**
     * The brand and the product name, for example "Ferrero Nutella". The brand is not added when the name already
     * has the first word of one of the brands ("Coca-Cola Original" from "COCA-COLA SERVICES SA/NV"). A text in
     * capital letters only gets a capital letter at the start of each word. The result has not more than
     * [Names.MAX_FOOD_LENGTH] characters: a longer name loses the brand, and then the words at the end.
     */
    fun of(product: LookedUpProduct): String {
        val name = clean(product.name)
        val brands = product.brands.orEmpty().split(',').map(::clean).filter { it.isNotEmpty() }
        val nameWords = FoodMatch.words(name).toSet()
        val brandInName = brands.any { brand -> FoodMatch.words(brand).firstOrNull()?.let { it in nameWords } == true }
        val withBrand = brands.firstOrNull()?.takeUnless { brandInName }?.let { "$it $name" }
        return shorten(withBrand?.takeIf { it.length <= Names.MAX_FOOD_LENGTH } ?: name)
    }

    private val entities = mapOf("&amp;" to "&", "&quot;" to "\"", "&#39;" to "'", "&apos;" to "'", "&lt;" to "<", "&gt;" to ">")

    private fun clean(text: String): String {
        // A tab or a line break between two words is a space.
        var plain = text.map { if (it.isISOControl()) ' ' else it }.joinToString("")
        entities.forEach { (entity, char) -> plain = plain.replace(entity, char) }
        plain = Names.clean(plain)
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

    /** The text cut after the last whole word that fits, or after [Names.MAX_FOOD_LENGTH] characters. */
    private fun shorten(text: String): String {
        if (text.length <= Names.MAX_FOOD_LENGTH) return text
        val cut = text.take(Names.MAX_FOOD_LENGTH + 1).lastIndexOf(' ').takeIf { it > 0 } ?: Names.MAX_FOOD_LENGTH
        return text.take(cut).trimEnd()
    }
}

/**
 * The category of a looked-up product from its category tags. A rule matches a whole tag of the taxonomy of Open Food
 * Facts. The tags of a product include the parent categories, so a few general tags are sufficient. The rules apply
 * in this order, and the first category that matches is the result. ADR 0017 in the cvkefridge repository has the
 * reasons for the order and for each tag. The main ones:
 *
 * - canned comes first: canned tuna is canned, not meat, and canned soup is canned, not a meal.
 * - meals comes before dairy and meat: a pizza with cheese is a meal.
 * - bakery comes before snacks: the taxonomy puts biscuits, cakes, and pastries under the sweet snacks.
 * - snacks comes before baking: chocolate for cooking is a snack, as the food "Chocolate".
 * - baking comes before condiment: salt and spices are under the condiments. It uses the oils and the animal fats,
 *   not all fats, because some spreads have the tag of the fats.
 * - condiment comes before grains: peanut butter is a spread and also a legume product.
 *
 * The category of each food of the table agrees with these rules, because [FoodMatch] looks only at the foods of the
 * category of the product.
 */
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
    private class CachedMatchIndex(val table: FoodTable, val index: MatchIndex)

    @Volatile
    private var cachedMatchIndex: CachedMatchIndex? = null

    private val indexCache = java.util.WeakHashMap<FoodTable, MatchIndex>()

    private fun isWordChar(c: Char): Boolean {
        if (c <= 'z') {
            return (c in 'a'..'z') || (c in '0'..'9') || (c in 'A'..'Z')
        }
        if (Character.isLetter(c) || Character.isDigit(c)) return true
        val type = Character.getType(c)
        return type == Character.LETTER_NUMBER.toInt() || type == Character.OTHER_NUMBER.toInt()
    }

    /** The words of a text in lower case. */
    fun words(text: String): List<String> {
        val lower = text.lowercase()
        val len = lower.length
        var start = -1
        var list: ArrayList<String>? = null
        for (i in 0 until len) {
            if (isWordChar(lower[i])) {
                if (start < 0) start = i
            } else if (start >= 0) {
                if (list == null) list = ArrayList(4)
                list.add(lower.substring(start, i))
                start = -1
            }
        }
        if (start >= 0) {
            if (list == null) return listOf(if (start == 0) lower else lower.substring(start, len))
            list.add(lower.substring(start, len))
        }
        return list ?: emptyList()
    }

    private fun stem(word: String): String = if (word.length > 3 && word.endsWith('s') && !word.endsWith("ss")) word.dropLast(1) else word

    private fun stems(text: String): Set<String> {
        val w = words(text)
        if (w.isEmpty()) return emptySet()
        val set = LinkedHashSet<String>(w.size * 2)
        for (i in w.indices) set.add(stem(w[i]))
        return set
    }

    private class IndexedMatchFood(
        val tableIndex: Int,
        val food: Food,
        val cleanLowName: String,
        val nameStems: Array<String>,
        val otherStems: Array<String>,
    )

    private class MatchIndex(foods: FoodTable) {
        val entries: Array<IndexedMatchFood>
        val byFirstStem: HashMap<String, IntArray>

        init {
            val list = foods.foods
            val n = list.size
            val buckets = HashMap<String, ArrayList<Int>>(n)
            entries = Array(n) { i ->
                val food = list[i]
                val nameSet = stems(food.name)
                val nameArr = nameSet.toTypedArray()
                val otherSet = LinkedHashSet<String>()
                for (kw in food.keywords) {
                    for (s in stems(kw)) if (s !in nameSet) otherSet.add(s)
                }
                food.subtitle?.let { sub ->
                    for (s in stems(sub)) if (s !in nameSet) otherSet.add(s)
                }
                if (nameArr.isNotEmpty()) {
                    buckets.getOrPut(nameArr[0]) { ArrayList(4) }.add(i)
                }
                IndexedMatchFood(i, food, Names.clean(food.name).lowercase(), nameArr, otherSet.toTypedArray())
            }
            byFirstStem = HashMap<String, IntArray>(buckets.size * 4 / 3 + 1).apply {
                for ((k, v) in buckets) put(k, v.toIntArray())
            }
        }
    }

    private fun indexOf(foods: FoodTable): MatchIndex {
        val cached = cachedMatchIndex
        if (cached != null && cached.table === foods) return cached.index
        return synchronized(indexCache) {
            indexCache.getOrPut(foods) { MatchIndex(foods) }.also {
                cachedMatchIndex = CachedMatchIndex(foods, it)
            }
        }
    }

    fun find(productName: String, category: Category?, foods: FoodTable): Food? {
        val words = stems(productName)
        if (words.isEmpty() || foods.foods.isEmpty()) return null
        val index = indexOf(foods)
        val entries = index.entries

        var bestSize = 0
        var best: ArrayList<IndexedMatchFood>? = null

        for (stem in words) {
            val bucket = index.byFirstStem[stem] ?: continue
            for (k in bucket.indices) {
                val entry = entries[bucket[k]]
                if (category != null && entry.food.category != category) continue
                val nameStems = entry.nameStems
                val size = nameStems.size
                if (size < bestSize) continue
                var allMatch = true
                for (j in 1 until size) {
                    if (nameStems[j] !in words) {
                        allMatch = false
                        break
                    }
                }
                if (!allMatch) continue
                if (size > bestSize) {
                    bestSize = size
                    if (best == null) best = ArrayList(4) else best.clear()
                    best.add(entry)
                } else {
                    if (best == null) best = ArrayList(4)
                    best.add(entry)
                }
            }
        }

        val candidates = best ?: return null
        if (candidates.size == 1) return candidates[0].food

        val firstName = candidates[0].cleanLowName
        for (i in 1 until candidates.size) {
            if (candidates[i].cleanLowName != firstName) return null
        }

        // Preserve table order tie-breaking (first food in table with highest other-stem count wins).
        candidates.sortBy { it.tableIndex }
        var winner = candidates[0]
        var winnerScore = countMatches(winner.otherStems, words)
        for (i in 1 until candidates.size) {
            val c = candidates[i]
            val score = countMatches(c.otherStems, words)
            if (score > winnerScore) {
                winnerScore = score
                winner = c
            }
        }
        return winner.food
    }

    private fun countMatches(stems: Array<String>, words: Set<String>): Int {
        var count = 0
        for (i in stems.indices) {
            if (stems[i] in words) count++
        }
        return count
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
