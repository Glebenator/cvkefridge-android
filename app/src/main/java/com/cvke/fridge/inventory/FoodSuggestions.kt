package com.cvke.fridge.inventory

import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Product
import com.cvke.fridge.lookup.FoodMatch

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

    /** The shortest typed word that can be a word with one letter added, missing, or in the wrong order. */
    private const val MIN_TYPO_LENGTH = 4

    /** The shortest typed word that can be a word with one changed letter. A shorter word is often a different word ("beer" and "beef"). */
    private const val MIN_CHANGED_LENGTH = 6

    private val notWord = Regex("[^\\p{L}\\p{N}]+")

    private fun words(text: String): List<String> = text.lowercase().split(notWord).filter { it.isNotEmpty() }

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
     * 6. the text is the name with a typo ([hasTypoOf]);
     * 7. the text is an alias with a typo.
     *
     * A keyword and the start of a longer word are not compared for a typo: a food that is not in the table then gets
     * no suggestion, and not a different food.
     */
    private fun rank(text: String, name: String, aliases: List<String>, keywords: List<String>): Match? {
        val lowName = name.lowercase()
        val nameWords = words(lowName)
        if (lowName == text) return Match(0)
        aliases.firstOrNull { it == text }?.let { return Match(0, it) }
        if (lowName.startsWith(text)) return Match(1)
        aliases.firstOrNull { it.startsWith(text) }?.let { return Match(2, it) }
        if (nameWords.any { it.startsWith(text) }) return Match(3)
        aliases.firstOrNull { alias -> words(alias).any { it.startsWith(text) } }?.let { return Match(4, it) }
        if (keywords.any { it.lowercase().startsWith(text) }) return Match(5)
        val typed = words(text)
        if (hasTypoOf(typed, nameWords)) return Match(6)
        return aliases.firstOrNull { hasTypoOf(typed, words(it)) }?.let { Match(7, it) }
    }

    /**
     * True when the [typed] words are the [target] words of a name or an alias with a typo in one word:
     * - one typed word is one of the target words with a typo ([isTypoOf]); or
     * - more than one typed word: the target has the same number of words, in the same order, and each typed word is
     *   the target word at its position, but exactly one, which is that target word with a typo ("penut butter").
     */
    private fun hasTypoOf(typed: List<String>, target: List<String>): Boolean {
        if (typed.size == 1) return target.any { isTypoOf(typed[0], it) }
        if (typed.size != target.size) return false
        val wrong = typed.indices.filter { typed[it] != target[it] }
        return wrong.size == 1 && isTypoOf(typed[wrong[0]], target[wrong[0]])
    }

    /**
     * True when the [typed] word is the whole [word], or the word without an "s" at its end, with one typo. The two
     * have the same first letter. A typo is one letter that is added, missing, or in the place of the letter next to
     * it, for a typed word of 4 or more characters, or one letter that is changed, for a typed word of 6 or more
     * characters.
     */
    private fun isTypoOf(typed: String, word: String): Boolean {
        fun oneTypo(target: String): Boolean {
            if (target.isEmpty() || typed[0] != target[0] || changes(typed, target) != 1) return false
            val changed = typed.length == target.length && typed.indices.count { typed[it] != target[it] } == 1
            return typed.length >= if (changed) MIN_CHANGED_LENGTH else MIN_TYPO_LENGTH
        }
        if (typed.length < MIN_TYPO_LENGTH) return false
        return oneTypo(word) || (word.endsWith('s') && oneTypo(word.dropLast(1)))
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
     * True when a product with the [food] keeps it after its name changes to [name]. The product keeps the food when
     * the new name is the same food in other words, and loses it when the new name is a different food, a different
     * form of the food, or a form that the food is not. The words, the terms, the forms, and the described words are
     * those of [FoodMatch]. One of these is necessary:
     * 1. The words of the name are the words of the name of the food, or of one of its aliases ("Hams", "Cheddar").
     * 2. A name or an alias of a food of the table is in the name, and the words of the name identify the [food]
     *    among the foods of all categories, with the rule for a scanned product ([FoodMatch.find]). Thus:
     *    - a longer name of a different food removes the food ("Peanut butter" for "Butter");
     *    - the name of a second food removes it ("Butter chicken", "Pasta with eggs", "Rice pudding");
     *    - a word that describes a different form removes it ("Fresh ham" for the canned ham);
     *    - a negated word of its subtitle removes it ("Egg pasta" for "Pasta, dry, without eggs");
     *    - a food with no other form keeps other words ("Salted butter");
     *    - a food with other forms stays only when the words select its form ("Waitrose sliced ham" for the ham from
     *      the deli, but not "Raw ham" for the canned ham).
     * 3. No name or alias of a food of the table is in the name, and each word of the name is a word of the subtitle
     *    of the food that is not negated and not a glue word ("Halibut" for "Lean fish: cod, flounder, haddock,
     *    halibut").
     *
     * The keywords of the food alone do not keep it: "Egg" does not fit "Eggplant", and "Flour" does not fit "Whole
     * wheat bread". A name with no words fits no food.
     */
    fun fits(food: Food, name: String, foods: FoodTable): Boolean = FoodMatch.keeps(food, name, foods)
}
