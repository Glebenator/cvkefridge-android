package com.cvke.fridge.inventory

import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Product

/** A name that the add form suggests while the person types. */
sealed interface Suggestion {
    /** A product that is in the inventory. The form then adds a batch to it. */
    data class OfProduct(val product: Product) : Suggestion

    /**
     * A food of the table of foods. The form then has an expiry estimate.
     *
     * @property alias The alias of the food that agrees with the text, when the name does not. The list shows it next
     *   to the name, so that "Cheese" for "ca" shows why: "camembert".
     */
    data class OfFood(val food: Food, val alias: String? = null) : Suggestion
}

/** Finds products and foods for the text in the name field, and connects a name to a food. */
object FoodSuggestions {
    /** The largest number of products in one list of suggestions. */
    private const val MAX_PRODUCTS = 2

    /** The largest number of foods with the same name in one list of suggestions, for example two kinds of ham. */
    private const val MAX_SAME_NAME = 2

    /** The shortest text that can agree with a word that has one wrong letter. */
    private const val MIN_TYPO_LENGTH = 4

    private fun words(text: String): List<String> {
        val low = text.lowercase()
        val result = ArrayList<String>()
        var start = -1
        var i = 0
        while (i < low.length) {
            val codePoint = Character.codePointAt(low, i)
            val step = Character.charCount(codePoint)
            if (isWordCodePoint(codePoint)) {
                if (start < 0) start = i
            } else if (start >= 0) {
                result.add(low.substring(start, i))
                start = -1
            }
            i += step
        }
        if (start >= 0) result.add(low.substring(start))
        return result
    }

    // Checks each word in lowercase text without building a list of substrings.
    private inline fun anyWord(text: String, predicate: (start: Int, length: Int) -> Boolean): Boolean {
        var start = -1
        var i = 0
        while (i < text.length) {
            val codePoint = Character.codePointAt(text, i)
            val step = Character.charCount(codePoint)
            if (isWordCodePoint(codePoint)) {
                if (start < 0) start = i
            } else if (start >= 0) {
                if (predicate(start, i - start)) return true
                start = -1
            }
            i += step
        }
        return start >= 0 && predicate(start, text.length - start)
    }

    private fun isWordCodePoint(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
        Character.UPPERCASE_LETTER,
        Character.LOWERCASE_LETTER,
        Character.TITLECASE_LETTER,
        Character.MODIFIER_LETTER,
        Character.OTHER_LETTER,
        Character.DECIMAL_DIGIT_NUMBER,
        Character.LETTER_NUMBER,
        Character.OTHER_NUMBER -> true
        else -> false
    }

    private fun startsWithAt(source: String, offset: Int, length: Int, prefix: String): Boolean {
        if (length < prefix.length) return false
        for (i in prefix.indices) {
            if (source[offset + i] != prefix[i]) return false
        }
        return true
    }

    /**
     * How well a text agrees with a food or a product.
     *
     * @property rank A smaller number is better.
     * @property alias The alias that agrees, when the name does not.
     */
    private data class Match(val rank: Int, val alias: String? = null)

    /**
     * How well the [text] agrees with a name, its aliases, and its keywords, or null for no agreement. The name comes
     * before an alias, because the list shows the name:
     * 0. the name or an alias is the text;
     * 1. the name starts with the text;
     * 2. an alias starts with the text;
     * 3. a word of the name starts with the text;
     * 4. a word of an alias starts with the text;
     * 5. a keyword starts with the text;
     * 6. a word of the name, of an alias, or of a keyword is the text, or starts with it, with one letter that is wrong,
     *    added, missing, or in the wrong order. Only for a text of 4 or more characters.
     */
    private fun rank(text: String, name: String, aliases: List<String>, keywords: List<String>): Match? {
        val lowName = name.lowercase()
        if (lowName == text) return Match(0)
        aliases.firstOrNull { it == text }?.let { return Match(0, it) }
        if (lowName.startsWith(text)) return Match(1)
        aliases.firstOrNull { it.startsWith(text) }?.let { return Match(2, it) }
        if (anyWord(lowName) { start, len -> startsWithAt(lowName, start, len, text) }) return Match(3)
        aliases.firstOrNull { alias -> anyWord(alias) { start, len -> startsWithAt(alias, start, len, text) } }?.let { return Match(4, it) }
        if (keywords.any { it.lowercase().startsWith(text) }) return Match(5)
        if (text.length < MIN_TYPO_LENGTH || ' ' in text) return null
        if (anyWord(lowName) { start, len -> closeTo(text, lowName, start, len) }) return Match(6)
        if (keywords.any { keyword -> val low = keyword.lowercase(); anyWord(low) { start, len -> closeTo(text, low, start, len) } }) {
            return Match(6)
        }
        return aliases.firstOrNull { alias -> anyWord(alias) { start, len -> closeTo(text, alias, start, len) } }?.let { Match(6, it) }
    }

