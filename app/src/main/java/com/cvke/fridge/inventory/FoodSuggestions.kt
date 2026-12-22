// Suggest saved products and food labels without assigning an expiry date.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.lookup.FoodEntry
import com.cvke.fridge.lookup.FoodLabel
import com.cvke.fridge.lookup.FoodMatch
import com.cvke.fridge.lookup.ScannedFoods
import com.cvke.fridge.lookup.isPetProduct
import com.cvke.fridge.lookup.singular
import java.util.TreeMap

sealed interface Suggestion {
    data class OfProduct(val product: Product) : Suggestion
    data class OfFood(val food: Food, val alias: String? = null) : Suggestion
}

object FoodSuggestions {
    private const val MAX_PRODUCTS = 2
    private const val MAX_SAME_NAME = 2
    private const val MIN_TYPO_LENGTH = 4
    private const val MIN_CHANGED_LENGTH = 6
    private val amount = Regex("""^(?:\d+(?:[.,]\d+)?(?:\s*(?:kg|g|mg|l|ml|cl|dl|oz|lbs?|pcs?|packs?))?|half(?: an?)?)\s+""")
    private val count = Regex("""\s+[x×]\s*\d+$""")
    private val descriptions = Regex("""^(?:organic|natural|pure|mature)\s+""")
    private val colours = setOf("red", "green", "yellow", "orange")
    private val foreignNames = setOf("brot", "pollo")
    private val prepared = setOf("smoked", "dried", "dry", "canned", "frozen", "roasted", "cooked", "boiled", "instant", "mix")
    private val specific = setOf("bar", "jar", "shredded", "deli", "luncheon", "powder")
    private val basic = setOf("fresh", "live", "whole", "raw", "plain", "commercial")

    private enum class Rank {
        WHOLE, EXACT, DESCRIBED, WORD, ALIAS_WORD, PREPARED, NAME_START, ALIAS_START, NAME_PART, ALIAS_PART, KEYWORD,
        MISSPELLED, MISSPELLED_WORD, MISSPELLED_ALIAS_WORD,
    }

    private fun FoodLabel.contains(query: FoodLabel, partial: Boolean): Boolean {
        if (query.words.size > words.size) return false
        for (start in 0..words.size - query.words.size) {
            val matched = query.words.indices.all { index ->
                if (partial && index == query.words.lastIndex) words[start + index].startsWith(query.words[index])
                else stems[start + index] == query.stems[index]
            }
            if (matched) return true
        }
        return false
    }

    private fun FoodLabel.typo(query: FoodLabel): Boolean {
        if (query.words.size == 1) return words.any { isTypo(query.words.first(), it, false) }
        if (query.words.size != words.size) return false
        val different = words.indices.singleOrNull { stems[it] != query.stems[it] } ?: return false
        return isTypo(query.words[different], words[different], true)
    }

    private class Row(entry: FoodEntry) {
        val food = entry.food
        val name = entry.heading
        val aliases = entry.alternatives.filter { alias ->
            entry.namesAlternative(alias.stems)
        }
        val keywords = entry.keywords.filter { label -> label.stems.none(entry.negated::contains) }
        private val label = entry.name + entry.subtitleWords
        val whole = entry.subtitleWords == setOf("whole")
        val preparation = label.intersect(prepared)
        val frozen = food.usualKind == StorageKind.FREEZER
        val preference = when {
            label.any(specific::contains) -> 2
            food.category == Category.PRODUCE || label.any(basic::contains) -> 0
            else -> 1
        }

        fun initials(): Set<Char> = (listOf(name) + aliases + keywords)
            .flatMapTo(HashSet()) { label -> label.words.map { it.first() } }
    }

    private class Labels(val table: FoodTable) {
        val byInitial = buildMap<Char, MutableList<Row>> {
            for (entry in FoodMatch.index(table).entries) {
                val row = Row(entry)
                for (initial in row.initials()) getOrPut(initial) { ArrayList() }.add(row)
            }
        }
    }

    @Volatile
    private var labels: Labels? = null

    private fun labels(foods: FoodTable): Labels {
        labels?.takeIf { it.table === foods }?.let { return it }
        return synchronized(this) {
            labels?.takeIf { it.table === foods } ?: Labels(foods).also { labels = it }
        }
    }

    internal fun prepare(foods: FoodTable) {
        if (foods.foods.isNotEmpty()) labels(foods)
    }

    private data class Match(val rank: Rank, val alias: String? = null)

