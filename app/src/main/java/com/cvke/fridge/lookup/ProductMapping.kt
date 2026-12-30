package com.cvke.fridge.lookup

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.inventory.Names
import java.math.BigDecimal

// The rules that change a product of Open Food Facts into the values of the add form. The shared specification has
// no rules for this yet. They are in the app as the smallest rules that are safe, and they must go into the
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
 * Finds the food of the table of foods that the words of a name identify, for the expiry estimate. The words must
 * identify the food and its form. The result is never a food that the name only can be: no food is better than a
 * wrong food, because a wrong food can give an estimate that is too long.
 *
 * Words. A word is a sequence of letters and digits, in lower case. A word of more than 3 characters with an "s" at
 * the end, but not "ss", is the same as the word without it ("Eggs" and "egg"). In a name and in a subtitle, the word
 * "without" and the words after it, to the next bracket, semicolon, full stop, or the end, are negated words. They are
 * not words of the text.
 *
 * Terms. A term of a food is the set of the words of its name, or of one of its aliases. A term is in a product name
 * when each of its words is a word of the product name.
 *
 * The rule for a product name and the category of its tags ([find]):
 * 1. With no category from the tags, there is no food. The foods of the category are the permitted foods.
 * 2. The head terms are the names of the permitted foods that are in the product name, and of these, the names with
 *    the most words ("Peanut butter" before "Butter"). When no name is in the product name, they are the aliases with
 *    the most words that are in the product name ("Mature Cheddar" has the alias "cheddar"). A name comes before an
 *    alias with more words: "Rolled Oats" is the food "Oats".
 * 3. The forms are the permitted foods that have a head term as their name or as an alias. When two head terms have
 *    different sets of foods, the name is not clear, and there is no food ("Pork Sausages").
 * 4. A form with a negated word of its subtitle in the product name is not a form of the product ("Egg pasta" is not
 *    "Pasta, dry, without eggs").
 * 5. The named words of a form are the words of its terms that are in the product name. The described words of a
 *    form are its named words, and the words of the product name that are in its subtitle or its keywords. The
 *    negated words of the subtitle and the glue words ("and", "in", "or") do not count.
 * 6. A form is the result only when the words select it from each other form: the described words of the other form
 *    are a part of its described words, and are fewer. When the two have the same described words, the named words
 *    decide in the same way: a name or an alias says more than a keyword. If no form is selected, there is no food.
 *    This is the same for foods of the after-date class "strict" and "check". Nothing other than the words selects a
 *    form: not the order of the table, not `common`, and not a storage hint.
 * 7. A food of another category that has a head term is not the result, but its described words count. When they are
 *    not a part of the described words of the selected form, there is no food ("Fresh Ham" with the tags of canned
 *    food is not the canned ham).
 *
 * The shared specification has no rule for this yet (see the top of this file).
 */
object FoodMatch {
    private val notWord = Regex("[^\\p{L}\\p{N}]+")

    /** The characters that end the negated words after "without". A comma does not: "without meat, fish, or egg". */
    private val clauseEnd = Regex("[();.]")

    private const val NEGATION = "without"

    /** Words that connect other words. They say nothing about the form of a food. */
    private val glue = setOf("a", "an", "and", "as", "etc", "for", "from", "in", "of", "on", "or", "such", "the", "to", "with")

    /** The words of a text in lower case. */
    fun words(text: String): List<String> = text.lowercase().split(notWord).filter { it.isNotEmpty() }

    private fun stem(word: String): String = if (word.length > 3 && word.endsWith('s') && !word.endsWith("ss")) word.dropLast(1) else word

    private fun stems(text: String): Set<String> = words(text).mapTo(LinkedHashSet(), ::stem)

    /** The words of a text, and its negated words. */
    private class Split(val words: Set<String>, val negated: Set<String>)

    private fun split(text: String): Split {
        val plain = LinkedHashSet<String>()
        val negated = LinkedHashSet<String>()
        text.split(clauseEnd).forEach { clause ->
            val all = words(clause)
            val at = all.indexOf(NEGATION)
            (if (at < 0) all else all.take(at)).mapTo(plain, ::stem)
            if (at >= 0) all.drop(at + 1).mapTo(negated, ::stem)
        }
        return Split(plain, negated - glue)
    }

