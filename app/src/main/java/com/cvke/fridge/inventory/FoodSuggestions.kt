// Find inventory products and table foods for a name.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Product
import com.cvke.fridge.inventory.Names.words

sealed interface Suggestion {
    data class OfProduct(val product: Product) : Suggestion

    data class OfFood(val food: Food, val alias: String? = null) : Suggestion
}

object FoodSuggestions {
    private const val MAX_PRODUCTS = 2

    private const val MAX_SAME_NAME = 2

    private const val MIN_TYPO_LENGTH = 4

    private data class Match(val rank: Int, val alias: String? = null)

    private fun rank(text: String, name: String, aliases: List<String>, keywords: List<String>): Match? {
        val lowName = name.lowercase()
        if (lowName == text) return Match(0)
        aliases.firstOrNull { it == text }?.let { return Match(0, it) }
        if (lowName.startsWith(text)) return Match(1)
        aliases.firstOrNull { it.startsWith(text) }?.let { return Match(2, it) }
        val nameWords = words(lowName)
        if (nameWords.any { it.startsWith(text) }) return Match(3)
        aliases.firstOrNull { alias -> words(alias).any { it.startsWith(text) } }?.let { return Match(4, it) }
        if (keywords.any { it.lowercase().startsWith(text) }) return Match(5)
        if (text.length < MIN_TYPO_LENGTH || ' ' in text) return null
        if ((nameWords + keywords.flatMap(::words)).any { closeTo(text, it) }) return Match(6)
        return aliases.firstOrNull { alias -> words(alias).any { closeTo(text, it) } }?.let { Match(6, it) }
    }

    private fun closeTo(text: String, word: String): Boolean =
        changes(text, word) <= 1 || (word.length > text.length && changes(text, word.take(text.length)) <= 1)

    internal fun changes(a: String, b: String): Int {
        if (a == b) return 0
        if (kotlin.math.abs(a.length - b.length) > 1) return 2
        val i = (0 until minOf(a.length, b.length)).firstOrNull { a[it] != b[it] } ?: return 1
        val oneEdit = when {
            a.length > b.length -> a.drop(i + 1) == b.drop(i)
            b.length > a.length -> a.drop(i) == b.drop(i + 1)
            a.drop(i + 1) == b.drop(i + 1) -> true
            else -> a[i] == b[i + 1] && a[i + 1] == b[i] && a.drop(i + 2) == b.drop(i + 2)
        }
        return if (oneEdit) 1 else 2
    }

    fun find(query: String, products: List<Product>, foods: FoodTable, limit: Int = 4, exclude: List<String> = emptyList()): List<Suggestion> {
        val text = Names.clean(query).lowercase()
        if (text.length < 2 || limit <= 0) return emptyList()

        val foundProducts = products
            .mapNotNull { product -> rank(text, product.name, emptyList(), emptyList())?.let { it.rank to product } }
            .sortedWith(
                compareBy<Pair<Int, Product>> { it.first }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.second.name }
                    .thenBy { it.second.id },
            )
            .take(minOf(MAX_PRODUCTS, limit))
            .map { Suggestion.OfProduct(it.second) }

        val taken = foundProducts.mapNotNullTo(HashSet()) { it.product.foodId }
        val known = products.mapNotNullTo(HashSet()) { it.foodId }
        val perName = HashMap<String, Int>()
        val foundFoods = foods.foods
            .filter { it.id !in taken && it.id !in exclude }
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
}
