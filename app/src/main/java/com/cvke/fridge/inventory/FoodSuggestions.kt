package com.cvke.fridge.inventory

import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Product
import java.util.WeakHashMap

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

    private val AMBIGUOUS = Any()
    private val NO_ALIAS = Any()

    private class CachedFoodIndex(val table: FoodTable, val index: FoodIndex)

    private class CachedProductIndex(val products: List<Product>, val index: ProductIndex)

    private val unmodifiableListClass = java.util.Collections.unmodifiableList(emptyList<Product>()).javaClass

    @Volatile
    private var cachedFoodIndex: CachedFoodIndex? = null

    @Volatile
    private var cachedProductIndex: CachedProductIndex? = null

    private val indexCache = WeakHashMap<FoodTable, FoodIndex>()

    private fun hasSpecialCaseFold(text: String): Boolean {
        for (i in 0 until text.length) {
            val c = text[i]
            if (c.code > 127 && (c == '\u0131' || c == '\u0130' || c == '\u017F' || c == '\u212A')) return true
        }
        return false
    }

    private fun bigramKey(c0: Char, c1: Char): Int = (c0.code shl 16) or c1.code

    private fun isWordChar(c: Char): Boolean {
        if (c <= 'z') {
            return (c in 'a'..'z') || (c in '0'..'9') || (c in 'A'..'Z')
        }
        if (Character.isLetter(c) || Character.isDigit(c)) return true
        val type = Character.getType(c)
        return type == Character.LETTER_NUMBER.toInt() || type == Character.OTHER_NUMBER.toInt()
    }

    private fun splitWords(lower: String): Array<String> {
        val len = lower.length
        var start = -1
        var list: ArrayList<String>? = null
        var single: String? = null
        for (i in 0 until len) {
            if (isWordChar(lower[i])) {
                if (start < 0) start = i
            } else if (start >= 0) {
                val w = lower.substring(start, i)
                if (list != null) {
                    list.add(w)
                } else if (single == null) {
                    single = w
                } else {
                    list = ArrayList<String>(4).apply {
                        add(single!!)
                        add(w)
                    }
                }
                start = -1
            }
        }
        if (start >= 0) {
            val w = if (start == 0) lower else lower.substring(start, len)
            if (list != null) {
                list.add(w)
            } else if (single == null) {
                single = w
            } else {
                list = ArrayList<String>(4).apply {
                    add(single!!)
                    add(w)
                }
            }
        }
        return when {
            list != null -> list.toTypedArray()
            single != null -> arrayOf(single)
            else -> emptyArray()
        }
    }

    private class IndexedFood(
        val tableIndex: Int,
        val food: Food,
        val lowName: String,
        val nameWords: Array<String>,
        val aliases: Array<String>,
        val aliasWords: Array<Array<String>>,
        val lowKeywords: Array<String>,
        val typoWords: Array<String>,
        val fitWords: HashSet<String>,
    )

    private class FoodIndex(foods: FoodTable) {
        val entries: Array<IndexedFood>
        val onlyByNameOrAlias: HashMap<String, Any>
        val hasSpecialCaseFoldName: Boolean
        val prefix2: HashMap<Int, IntArray>
        val typoFirst2: HashMap<Int, IntArray>
        val typoMid2: HashMap<Int, IntArray>
        val byFoodId: HashMap<String, IndexedFood>

        init {
            val list = foods.foods
            val n = list.size
            val exact = HashMap<String, Any>(n * 2 + 16)
            var specialFold = false
            val p2Lists = HashMap<Int, ArrayList<Int>>(512)
            val tFirst2Lists = HashMap<Int, ArrayList<Int>>(512)
            val tMid2Lists = HashMap<Int, ArrayList<Int>>(512)
            val byId = HashMap<String, IndexedFood>(n * 4 / 3 + 1)

            fun addBucket(map: HashMap<Int, ArrayList<Int>>, key: Int, idx: Int) {
                val bucket = map.getOrPut(key) { ArrayList(8) }
                if (bucket.isEmpty() || bucket[bucket.lastIndex] != idx) bucket.add(idx)
            }

            fun addP2(text: String, idx: Int) {
                if (text.length < 2) return
                addBucket(p2Lists, bigramKey(text[0], text[1]), idx)
            }

            // Any 1-edit match of text (len >= 4) against word (len >= 3) satisfies at least one of:
            //  1) edit after index 1: word[0..1] == text[0..1]  -> in typoFirst2[(text[0], text[1])]
            //  2) swap of index (1,2): word[0..1] == (text[0], text[2]) -> in typoFirst2[(text[0], text[2])]
            //  3) edit at index 0 or 1: text[2..3] is intact at word[1..2], word[2..3], or word[3..4] -> in typoMid2[(text[2], text[3])]
            fun addTypoWord(word: String, idx: Int) {
                val len = word.length
                if (len < MIN_TYPO_LENGTH - 1) return
                addBucket(tFirst2Lists, bigramKey(word[0], word[1]), idx)
                addBucket(tMid2Lists, bigramKey(word[1], word[2]), idx)
                if (len >= 4) addBucket(tMid2Lists, bigramKey(word[2], word[3]), idx)
                if (len >= 5) addBucket(tMid2Lists, bigramKey(word[3], word[4]), idx)
            }

            fun putExact(key: String, food: Food) {
                val prev = exact[key]
                when {
                    prev == null -> exact[key] = food
                    prev !== food -> exact[key] = AMBIGUOUS
                }
            }

            entries = Array(n) { i ->
                val food = list[i]
                if (!specialFold && hasSpecialCaseFold(food.name)) specialFold = true
                val lowName = food.name.lowercase()
                val cleanLowName = Names.clean(lowName)
                putExact(cleanLowName, food)
                val nameWords = splitWords(lowName)
                val aliases = food.aliases.toTypedArray()
                val aliasWords = Array(aliases.size) { a -> splitWords(aliases[a]) }
                val lowKeywords = Array(food.keywords.size) { k -> food.keywords[k].lowercase() }

                val typoSet = LinkedHashSet<String>(nameWords.size + lowKeywords.size * 2)
                for (w in nameWords) typoSet.add(w)
                for (kw in lowKeywords) {
                    val kwWords = splitWords(kw)
                    for (w in kwWords) typoSet.add(w)
                }
                val typoWords = typoSet.toTypedArray()

                val fitWords = HashSet<String>(typoWords.size + aliases.size * 2 + 4)
                for (w in typoWords) fitWords.add(w)
                for (a in aliases.indices) {
                    putExact(aliases[a], food)
                    for (w in aliasWords[a]) fitWords.add(w)
                }

                // Populate 2-char prefix index for ranks 0..5.
                addP2(lowName, i)
                for (w in nameWords) addP2(w, i)
                for (a in aliases.indices) {
                    addP2(aliases[a], i)
                    for (w in aliasWords[a]) addP2(w, i)
                }
                for (kw in lowKeywords) addP2(kw, i)

                // Populate bigram indices for rank-6 typo queries.
                for (w in typoWords) addTypoWord(w, i)
                for (a in aliasWords.indices) {
                    for (w in aliasWords[a]) addTypoWord(w, i)
                }

                val entry = IndexedFood(i, food, lowName, nameWords, aliases, aliasWords, lowKeywords, typoWords, fitWords)
                byId.putIfAbsent(food.id, entry)
                entry
            }

            onlyByNameOrAlias = exact
            hasSpecialCaseFoldName = specialFold
            prefix2 = HashMap<Int, IntArray>(p2Lists.size * 4 / 3 + 1).apply {
                for ((k, v) in p2Lists) put(k, v.toIntArray())
            }
            typoFirst2 = HashMap<Int, IntArray>(tFirst2Lists.size * 4 / 3 + 1).apply {
                for ((k, v) in tFirst2Lists) put(k, v.toIntArray())
            }
            typoMid2 = HashMap<Int, IntArray>(tMid2Lists.size * 4 / 3 + 1).apply {
                for ((k, v) in tMid2Lists) put(k, v.toIntArray())
            }
            byFoodId = byId
        }
    }

    private class IndexedProduct(
        val product: Product,
        val lowName: String,
        val nameWords: Array<String>,
    )

    private class ProductIndex(products: List<Product>) {
        val size = products.size
        val first: Product? = products.firstOrNull()
        val last: Product? = products.lastOrNull()
        val entries: Array<IndexedProduct>
        val knownFoodIds: HashSet<String>
        val prefix2: HashMap<Int, IntArray>
        val typoFirst2: HashMap<Int, IntArray>
        val typoMid2: HashMap<Int, IntArray>

        init {
            val n = products.size
            val known = HashSet<String>(n * 2)
            val p2Lists = HashMap<Int, ArrayList<Int>>(minOf(n * 2, 256))
            val tFirst2Lists = HashMap<Int, ArrayList<Int>>(minOf(n * 2, 256))
            val tMid2Lists = HashMap<Int, ArrayList<Int>>(minOf(n * 2, 256))

            fun addBucket(map: HashMap<Int, ArrayList<Int>>, key: Int, idx: Int) {
                val bucket = map.getOrPut(key) { ArrayList(4) }
                if (bucket.isEmpty() || bucket[bucket.lastIndex] != idx) bucket.add(idx)
            }

            entries = Array(n) { i ->
                val product = products[i]
                product.foodId?.let(known::add)
                val lowName = product.name.lowercase()
                val nameWords = splitWords(lowName)
                if (lowName.length >= 2) addBucket(p2Lists, bigramKey(lowName[0], lowName[1]), i)
                for (w in nameWords) {
                    val len = w.length
                    if (len >= 2) addBucket(p2Lists, bigramKey(w[0], w[1]), i)
                    if (len >= MIN_TYPO_LENGTH - 1) {
                        addBucket(tFirst2Lists, bigramKey(w[0], w[1]), i)
                        addBucket(tMid2Lists, bigramKey(w[1], w[2]), i)
                        if (len >= 4) addBucket(tMid2Lists, bigramKey(w[2], w[3]), i)
                        if (len >= 5) addBucket(tMid2Lists, bigramKey(w[3], w[4]), i)
                    }
                }
                IndexedProduct(product, lowName, nameWords)
            }

            knownFoodIds = known
            prefix2 = HashMap<Int, IntArray>(p2Lists.size * 4 / 3 + 1).apply {
                for ((k, v) in p2Lists) put(k, v.toIntArray())
            }
            typoFirst2 = HashMap<Int, IntArray>(tFirst2Lists.size * 4 / 3 + 1).apply {
                for ((k, v) in tFirst2Lists) put(k, v.toIntArray())
            }
            typoMid2 = HashMap<Int, IntArray>(tMid2Lists.size * 4 / 3 + 1).apply {
                for ((k, v) in tMid2Lists) put(k, v.toIntArray())
            }
        }
    }

    private fun productIndexOf(products: List<Product>): ProductIndex {
        val cacheable = products.javaClass == unmodifiableListClass
        if (cacheable) {
            val cached = cachedProductIndex
            if (cached != null && cached.products === products) return cached.index
        }
        val built = ProductIndex(products)
        if (cacheable) cachedProductIndex = CachedProductIndex(products, built)
        return built
    }

    private fun indexOf(foods: FoodTable): FoodIndex {
        val cached = cachedFoodIndex
        if (cached != null && cached.table === foods) return cached.index
        return synchronized(indexCache) {
            indexCache.getOrPut(foods) { FoodIndex(foods) }.also {
                cachedFoodIndex = CachedFoodIndex(foods, it)
            }
        }
    }

    private class ScoredFood(
        val rank: Int,
        val notKnown: Boolean,
        val notCommon: Boolean,
        val tableIndex: Int,
        val food: Food,
        val alias: String?,
        val lowName: String,
    )

    private val scoredFoodOrder = Comparator<ScoredFood> { a, b ->
        if (a.rank != b.rank) return@Comparator a.rank - b.rank
        if (a.notKnown != b.notKnown) return@Comparator if (a.notKnown) 1 else -1
        if (a.notCommon != b.notCommon) return@Comparator if (a.notCommon) 1 else -1
        a.tableIndex - b.tableIndex
    }

    private class ScoredProduct(val rank: Int, val product: Product)

    private val scoredProductOrder = Comparator<ScoredProduct> { a, b ->
        if (a.rank != b.rank) return@Comparator a.rank - b.rank
        val nameCmp = String.CASE_INSENSITIVE_ORDER.compare(a.product.name, b.product.name)
        if (nameCmp != 0) return@Comparator nameCmp
        a.product.id.compareTo(b.product.id)
    }

    /** Rank 0..5 check on an [IndexedFood] (exact / prefix). */
    private fun prefixRank(text: String, entry: IndexedFood): Pair<Int, String?>? {
        if (entry.lowName == text) return 0 to null
        val aliases = entry.aliases
        for (i in aliases.indices) {
            if (aliases[i] == text) return 0 to aliases[i]
        }
        if (entry.lowName.startsWith(text)) return 1 to null
        for (i in aliases.indices) {
            if (aliases[i].startsWith(text)) return 2 to aliases[i]
        }
        val nameWords = entry.nameWords
        for (i in nameWords.indices) {
            if (nameWords[i].startsWith(text)) return 3 to null
        }
        val aliasWords = entry.aliasWords
        for (i in aliasWords.indices) {
            val words = aliasWords[i]
            for (j in words.indices) {
                if (words[j].startsWith(text)) return 4 to aliases[i]
            }
        }
        val lowKeywords = entry.lowKeywords
        for (i in lowKeywords.indices) {
            if (lowKeywords[i].startsWith(text)) return 5 to null
        }
        return null
    }

    /** Rank 6 check on an [IndexedFood] (1-edit typo on a word or its prefix). */
    private fun typoMatchAliasOrMarker(text: String, entry: IndexedFood): Any? {
        val typoWords = entry.typoWords
        for (i in typoWords.indices) {
            if (closeTo(text, typoWords[i])) return NO_ALIAS
        }
        val aliasWords = entry.aliasWords
        for (i in aliasWords.indices) {
            val words = aliasWords[i]
            for (j in words.indices) {
                if (closeTo(text, words[j])) return entry.aliases[i]
            }
        }
        return null
    }

    private fun prefixRankProduct(text: String, entry: IndexedProduct): Int {
        if (entry.lowName == text) return 0
        if (entry.lowName.startsWith(text)) return 1
        val words = entry.nameWords
        for (i in words.indices) {
            if (words[i].startsWith(text)) return 3
        }
        return -1
    }

    private fun typoMatchesProduct(text: String, entry: IndexedProduct): Boolean {
        val words = entry.nameWords
        for (i in words.indices) {
            if (closeTo(text, words[i])) return true
        }
        return false
    }

    /** True when the [word], or its start, has one change from the [text]. Zero allocations. */
    private fun closeTo(text: String, word: String): Boolean {
        val m = text.length
        val n = word.length
        if (n < m - 1) return false
        if (m >= 2 && n >= 2) {
            val t0 = text[0]
            val t1 = text[1]
            val w0 = word[0]
            val w1 = word[1]
            if (w0 != t0 && w1 != t1 && w0 != t1 && w1 != t0) return false
        }
        if (n <= m + 1 && isWithinOneEdit(text, word, n)) return true
        return n > m && isWithinOneEdit(text, word, m)
    }

    /** Exact zero-allocation check for Damerau-Levenshtein distance <= 1 between [a] and `b[0 until bLen]`. */
    private fun isWithinOneEdit(a: String, b: String, bLen: Int): Boolean {
        val m = a.length
        val diff = m - bLen
        if (diff > 1 || diff < -1) return false
        val minLen = if (m < bLen) m else bLen
        var i = 0
        while (i < minLen && a[i] == b[i]) i++
        if (i == minLen) return true
        return when (diff) {
            0 -> {
                var k = i + 1
                var subOk = true
                while (k < m) {
                    if (a[k] != b[k]) {
                        subOk = false
                        break
                    }
                    k++
                }
                if (subOk) return true
                if (i + 1 >= m || a[i] != b[i + 1] || a[i + 1] != b[i]) return false
                k = i + 2
                while (k < m) {
                    if (a[k] != b[k]) return false
                    k++
                }
                true
            }
            1 -> {
                var k = i
                while (k < bLen) {
                    if (a[k + 1] != b[k]) return false
                    k++
                }
                true
            }
            else -> {
                var k = i
                while (k < m) {
                    if (a[k] != b[k + 1]) return false
                    k++
                }
                true
            }
        }
    }

    /** The number of letters to add, remove, change, or swap with the next letter to make [b] from [a]. */
    internal fun changes(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        if (kotlin.math.abs(m - n) > 1) return 2
        if (a == b) return 0
        return if (isWithinOneEdit(a, b, n)) 1 else 2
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
        val allowTypo = text.length >= MIN_TYPO_LENGTH && text.indexOf(' ') < 0

        val p2Key = bigramKey(text[0], text[1])
        val swapKey = if (allowTypo) bigramKey(text[0], text[2]) else 0
        val midKey = if (allowTypo) bigramKey(text[2], text[3]) else 0

        val productIndex = if (products.isEmpty()) null else productIndexOf(products)
        val foundProducts: List<Suggestion.OfProduct>
        if (productIndex == null) {
            foundProducts = emptyList()
        } else {
            val pEntries = productIndex.entries
            val pCandidates = productIndex.prefix2[p2Key]
            val scoredProducts = ArrayList<ScoredProduct>(pCandidates?.size ?: 0)
            if (pCandidates != null) {
                for (k in pCandidates.indices) {
                    val entry = pEntries[pCandidates[k]]
                    val r = prefixRankProduct(text, entry)
                    if (r >= 0) scoredProducts.add(ScoredProduct(r, entry.product))
                }
            }
            val prodLimit = minOf(MAX_PRODUCTS, limit)
            if (allowTypo && scoredProducts.size < prodLimit) {
                val matchedIds = if (scoredProducts.isEmpty()) {
                    null
                } else {
                    HashSet<String>(scoredProducts.size * 2).apply {
                        for (i in scoredProducts.indices) add(scoredProducts[i].product.id)
                    }
                }
                val pb0 = productIndex.typoFirst2[p2Key]
                val pb1 = if (swapKey != p2Key) productIndex.typoFirst2[swapKey] else null
                val pb2 = productIndex.typoMid2[midKey]
                val pVisited = HashSet<Int>(((pb0?.size ?: 0) + (pb1?.size ?: 0) + (pb2?.size ?: 0)) * 2 + 4)

                fun scanProducts(bucket: IntArray?) {
                    if (bucket == null) return
                    for (k in bucket.indices) {
                        val idx = bucket[k]
                        if (!pVisited.add(idx)) continue
                        val entry = pEntries[idx]
                        if (matchedIds != null && entry.product.id in matchedIds) continue
                        if (typoMatchesProduct(text, entry)) scoredProducts.add(ScoredProduct(6, entry.product))
                    }
                }

                scanProducts(pb0)
                scanProducts(pb1)
                scanProducts(pb2)
            }
            if (scoredProducts.isEmpty()) {
                foundProducts = emptyList()
            } else {
                if (scoredProducts.size > 1) scoredProducts.sortWith(scoredProductOrder)
                val count = minOf(prodLimit, scoredProducts.size)
                foundProducts = ArrayList<Suggestion.OfProduct>(count)
                for (i in 0 until count) foundProducts.add(Suggestion.OfProduct(scoredProducts[i].product))
            }
        }

        val foodLimit = limit - foundProducts.size
        if (foodLimit <= 0 || foods.foods.isEmpty()) return foundProducts

        val taken = if (foundProducts.isEmpty()) {
            null
        } else {
            HashSet<String>(foundProducts.size * 2).apply {
                for (i in foundProducts.indices) foundProducts[i].product.foodId?.let(::add)
            }
        }
        val known = productIndex?.knownFoodIds

        val index = indexOf(foods)
        val entries = index.entries
        val prefixCandidates = index.prefix2[p2Key]

        val prefixMatches = ArrayList<ScoredFood>(prefixCandidates?.size ?: 0)
        if (prefixCandidates != null) {
            for (k in prefixCandidates.indices) {
                val entry = entries[prefixCandidates[k]]
                val food = entry.food
                if (taken != null && food.id in taken) continue
                val match = prefixRank(text, entry) ?: continue
                prefixMatches.add(
                    ScoredFood(
                        rank = match.first,
                        notKnown = known == null || food.id !in known,
                        notCommon = !food.common,
                        tableIndex = entry.tableIndex,
                        food = food,
                        alias = match.second,
                        lowName = entry.lowName,
                    ),
                )
            }
        }

        if (prefixMatches.size > 1) prefixMatches.sortWith(scoredFoodOrder)
        val result = ArrayList<Suggestion>(foundProducts.size + foodLimit)
        result.addAll(foundProducts)

        val perName = HashMap<String, Int>(foodLimit * 2)
        var addedFoods = 0
        for (i in prefixMatches.indices) {
            val s = prefixMatches[i]
            val count = perName[s.lowName] ?: 0
            if (count < MAX_SAME_NAME) {
                perName[s.lowName] = count + 1
                result.add(Suggestion.OfFood(s.food, s.alias))
                addedFoods++
                if (addedFoods >= foodLimit) return result
            }
        }

        // Only run rank-6 typo matching if prefix ranks 0..5 did not already fill the limit.
        if (allowTypo && addedFoods < foodLimit) {
            val remaining = foodLimit - addedFoods
            val matchedInPrefix = if (prefixMatches.isEmpty()) {
                null
            } else {
                HashSet<Int>(prefixMatches.size * 2).apply {
                    for (i in prefixMatches.indices) add(prefixMatches[i].tableIndex)
                }
            }

            val b0 = index.typoFirst2[p2Key]
            val b1 = if (swapKey != p2Key) index.typoFirst2[swapKey] else null
            val b2 = index.typoMid2[midKey]

            val typoMatches = ArrayList<ScoredFood>()
            val visited = HashSet<Int>(((b0?.size ?: 0) + (b1?.size ?: 0) + (b2?.size ?: 0)) * 2 + 8)

            fun scanBucket(bucket: IntArray?) {
                if (bucket == null) return
                for (k in bucket.indices) {
                    val idx = bucket[k]
                    if (!visited.add(idx)) continue
                    if (matchedInPrefix != null && idx in matchedInPrefix) continue
                    val entry = entries[idx]
                    val food = entry.food
                    if (taken != null && food.id in taken) continue
                    val marker = typoMatchAliasOrMarker(text, entry) ?: continue
                    val alias = if (marker === NO_ALIAS) null else marker as String
                    typoMatches.add(
                        ScoredFood(
                            rank = 6,
                            notKnown = known == null || food.id !in known,
                            notCommon = !food.common,
                            tableIndex = entry.tableIndex,
                            food = food,
                            alias = alias,
                            lowName = entry.lowName,
                        ),
                    )
                }
            }

            scanBucket(b0)
            scanBucket(b1)
            scanBucket(b2)

            if (typoMatches.size > 1) typoMatches.sortWith(scoredFoodOrder)
            var addedTypo = 0
            for (i in typoMatches.indices) {
                val s = typoMatches[i]
                val count = perName[s.lowName] ?: 0
                if (count < MAX_SAME_NAME) {
                    perName[s.lowName] = count + 1
                    result.add(Suggestion.OfFood(s.food, s.alias))
                    addedTypo++
                    if (addedTypo >= remaining) break
                }
            }
        }

        return result
    }

    /**
     * The food with this name, when exactly one food of the table has it as its name or as an alias. Case has no
     * effect. "Yoghurt" gets the food "Yogurt".
     */
    fun onlyFoodNamed(name: String, foods: FoodTable): Food? {
        if (foods.foods.isEmpty()) return null
        val cleaned = Names.clean(name)
        if (cleaned.isEmpty()) return null
        val index = indexOf(foods)
        val text = cleaned.lowercase()
        if (!hasSpecialCaseFold(cleaned) && !index.hasSpecialCaseFoldName) {
            return index.onlyByNameOrAlias[text] as? Food
        }
        return foods.foods.filter { Names.same(it.name, cleaned) || text in it.aliases }.singleOrNull()
    }

    /**
     * True when the [name] can be a name for the [food]: a word of the name is a word of the name of the food, of an
     * alias, or of a keyword. "Cheddar" fits the food "Cheese" with the keyword "cheddar". "Bread" does not fit "Milk".
     */
    fun fits(food: Food, name: String): Boolean {
        val nameWords = splitWords(name.lowercase())
        if (nameWords.isEmpty()) return false
        val cached = cachedFoodIndex?.index?.byFoodId?.get(food.id)
        if (cached != null && cached.food === food) {
            val fitWords = cached.fitWords
            for (i in nameWords.indices) {
                if (nameWords[i] in fitWords) return true
            }
            return false
        }
        val known = HashSet<String>(16)
        for (w in splitWords(food.name.lowercase())) known.add(w)
        for (a in food.aliases) for (w in splitWords(a.lowercase())) known.add(w)
        for (k in food.keywords) for (w in splitWords(k.lowercase())) known.add(w)
        for (i in nameWords.indices) {
            if (nameWords[i] in known) return true
        }
        return false
    }
}
