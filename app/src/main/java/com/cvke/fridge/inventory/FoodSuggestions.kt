package com.cvke.fridge.inventory

import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Product
import com.cvke.fridge.inventory.Names.words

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
        val nameWords = words(lowName)
        if (nameWords.any { it.startsWith(text) }) return Match(3)
        aliases.firstOrNull { alias -> words(alias).any { it.startsWith(text) } }?.let { return Match(4, it) }
        if (keywords.any { it.lowercase().startsWith(text) }) return Match(5)
        if (text.length < MIN_TYPO_LENGTH || ' ' in text) return null
        if ((nameWords + keywords.flatMap(::words)).any { closeTo(text, it) }) return Match(6)
        return aliases.firstOrNull { alias -> words(alias).any { closeTo(text, it) } }?.let { Match(6, it) }
    }

    /** True when the [word], or its start, has one change from the [text]. */
    private fun closeTo(text: String, word: String): Boolean =
        changes(text, word) <= 1 || (word.length > text.length && changes(text, word.take(text.length)) <= 1)

    /** A match takes zero or one edit (including a swap of neighbours). Two means more than one edit. */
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

    /**
     * The suggestions for the [query]: first the products, then the foods of the table. A better agreement ([rank])
     * comes first. With the same agreement, a food of a product that the person had comes first, then a common food,
     * and then the order of the table. Not more than 2 foods have the same name. The result is empty for a text of
     * fewer than 2 characters.
     */
    fun find(query: String, products: List<Product>, foods: FoodTable, limit: Int = 4): List<Suggestion> {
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

    /** Keep the selected food if its name still fits. Otherwise use a unique name or alias. */
    internal fun foodForName(name: String, foods: FoodTable, foodId: String?, previousName: String? = null): Food? =
        foodId?.let(foods::food)?.takeIf { (previousName != null && Names.same(previousName, name)) || fits(it, name) }
            ?: onlyFoodNamed(name, foods)

    /** A unique name or alias, ignoring case and extra spaces. */
    fun onlyFoodNamed(name: String, foods: FoodTable): Food? {
        val cleaned = Names.clean(name)
        if (cleaned.isEmpty()) return null
        val text = cleaned.lowercase()
        return foods.foods.singleOrNull { Names.same(it.name, cleaned) || text in it.aliases }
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
