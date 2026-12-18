// Index the food labels and aliases so a lookup checks only relevant forms.
package com.cvke.fridge.lookup

import com.cvke.fridge.core.AfterDateClass
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.StorageKind

private const val OPEN_LIST = "etc"
private const val EXAMPLES = "such as"

internal class CategoryTerms(val all: List<Pair<FoodTerms, Boolean>>, val formWords: Set<String>) {
    val specific: List<FoodTerms> = all.filter { it.second }.map { it.first }
    val forms: Set<String> = formsIn(formWords) + specific.flatMap { formsIn(it.words) }
}

internal class FoodEvidence(val text: FoodTerms, tags: CategoryTerms? = null, val weak: Set<String> = emptySet(), val completed: Boolean = false) {
    val formWords: Set<String> = tags?.formWords.orEmpty()
    val words: Set<String> get() = text.words
    val describing: Set<String> = text.words + formWords
    val explicit = formsIn(describing) + tags?.forms.orEmpty()
    val forms: Set<String> = if (CANNED in explicit) explicit + SHELF_STABLE else explicit
    val selectedForms: Set<String> = forms.intersect(exclusiveForms)
    val tagForms: Set<String> = tags?.forms.orEmpty().intersect(exclusiveForms)
}

private val compoundSeparator = Regex("""[\s-]+""")
private val nameParts = Regex("[,/;(]")

internal class FoodEntry(val food: Food, val position: Int = -1) {
    val name: Set<String> = parseTerms(food.name).words
    val nouns: Set<String> = foodTokens(food.name.split(nameParts).first())
        .let { all -> all.take(all.indexOf(IN).takeIf { it > 0 } ?: all.size) }
        .takeLast(1).mapTo(HashSet(), ::foodWord) - connectors
    val aliases: List<Set<String>> = food.aliases.map { parseTerms(it).words }.filter { it.isNotEmpty() }
    val terms: List<Set<String>> = (listOf(name).filter { it.isNotEmpty() } + aliases).distinct()
    val subtitleWords: Set<String>
    val negated: Set<String>
    val description: Set<String>
    val vocabulary: Set<String>
    val stated: Set<String>
    val required: Set<String>
    val labelForms: Set<String>
    val pluralNouns: Set<String>

    init {
        val subtitle = parseTerms(food.subtitle.orEmpty())
        val keywords = food.keywords.map(::parseTerms)
        val described = (listOf(food.subtitle.orEmpty()) + food.keywords).flatMap(::foodTokens)
        pluralNouns = described.filter(::isPlural).mapTo(HashSet(), ::foodWord) - described.filterNot(::isPlural).mapTo(HashSet(), ::foodWord)
        subtitleWords = subtitle.words - connectors
        negated = subtitle.negated + (keywords.flatMapTo(HashSet()) { it.negated } - subtitle.words - subtitle.neutral)
        description = subtitleWords + (keywords.flatMapTo(HashSet()) { it.words } - negated - subtitle.neutral - connectors)
        vocabulary = terms.flatMapTo(HashSet()) { it } + description
        stated = formsIn(vocabulary)

        val stating = food.name + ", " + food.subtitle.orEmpty().lowercase().substringBefore(EXAMPLES)
        val tokens = foodTokens(stating)
        val alternatives = tokens.indices.filter { tokens[it] == "or" }
            .flatMapTo(HashSet()) { listOfNotNull(tokens.getOrNull(it - 1), tokens.getOrNull(it + 1)).map(::foodWord) }
        val shelfStable = food.afterDate == AfterDateClass.STRICT && food.days.keys == setOf(StorageKind.PANTRY)
        labelForms = formsIn(parseTerms(stating).words - alternatives).intersect(requiredForms)
        required = labelForms + if (shelfStable) setOf(SHELF_STABLE) else emptySet()
    }

    private val alternativeNames = "or" in name

    fun namesAlternative(words: Collection<String>): Boolean = !alternativeNames || name.any { it !in connectors && it in words }

    val madeAtHome: Boolean = food.category == Category.LEFTOVERS || HOMEMADE in name + subtitleWords ||
        ((name + subtitleWords).any(homeWords::contains) && vocabulary.none(shopWords::contains))

    private val openList: Boolean = OPEN_LIST in foodTokens(food.subtitle.orEmpty())

    fun givesKindsOf(other: FoodEntry): Boolean = openList && name == other.name && other.aliases.any(subtitleWords::containsAll)

    fun aliasesIn(words: Set<String>): List<Set<String>> = aliases.filter(words::containsAll)

