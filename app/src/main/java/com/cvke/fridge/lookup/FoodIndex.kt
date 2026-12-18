// Index the food labels and aliases so a lookup checks only relevant forms.
package com.cvke.fridge.lookup

import com.cvke.fridge.core.AfterDateClass
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.StorageKind

private const val OPEN_LIST = "etc"
private const val EXAMPLES = "such as"

internal val groupWords = setOf("and", "product", "food")

internal class CategoryTerms(all: List<Pair<FoodTerms, Boolean>>, val formWords: Set<String>, index: FoodIndex) {
    val specific = all.filter { it.second }.map { it.first }.distinctBy { Triple(it.words, it.negated, it.neutral) }
    val categoryWords = all.filterNot { it.second }.flatMapTo(HashSet()) { it.first.words }
    val specificWords = specific.flatMapTo(HashSet()) { it.words }
    val groups = specific.filter { tag -> tag.words.any { it in groupWords || it == "based" } }.flatMapTo(HashSet()) { it.words }
    val forms: Set<String> = formsIn(formWords) + specific.flatMap { formsIn(it.words) }
    private val byTerm = buildMap<Set<String>, MutableSet<String>> {
        for (tag in specific) {
            for (term in index.termsIn(tag.words)) getOrPut(term) { HashSet() }.addAll(tag.words)
        }
    }

    fun wordsFor(entry: FoodEntry) = entry.terms.flatMapTo(HashSet()) { byTerm[it].orEmpty() }
}

internal class FoodEvidence(val text: FoodTerms, tags: CategoryTerms? = null, val weak: Set<String> = emptySet(), val completed: Boolean = false) {
    val formWords: Set<String> = tags?.formWords.orEmpty()
    val words: Set<String> get() = text.words
    val describing: Set<String> = text.words + formWords
    val shown = formsIn(describing)
    val explicit = shown + tags?.forms.orEmpty()
    val forms: Set<String> = if (CANNED in explicit) explicit + SHELF_STABLE else explicit
    val selectedForms: Set<String> = forms.intersect(exclusiveForms)
    val tagForms: Set<String> = tags?.forms.orEmpty().intersect(exclusiveForms)
}

private val compoundSeparator = Regex("""[\s-]+""")
private val nameParts = Regex("[,/;(]")

internal class FoodEntry(val food: Food, val position: Int = -1, parse: (String) -> FoodText = ::FoodText) {
    val heading: FoodLabel
    val alternatives: List<FoodLabel>
    val keywords: List<FoodLabel>
    val name: Set<String>
    val nouns: Set<String>
    val aliases: List<Set<String>>
    val terms: List<Set<String>>
    private val openList: Boolean
    val subtitleWords: Set<String>
    val negated: Set<String>
    val description: Set<String>
    val vocabulary: Set<String>
    val stated: Set<String>
    val required: Set<String>
    val labelForms: Set<String>
    val pluralNouns: Set<String>

    init {
        val title = parse(food.name)
        heading = title.label
        name = title.terms.words
        val first = nameParts.find(food.name)?.let { parse(food.name.take(it.range.first)).tokens } ?: title.tokens
        val noun = first.indexOf(IN).takeIf { it > 0 } ?: first.size
        nouns = first.getOrNull(noun - 1)?.let { setOf(foodWord(it)) - connectors }.orEmpty()
        val otherNames = food.aliases.map(parse)
        alternatives = otherNames.map { it.label }
        aliases = otherNames.map { it.terms.words }.filter { it.isNotEmpty() }
        terms = (listOf(name).filter { it.isNotEmpty() } + aliases).distinct()
        val detail = parse(food.subtitle.orEmpty())
        val subtitle = detail.terms
        openList = OPEN_LIST in detail.tokens
        val hints = food.keywords.map(parse)
        keywords = hints.map { it.label }
        val described = detail.tokens + hints.flatMap { it.tokens }
        pluralNouns = described.filter(::isPlural).mapTo(HashSet(), ::foodWord) - described.filterNot(::isPlural).mapTo(HashSet(), ::foodWord)
        subtitleWords = subtitle.words - connectors
        negated = subtitle.negated + (hints.flatMapTo(HashSet()) { it.terms.negated } - subtitle.words - subtitle.neutral)
        description = subtitleWords + (hints.flatMapTo(HashSet()) { it.terms.words } - negated - subtitle.neutral - connectors)
        vocabulary = terms.flatMapTo(HashSet()) { it } + description
        stated = formsIn(vocabulary)

        val label = food.subtitle.orEmpty()
        val examples = label.indexOf(EXAMPLES, ignoreCase = true)
        val statedDetail = if (examples < 0) detail else parse(label.take(examples))
        val tokens = title.tokens + statedDetail.tokens
        val optional = tokens.indices.filter { tokens[it] == "or" }
            .flatMapTo(HashSet()) { listOfNotNull(tokens.getOrNull(it - 1), tokens.getOrNull(it + 1)).map(::foodWord) }
        val shelfStable = food.afterDate == AfterDateClass.STRICT && food.days.keys == setOf(StorageKind.PANTRY)
        labelForms = formsIn(title.followedBy(statedDetail).words - optional).intersect(requiredForms)
        required = labelForms + if (shelfStable) setOf(SHELF_STABLE) else emptySet()
    }

    private val alternativeNames = "or" in name

    fun namesAlternative(words: Collection<String>): Boolean = !alternativeNames || name.any { it !in connectors && it in words }

    val madeAtHome: Boolean = food.category == Category.LEFTOVERS || HOMEMADE in name + subtitleWords ||
        ((name + subtitleWords).any(homeWords::contains) && vocabulary.none(shopWords::contains))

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
        shown: Set<String> = formsIn(text.words + formWords),
    ): Boolean =
        negated.any { it in text.words || it in formWords || it in added } || isNegatedBy(text) ||
            (negatedForms.isNotEmpty() && shown.any(negatedForms::contains)) ||
            text.words.any { it in stateWords && it !in vocabulary } ||
            text.words.any { word -> conflictingForms[word]?.any { describes(it) || it in required } == true } ||
            notForms.any { describes(it) || it in required } ||
            packageForms.any { it in shown && !describes(it) && packageForms.any(::describes) } ||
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
    val entries: List<FoodEntry>
    val spellings: Map<Set<String>, List<List<String>>>

    init {
        val dictionary = HashMap<String, FoodText>()
        fun parsed(text: String) = dictionary.getOrPut(text) { FoodText(text) }
        entries = table.foods.mapIndexed { index, food -> FoodEntry(food, index, ::parsed) }
        val orders = LinkedHashMap<Set<String>, MutableList<List<String>>>()
        for (food in table.foods) {
            val labels = if (nameParts.containsMatchIn(food.name)) food.aliases else listOf(food.name) + food.aliases
            for (label in labels) {
                val text = parsed(label)
                val term = text.terms.words
                if (term.size < 2) continue
                val order = text.tokens.map(::foodWord).filter { it in term }.distinct()
                if (order.size == term.size) orders.getOrPut(term) { ArrayList() }.add(order)
            }
        }
        spellings = orders
    }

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
}