    /** A food with its terms, and the words of its subtitle and its keywords. */
    private class Entry(val food: Food) {
        val name: Set<String> = stems(food.name)
        val aliases: List<Set<String>> = food.aliases.map(::stems).filter { it.isNotEmpty() }
        val terms: List<Set<String>> = listOf(name).filter { it.isNotEmpty() } + aliases
        private val subtitle: Split by lazy { split(food.subtitle.orEmpty()) }

        /** The negated words of the subtitle. */
        val negated: Set<String> get() = subtitle.negated

        /** The words of the subtitle that are not negated and not glue words. */
        val subtitleWords: Set<String> get() = subtitle.words - glue

        /** The words that describe this form: of the subtitle and the keywords. A keyword that repeats a negated word does not. */
        private val evidence: Set<String> by lazy {
            subtitleWords + (food.keywords.flatMapTo(HashSet(), ::stems) - subtitle.negated - glue - NEGATION)
        }

        fun named(words: Set<String>): Set<String> = terms.filter(words::containsAll).flatMapTo(HashSet()) { it }

        fun described(words: Set<String>): Set<String> = named(words) + words.filter { it in evidence }
    }

    /** The head terms that are in the [words], or an empty set. */
    private fun heads(words: Set<String>, entries: List<Entry>): Set<Set<String>> {
        val levels = listOf<(Entry) -> List<Set<String>>>({ listOf(it.name) }, { it.aliases })
        for (termsOf in levels) {
            val found = entries.flatMapTo(HashSet(), termsOf).filter { it.isNotEmpty() && words.containsAll(it) }
            if (found.isNotEmpty()) {
                val most = found.maxOf { it.size }
                return found.filterTo(HashSet()) { it.size == most }
            }
        }
        return emptySet()
    }

    /** True when the [words] select the form [first] and not the form [second]. */
    private fun selects(words: Set<String>, first: Entry, second: Entry): Boolean {
        val described = first.described(words)
        val other = second.described(words)
        if (described != other) return described.containsAll(other)
        val named = first.named(words)
        val otherNamed = second.named(words)
        return named != otherNamed && named.containsAll(otherNamed)
    }

    /**
     * The food that the [words] identify among the [permitted] foods, or null. The [others] are the foods that
     * cannot be the result.
     */
    private fun identified(words: Set<String>, permitted: List<Entry>, others: List<Entry>): Food? {
        if (words.isEmpty()) return null
        val heads = heads(words, permitted)
        if (heads.isEmpty()) return null
        val forms = heads.map { head -> permitted.filter { head in it.terms } }.distinct().singleOrNull() ?: return null
        fun possible(entry: Entry) = entry.negated.none(words::contains)
        val possibleForms = forms.filter(::possible)
        val selected = possibleForms.firstOrNull { form -> possibleForms.all { it === form || selects(words, form, it) } } ?: return null
        val described = selected.described(words)
        val contradicted = others.any { other ->
            heads.any { it in other.terms } && possible(other) && !described.containsAll(other.described(words))
        }
        return if (contradicted) null else selected.food
    }

    /**
     * The food that a product name identifies with the category of its tags, or null. The comment of [FoodMatch] has
     * the rule. With no [category], the result is null: the name alone can be a food of a different kind ("Chicken
     * in Jelly Cat Food" is not chicken).
     */
    fun find(productName: String, category: Category?, foods: FoodTable): Food? {
        if (category == null) return null
        val (permitted, others) = foods.foods.map(::Entry).partition { it.food.category == category }
        return identified(split(productName).words, permitted, others)
    }

    /**
     * True when a product with the [food] keeps it after its name changes to [name]:
     * 1. the words of the name are the words of the name of the food, or of one of its aliases; or
     * 2. a term of a food of the table is in the name, and the rule of [find] gives the [food] for the name, with
     *    the foods of all categories as the permitted foods; or
     * 3. no term of a food of the table is in the name, and each word of the name is a word of the subtitle of the
     *    food that is not negated and not a glue word ("Halibut" for "Lean fish: cod, flounder, haddock, halibut").
     *
     * A name with no words keeps no food.
     */
    fun keeps(food: Food, name: String, foods: FoodTable): Boolean {
        val words = split(name).words
        if (words.isEmpty()) return false
        val own = Entry(food)
        if (own.terms.any { it == words }) return true
        val all = foods.foods.map(::Entry)
        if (all.any { entry -> entry.terms.any(words::containsAll) }) return identified(words, all, emptyList())?.id == food.id
        return own.subtitleWords.containsAll(words)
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