    /** True when the word at [wordStart] with [wordLength], or its start, has one change from the [text]. */
    private fun closeTo(text: String, source: String, wordStart: Int, wordLength: Int): Boolean =
        atMostOneChange(text, source, wordStart, wordLength) ||
            (wordLength > text.length && atMostOneChange(text, source, wordStart, text.length))

    // Finds whether two strings differ by at most one added, removed, changed, or swapped letter.
    private fun atMostOneChange(a: String, b: String, bStart: Int, bLength: Int): Boolean {
        val aLength = a.length
        val diff = aLength - bLength
        if (diff > 1 || diff < -1) return false
        val limit = minOf(aLength, bLength)
        var i = 0
        while (i < limit && a[i] == b[bStart + i]) i++
        if (i == limit) return true
        return when (diff) {
            0 -> {
                if (regionEqual(a, i + 1, b, bStart + i + 1, aLength - i - 1)) return true
                i + 1 < aLength &&
                    a[i] == b[bStart + i + 1] &&
                    a[i + 1] == b[bStart + i] &&
                    regionEqual(a, i + 2, b, bStart + i + 2, aLength - i - 2)
            }
            1 -> regionEqual(a, i + 1, b, bStart + i, bLength - i)
            else -> regionEqual(a, i, b, bStart + i + 1, aLength - i)
        }
    }

    private fun regionEqual(a: String, aOffset: Int, b: String, bOffset: Int, length: Int): Boolean {
        for (k in 0 until length) {
            if (a[aOffset + k] != b[bOffset + k]) return false
        }
        return true
    }

    /** The number of letters to add, remove, change, or swap with the next letter to make [b] from [a]. */
    internal fun changes(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 1) return 2
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
            }
        }
        return d[a.length][b.length]
    }

    /**
     * The suggestions for the [query]: first the products, then the foods of the table. A better agreement ([rank])
     * comes first. With the same agreement, a food of a product that the person had comes first, then a common food,
     * and then the order of the table. Not more than 2 foods have the same name. The result is empty for a text of
     * fewer than 2 characters.
     */
    fun find(query: String, products: List<Product>, foods: FoodTable, limit: Int = 4): List<Suggestion> {
        val text = Names.clean(query).lowercase()
        if (text.length < 2) return emptyList()

        val foundProducts = products
            .mapNotNull { product -> rank(text, product.name, emptyList(), emptyList())?.let { it.rank to product } }
            .sortedWith(
                compareBy<Pair<Int, Product>> { it.first }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.second.name }
                    .thenBy { it.second.id },
            )
            .take(MAX_PRODUCTS)
            .map { Suggestion.OfProduct(it.second) }
        // A food that a suggested product already has is not in the list a second time.
        val taken = foundProducts.mapNotNullTo(HashSet()) { it.product.foodId }
        val known = products.mapNotNullTo(HashSet()) { it.foodId }
        val perName = HashMap<String, Int>()
        val foundFoods = foods.foods
            .filter { it.id !in taken }
            .mapNotNull { food -> rank(text, food.name, food.aliases, food.keywords)?.let { it to food } }
            .sortedWith(compareBy({ it.first.rank }, { it.second.id !in known }, { !it.second.common }))
            .filter { (_, food) ->
                val key = food.name.lowercase()
                val count = perName.getOrDefault(key, 0)
                perName[key] = count + 1
                count < MAX_SAME_NAME
            }
            .take(limit - foundProducts.size)
            .map { (match, food) -> Suggestion.OfFood(food, match.alias) }
        return foundProducts + foundFoods
    }

    /**
     * The food with this name, when exactly one food of the table has it as its name or as an alias. Case has no
     * effect. "Yoghurt" gets the food "Yogurt".
     */
    fun onlyFoodNamed(name: String, foods: FoodTable): Food? {
        val text = Names.clean(name).lowercase()
        return foods.foods.filter { Names.same(it.name, name) || text in it.aliases }.singleOrNull()
    }

    /**
     * True when the [name] can be a name for the [food]: a word of the name is a word of the name of the food, of an
     * alias, or of a keyword. "Cheddar" fits the food "Cheese" with the keyword "cheddar". "Bread" does not fit "Milk".
     */
    fun fits(food: Food, name: String): Boolean {
        val known = (words(food.name) + food.aliases.flatMap(::words) + food.keywords.flatMap(::words)).toSet()
        return words(name).any { it in known }
    }
}