    private fun termWords(product: FoodEvidence): Set<String> = terms.filter(product.words::containsAll).flatMapTo(HashSet()) { it }

    fun selecting(product: FoodEvidence): Set<String> = product.describing - (product.weak - termWords(product))

    fun described(product: FoodEvidence, selecting: Boolean = false): Set<String> =
        termWords(product) + (if (selecting) selecting(product) else product.describing)
            .filter { it in description && !(it in pluralNouns && it in product.text.modifiers) }

    private val negatedForms: Set<String> = formsIn(negated)
    private val descriptionRoots: Set<String> = description.mapTo(HashSet(), ::wordRoot)

    fun isNegatedBy(text: FoodTerms): Boolean = text.negated.any { wordRoot(it) in descriptionRoots } ||
        name.any(text.negated::contains) || formsNegatedBy(text.negated).any(stated::contains)

    fun contradicts(
        text: FoodTerms, formWords: Set<String> = emptySet(), added: Set<String> = emptySet(), notForms: Set<String> = emptySet(),
    ): Boolean =
        negated.any { it in text.words || it in formWords || it in added } || isNegatedBy(text) ||
            (negatedForms.isNotEmpty() && formsIn(text.words + formWords).any(negatedForms::contains)) ||
            text.words.any { it in stateWords && it !in vocabulary } ||
            text.words.any { word -> conflictingForms[word]?.any { describes(it) || it in required } == true } ||
            notForms.any { describes(it) || it in required } ||
            formsIn(text.words + formWords).let { shown -> packageForms.any { it in shown && !describes(it) && packageForms.any(::describes) } } ||
            formsIn(added).any { it in explicitForms && conflictsWith(it) }

    fun describes(form: String): Boolean = form in stated

    fun supports(form: String): Boolean = describes(form) ||
        (form == CANNED && food.category == Category.CANNED) ||
        (form == FROZEN && food.days.keys == setOf(StorageKind.FREEZER)) ||
        (form == COOKED && food.category == Category.LEFTOVERS)

    fun conflictsWith(form: String): Boolean {
        if (supports(form)) return false
        val otherForm = stated.any { it in exclusiveForms && it != form }
        return form in explicitForms || otherForm || vocabulary.any(freshWords::contains) || StorageKind.FRIDGE in food.days
    }
}

internal class FoodIndex(val table: FoodTable) {
    val entries = table.foods.mapIndexed { index, food -> FoodEntry(food, index) }
    val byId = entries.associateBy { it.food.id }
    val byName = entries.groupBy { it.name }
    val byNameWord = entries.flatMap { entry -> entry.name.map { it to entry } }.groupBy({ it.first }, { it.second })
    private val singleNames = entries.mapNotNullTo(HashSet()) { it.food.name.lowercase().takeIf { name -> name.all(Char::isLetter) } }
    val terms: Set<Set<String>> = entries.flatMapTo(LinkedHashSet()) { it.terms }
    val nameWords: Set<String> = entries.flatMapTo(HashSet()) { it.nouns }
    private val termsByFirstWord = terms.groupBy { it.first() }
    private val formsByTerm = buildMap<Set<String>, MutableSet<FoodEntry>> {
        for (entry in this@FoodIndex.entries) {
            for (term in entry.terms) getOrPut(term) { LinkedHashSet() }.addAll(byName.getValue(entry.name))
        }
    }

    fun joinCompound(text: String): String {
        if (text.none { it == '-' || it.isWhitespace() }) return text
        val parts = text.trim().split(compoundSeparator, limit = 3)
        if (parts.size != 2) return text
        val joined = parts[0].lowercase() + parts[1].lowercase()
        return if (joined in singleNames) joined else text
    }

    fun termsIn(words: Set<String>): List<Set<String>> = buildList {
        for (word in words) {
            for (term in termsByFirstWord[word].orEmpty()) if (words.containsAll(term)) add(term)
        }
    }

    fun candidates(words: Set<String>): List<FoodEntry> = termsIn(words)
        .flatMapTo(HashSet()) { formsByTerm.getValue(it) }
        .sortedBy { it.position }

    val spellings: Map<Set<String>, List<List<String>>> = entries
        .flatMap { entry -> (listOf(entry.food.name).filter { nameParts.find(it) == null } + entry.food.aliases) }
        .map { text -> parseTerms(text).words.let { kept -> kept to foodTokens(text).map(::foodWord).filter { it in kept }.distinct() } }
        .filter { (term, order) -> term.size > 1 && order.size == term.size }
        .groupBy({ it.first }, { it.second })
}