    private fun rank(query: FoodLabel, row: Row, stated: Boolean): Match? {
        val plain = query.stems.size == 1
        val unrequested = plain && (row.frozen || row.preparation.any { it != query.stems.first() })
        val exact = if (unrequested) Rank.PREPARED else Rank.EXACT
        val word = if (unrequested) Rank.PREPARED else Rank.WORD
        if (row.name.stems == query.stems) return Match(if (row.whole && !unrequested) Rank.WHOLE else exact)
        row.aliases.firstOrNull { it.stems == query.stems }?.let { return Match(exact, it.text) }
        if (stated) return Match(Rank.DESCRIBED)
        if (row.name.contains(query, partial = false)) return Match(word)
        row.aliases.firstOrNull { it.contains(query, partial = false) }?.let { return Match(if (unrequested) Rank.PREPARED else Rank.ALIAS_WORD, it.text) }
        if (row.name.plain.startsWith(query.plain)) return Match(Rank.NAME_START)
        row.aliases.firstOrNull { it.plain.startsWith(query.plain) }?.let { return Match(Rank.ALIAS_START, it.text) }
        if (row.name.contains(query, partial = true)) return Match(Rank.NAME_PART)
        row.aliases.firstOrNull { it.contains(query, partial = true) }?.let { return Match(Rank.ALIAS_PART, it.text) }
        if (row.keywords.any { it.plain.startsWith(query.plain) }) return Match(Rank.KEYWORD)
        val nameTypo = row.name.typo(query)
        if (nameTypo && row.name.words.size == query.words.size) return Match(Rank.MISSPELLED)
        val alias = row.aliases.firstOrNull { it.words.size == query.words.size && it.typo(query) }
        if (alias != null) return Match(Rank.MISSPELLED, alias.text)
        if (nameTypo) return Match(Rank.MISSPELLED_WORD)
        return row.aliases.firstOrNull { it.typo(query) }?.let { Match(Rank.MISSPELLED_ALIAS_WORD, it.text) }
    }

    private fun isTypo(typed: String, word: String, phrase: Boolean): Boolean {
        if (typed.length < MIN_TYPO_LENGTH || typed.first() != word.first()) return false
        fun close(target: String): Boolean {
            if (changes(typed, target) != 1) return false
            if (typed.length != target.length) return true
            val minimum = if (phrase) MIN_CHANGED_LENGTH - 1 else MIN_CHANGED_LENGTH
            return typed.length >= minimum || typed.indices.count { typed[it] != target[it] } == 2
        }
        return close(word) || singular(word).let { it != word && close(it) }
    }

    internal fun changes(a: String, b: String): Int {
        if (a == b) return 0
        if (kotlin.math.abs(a.length - b.length) > 1) return 2
        val i = (0 until minOf(a.length, b.length)).firstOrNull { a[it] != b[it] } ?: return 1
        val oneEdit = when {
            a.length > b.length -> a.regionMatches(i + 1, b, i, b.length - i)
            b.length > a.length -> a.regionMatches(i, b, i + 1, a.length - i)
            a.regionMatches(i + 1, b, i + 1, a.length - i - 1) -> true
            else -> a[i] == b[i + 1] && a[i + 1] == b[i] && a.regionMatches(i + 2, b, i + 2, a.length - i - 2)
        }
        return if (oneEdit) 1 else 2
    }

    class Products(private val products: List<Product>) {
        private val byId = HashMap<String, Product>()
        private val names = TreeMap<String, Product>(String.CASE_INSENSITIVE_ORDER)
        private val duplicateNames = TreeMap<String, MutableList<Product>>(String.CASE_INSENSITIVE_ORDER)
        private val barcodes = HashMap<String, Product>()
        internal val known = HashSet<String>()

        @Volatile
        private var labels: Map<Char, List<Pair<FoodLabel, Product>>>? = null

        init {
            for (product in products) {
                byId[product.id] = product
                val name = Names.clean(product.name)
                val first = names.putIfAbsent(name, product)
                if (first != null && first.id != product.id) {
                    duplicateNames.getOrPut(name) { mutableListOf(first) }.add(product)
                }
                product.barcode?.let { barcodes.putIfAbsent(ScannedFoods.storedBarcode(it), product) }
                product.foodId?.let(known::add)
            }
        }

        internal fun matches(items: List<Product>) = products == items

        operator fun get(id: String): Product? = byId[id]

        fun named(name: String): Product? = names[Names.clean(name)]

        internal fun withName(name: String): List<Product> {
            val cleaned = Names.clean(name)
            return duplicateNames[cleaned] ?: listOfNotNull(names[cleaned])
        }

        internal fun ambiguous(name: String): Boolean = Names.clean(name) in duplicateNames

        internal fun nameInUse(cleaned: String, except: String): Boolean =
            names[cleaned]?.let { it.id != except || cleaned in duplicateNames } == true

        fun withBarcode(barcode: String): Product? = barcodes[barcode]

        private fun labels(checkActive: () -> Unit): Map<Char, List<Pair<FoodLabel, Product>>> {
            labels?.let { return it }
            return synchronized(this) {
                labels?.let { return it }
                val byInitial = HashMap<Char, MutableList<Pair<FoodLabel, Product>>>()
                for (product in products) {
                    checkActive()
                    val label = FoodLabel(product.name)
                    val entry = label to product
                    for (letter in label.words.mapTo(HashSet()) { it.first() }) {
                        byInitial.getOrPut(letter) { ArrayList() }.add(entry)
                    }
                }
                byInitial.also { labels = it }
            }
        }

        internal fun matching(query: FoodLabel, limit: Int, checkActive: () -> Unit): List<Suggestion.OfProduct> {
            val best = ArrayList<Pair<Rank, Product>>(MAX_PRODUCTS)
            val wanted = minOf(MAX_PRODUCTS, limit)
            for ((name, product) in labels(checkActive)[query.plain.first()].orEmpty()) {
                checkActive()
                val rank = when {
                    name.plain == query.plain -> Rank.EXACT
                    name.plain.startsWith(query.plain) -> Rank.NAME_START
                    name.contains(query, partial = true) -> Rank.NAME_PART
                    name.typo(query) -> Rank.MISSPELLED
                    else -> continue
                }
                val candidate = rank to product
                val index = best.indexOfFirst { productOrder.compare(candidate, it) < 0 }.let { if (it < 0) best.size else it }
                if (index >= wanted) continue
                if (best.size == wanted) best.removeAt(best.lastIndex)
                best.add(index, candidate)
            }
            return best.map { Suggestion.OfProduct(it.second) }
        }
    }

    private val productOrder = compareBy<Pair<Rank, Product>> { it.first }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.second.name }
        .thenBy { it.second.id }

    fun find(
        query: String,
        products: Products,
        foods: FoodTable,
        limit: Int = 4,
        exclude: List<String> = emptyList(),
        checkActive: () -> Unit = {},
    ): List<Suggestion> {
        checkActive()
        if (query.length > Names.MAX_FOOD_LENGTH || limit <= 0) return emptyList()
        val text = Names.clean(query).lowercase()
        val original = FoodLabel(text)
        if (original.plain.length < 2) return emptyList()
        val saved = products.matching(original, limit, checkActive)
        if (saved.size == limit || foods.foods.isEmpty() || isPetProduct(text)) return saved
        val cleaned = text.replace(amount, "").replace(count, "").replace(descriptions, "")
        val joined = FoodMatch.index(foods).joinCompound(cleaned)
        val label = if (joined == text) original else FoodLabel(joined)
        if (label.plain.length < 2 || label.plain in foreignNames) return saved

        val stated = if (label.words.size == 1) emptySet() else FoodMatch.stated(cleaned, foods, checkActive).mapTo(HashSet()) { it.id }
        val coloured = if (label.words.size == 2 && label.words.first() in colours) label.stems.last() else null
        val taken = saved.mapNotNullTo(HashSet()) { it.product.foodId } + exclude
        val known = products.known
        val index = labels(foods).byInitial
        val candidates = if (coloured == null) index[label.plain.first()].orEmpty()
        else (index[label.plain.first()].orEmpty() + index[coloured.first()].orEmpty()).distinct()
        val perName = HashMap<String, Int>()
        val matches = candidates.mapNotNull { row ->
            checkActive()
            if (row.food.id in taken) return@mapNotNull null
            val colour = coloured != null && row.food.category == Category.PRODUCE && row.name.stems.singleOrNull() == coloured
            val match = rank(label, row, colour || row.food.id in stated) ?: return@mapNotNull null
            match to row
        }
        val found = matches.sortedWith(
            compareBy<Pair<Match, Row>> { it.first.rank }
                .thenBy { it.second.food.id !in known }
                .thenBy { !it.second.food.common }
                .thenBy { if (it.first.rank in Rank.NAME_START..Rank.ALIAS_PART) 0 else it.second.preference },
        ).asSequence().filter { (_, row) ->
            val count = perName.getOrDefault(row.name.plain, 0)
            perName[row.name.plain] = count + 1
            count < MAX_SAME_NAME
        }.take(limit - saved.size).map { (match, row) -> Suggestion.OfFood(row.food, match.alias) }
        return saved + found
    }
}
