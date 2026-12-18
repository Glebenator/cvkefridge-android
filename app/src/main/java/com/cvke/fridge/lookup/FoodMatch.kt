// Identify a food, offer its possible forms or leave the name unmatched.
package com.cvke.fridge.lookup

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.inventory.Names

sealed interface FoodChoice {
    data class One(override val food: Food) : FoodChoice

    data class Forms(val foods: List<Food>) : FoodChoice {
        init {
            require(foods.size in 1..FoodMatch.MAX_FORMS)
        }
    }

    data object None : FoodChoice

    val food: Food? get() = null
    val forms: List<Food> get() = (this as? Forms)?.foods.orEmpty()
}

object FoodMatch {
    private val preparedDishes = setOf("soup", "dish", "sandwich", "meal", "dinner")
    private val distinctForms = setOf("instant", POWDER, "ultra-pasteurized")
    private val formsOfTags = setOf(FROZEN, CANNED)
    private val preparations = setOf(
        "mashed", "cooked", "roasted", "fried", "baked", "pickled", "marinated", "stuffed", "breaded", "smoked", "dried", "puree",
        "grilled", "barbecued", "boiled", "steamed", "braised", "stewed", "poached", "toasted", "sauteed", "caramelized", "candied",
        "glazed", "battered", "creamed", "juiced",
    ).mapTo(HashSet(), ::foodWord)

    private val cuts =
        setOf("sliced", "slice", "diced", "chopped", "shredded", "grated", PEELED, "crushed", "minced", "ground").mapTo(HashSet(), ::foodWord)

    private const val PEELED = "peeled"

    private val preparedWords = packageWords + setOf("processed", "luncheon", "cured")
    private val pieces = setOf("chunk", "piece", "fillet", "portion")
    private val units = setOf("g", "kg", "ml", "l", "cl", "dl", "oz", "lb", "pack", "pk", "pcs", "x")
    private val generic = setOf("drink", "beverage", "food", "product")
    private val substitutes = setOf(
        "vegan", "vegetarian", "alternative", "imitation", "substitute", "style", "flavor", "meatless", "veggie", "mock", "faux",
        "analogue", "replacement",
    ).mapTo(HashSet(), ::foodWord)

    private val substituteStarts = listOf("vegan", "vegetar", "vegetal")
    private val substituteBases = setOf("tofu", "seitan", "tempeh", "soy", "quorn")
    private val animalFoods = setOf(Category.MEAT, Category.DAIRY)
    private val kinds = setOf(
        "soup", "salad", "sauce", "jam", "jelly", "marmalade", "compote", "curd", "chip", "crisp", "juice", "pie", "cake", "spread",
        "dip", "mousse", "paste", "pate", "chutney", "relish", "smoothie", "crumble", "tart", "lasagne", "lasagna", "casserole",
        "risotto", "curry", "stew", "kebab", "quiche", "fritter", "croquette", "waffle", "pancake", "dumpling", "ravioli", "nectar",
        "cordial", "syrup", "extract", "seasoning", "sorbet", "powder", "sandwich", "burger",
        "meal", "dinner", "mix", "stock", "skewer", "ring", "bake", "kiev", "goujon", "schnitzel", "wellington", "gratin",
        "omelette", "omelet", "frittata", "stroganoff",
        "korma", "tikka", "masala", "biryani", "paella", "pilaf", "burrito", "taco", "wrap", "pasty", "strudel", "cobbler",
        "pudding", "custard", "trifle", "hotpot", "satay", "tempura", "fajita", "enchilada", "finger", "nugget", "gravy",
        "batter", "breadcrumb", "marinade", "dressing",
    ).mapTo(HashSet(), ::foodWord)

    private val substitutePhrases = listOf(setOf("plant", "based"), setOf("meat", "free"), setOf("dairy", "free"))

    @Volatile
    private var prepared: FoodIndex? = null

    internal fun index(foods: FoodTable): FoodIndex {
        prepared?.takeIf { it.table === foods }?.let { return it }
        if (foods.foods.isEmpty()) return FoodIndex(foods)
        return synchronized(this) {
            prepared?.takeIf { it.table === foods } ?: FoodIndex(foods).also { prepared = it }
        }
    }

    private fun fits(alias: Set<String>, from: FoodEntry, to: FoodEntry): Boolean {
        val shared = from.terms.filter { it in to.terms }.flatMapTo(HashSet()) { it }
        val own = alias - shared
        return alias !in to.terms && (own.any(to.description::contains) || to.givesKindsOf(from)) &&
            own.none { it in from.description && it !in to.description }
    }

    private fun describedWords(product: FoodEvidence, first: FoodEntry, second: FoodEntry): Pair<Set<String>, Set<String>> {
        val words = product.words
        fun fitting(from: FoodEntry, to: FoodEntry) = from.aliasesIn(words).filter { alias -> fits(alias, from, to) }
        val ofBoth = (fitting(first, second) + fitting(second, first)).flatMapTo(HashSet()) { it }
        val ofTagOneLevelUp = product.weak.filterTo(HashSet()) { it in first.vocabulary && it in second.vocabulary }
        return (first.described(product, selecting = true) - ofTagOneLevelUp + ofBoth) to (second.described(product) - ofTagOneLevelUp + ofBoth)
    }

    private fun selects(product: FoodEvidence, first: FoodEntry, second: FoodEntry): Boolean {
        val (described, other) = describedWords(product, first, second)
        if (described.size <= other.size || !described.containsAll(other)) return false
        val otherHasAlias = second.aliasesIn(product.words).any { it !in first.terms }
        return !otherHasAlias || first.description.any { it in first.selecting(product) && it !in other }
    }

    private fun covers(product: FoodEvidence, first: FoodEntry, second: FoodEntry): Boolean {
        val (described, other) = describedWords(product, first, second)
        return described.containsAll(other)
    }

    private fun heads(words: Set<String>, terms: Set<Set<String>>): List<Set<String>> {
        val inWords = terms.filter(words::containsAll)
        return inWords.filter { term -> inWords.none { it.size > term.size && it.containsAll(term) } }
    }

    private fun forms(words: Set<String>, terms: Set<Set<String>>, permitted: List<FoodEntry>): Set<FoodEntry>? {
        val heads = heads(words, terms)
        fun ownersOf(head: Set<String>): Set<FoodEntry> {
            val owners = permitted.filter { head in it.terms }
            return permitted.filterTo(LinkedHashSet()) { entry ->
                owners.any { owner -> owner.name == entry.name || owner.terms.any { it in entry.terms && words.containsAll(it) } }
            }
        }
        val forms = ownersOf(heads.firstOrNull() ?: return null)
        if (heads.drop(1).any { ownersOf(it) != forms }) return null
        fun partOf(head: Set<String>, term: Set<String>) = term.size < head.size && head.containsAll(term)

        val stated = permitted.filterTo(HashSet()) { entry ->
            entry !in forms && heads.any { head -> entry.vocabulary.containsAll(head) && entry.terms.any { partOf(head, it) } }
        }

        val examples = heads.flatMapTo(HashSet()) { head ->
            forms.filter { head in it.aliases && it.name != head }.flatMap { owner ->
                terms.filter { term ->
                    partOf(head, term) && term !in owner.terms && owner.description.containsAll(term) && term.none(owner.name::contains)
                }
            }
        }
        if (stated.isEmpty() && examples.isEmpty()) return forms
        return permitted.filterTo(LinkedHashSet()) { entry -> entry in forms || entry in stated || entry.terms.any(examples::contains) }
    }

    private fun names(tag: FoodTerms, entry: FoodEntry): Boolean =
        entry.terms.any(tag.words::containsAll) && entry.vocabulary.containsAll(tag.words - connectors)

    private class TagText(val text: FoodTerms, val completed: Boolean)

    private fun texts(tags: CategoryTerms, terms: Set<Set<String>>): List<TagText> = tags.specific.flatMap { tag ->
        listOf(TagText(tag, false)) + (tags.formWords - tag.words)
            .map { tag + FoodTerms(setOf(it), emptySet(), emptySet()) }
            .filter { it.words in terms }
            .map { TagText(it, true) }
    }

    private fun isLevelUp(tag: FoodTerms, forms: Set<FoodEntry>, product: FoodEvidence, terms: Set<Set<String>>, foods: List<FoodEntry>): Boolean {
        if (tag.words.any(groupWords::contains)) return true
        if (heads(tag.words, terms).all { term -> forms.any { it.description.containsAll(term) } }) return true
        val own = forms.flatMap { it.terms }.filter(product.words::containsAll)
        val named = foods.filter { it !in forms && !it.madeAtHome && names(tag, it) }
        return named.isNotEmpty() && named.all { food -> own.any(food.vocabulary::containsAll) || product.tagForms.any(food::conflictsWith) }
    }

    private fun outside(
        texts: List<TagText>, tags: CategoryTerms, name: FoodTerms, inCategory: List<FoodEntry>, rest: List<FoodEntry>, permitted: (FoodEntry) -> Boolean,
    ): Set<FoodEntry> = texts.flatMapTo(LinkedHashSet()) { tag ->
        if (inCategory.any { entry -> entry.terms.any(tag.text.words::containsAll) }) return@flatMapTo emptyList()
        val named = rest.filter { !it.madeAtHome && names(tag.text, it) }
        if (named.isEmpty()) return@flatMapTo emptyList()
        val product = FoodEvidence(name + tag.text, tags)
        val notGiven = named.any { entry ->
            !permitted(entry) || product.selectedForms.any(entry::conflictsWith) ||
                formsOfTags.any { entry.describes(it) && it !in product.forms } ||
                (entry.terms.none(name.words::containsAll) && entry.aliases.none(tag.text.words::containsAll) &&
                    (entry.subtitleWords - packageWords).let { kind -> kind.isNotEmpty() && kind.none(product.describing::contains) })
        }
        if (notGiven) emptyList() else named
    }

    private fun withTags(
        name: FoodTerms, tags: CategoryTerms, texts: List<TagText>, terms: Set<Set<String>>, permitted: List<FoodEntry>, all: FoodIndex,
        checkActive: () -> Unit,
    ): FoodEvidence? {
        val eligible = permitted.toHashSet()
        fun naming(text: FoodTerms) = all.termsIn(text.words).any(terms::contains)
        val (known, unknown) = texts.partition {
            checkActive()
            naming(it.text)
        }
        val (clearTexts, otherTexts) = known.partition { tag -> permitted.any { names(tag.text, it) } }
        val clear = clearTexts.map { it.text }
        val others = otherTexts.map { it.text }
        val named = naming(name)
        if (!named && clear.isEmpty()) return FoodEvidence(name, tags)
        val foreign = unknown.map { it.text }.filterTo(HashSet()) { tag ->
            all.candidates(tag.words).any { it !in eligible && !it.madeAtHome && names(tag, it) }
        }
        fun levelUp(tag: FoodTerms, forms: Set<FoodEntry>, text: FoodTerms): Boolean {
            val product = FoodEvidence(text, tags)
            val namedTerms = all.termsIn(tag.words)
            return if (tag in foreign) {
                isLevelUp(tag, forms, product, namedTerms.toSet(), all.candidates(tag.words))
            } else {
                isLevelUp(tag, forms, product, namedTerms.filterTo(HashSet(), terms::contains), permitted)
            }
        }

        val giving = if (named) emptyList() else {
            val vocabulary = permitted.flatMapTo(HashSet()) { entry -> entry.terms.flatten() }
            val groups = clear.groupBy { it.words.intersect(vocabulary) }
            clear.filter { tag ->
                checkActive()
                val text = name + tag
                val forms = forms(text.words, terms, permitted) ?: return@filter false
                groups.all { (words, group) ->
                    text.words.containsAll(words) || forms(text.words + words, terms, permitted) != null ||
                        group.all { other -> other === tag || levelUp(other, forms, text) }
                }
            }
        }
        if (!named && giving.isEmpty()) return null
        val base = giving.fold(name, FoodTerms::plus)
        val forms = forms(base.words, terms, permitted) ?: return null
        val (about, apart) = clear.partition { tag ->
            checkActive()
            base.words.containsAll(tag.words) || forms(base.words + tag.words, terms, permitted) != null
        }
        val agreed = named && about.isNotEmpty()
        if (!agreed && (apart.any { !levelUp(it, forms, base) } || foreign.any { !levelUp(it, forms, base) })) return null
        val text = about.fold(base, FoodTerms::plus)
        val heads = heads(text.words, terms)
        val (same, different) = others.partition { tag -> heads(text.words + tag.words, terms) == heads }

        if (!named && different.any { tag -> tag.words.none(groupWords::contains) }) return null

        val given = heads(base.words, terms)
        val (exact, oneLevelUp) = (about + same).partition { tag -> given.any(tag.words::containsAll) }
        val weak = oneLevelUp.flatMapTo(HashSet()) { it.words } - base.words - exact.flatMapTo(HashSet()) { it.words }
        val allGiven = giving.flatMapTo(HashSet()) { it.words }
        val oneHasAll = giving.isEmpty() || giving.any { it.words.containsAll(allGiven) }
        val ofSomeTags = if (oneHasAll) emptySet() else
            allGiven - giving.map { it.words }.reduce { shared, words -> shared.intersect(words) } - name.words
        val completed = clearTexts.any { it.completed && it.text in giving }
        return FoodEvidence(same.fold(text, FoodTerms::plus), tags, weak + ofSomeTags, completed)
    }

    private fun namesSecondFood(
        name: FoodTerms, product: FoodEvidence, form: FoodEntry, forms: Set<FoodEntry>, heads: List<Set<String>>, all: FoodIndex,
    ): Boolean {
        val words = product.words
        val own = (form.name + form.terms.filter(words::containsAll).flatMapTo(HashSet()) { it }) - connectors
        fun isAgainst(word: String) = word !in form.vocabulary && word !in connectors
        return own.any { token ->
            all.byNameWord[token].orEmpty().any { other ->
                other.name != form.name && other !in forms &&
                (other.name.any { it in words && isAgainst(it) } ||
                    (product.selectedForms.none(other::conflictsWith) && other.subtitleWords.any { it in name.words && isAgainst(it) })) &&
                other.terms.none { term -> heads.any { head -> term.size < head.size && head.containsAll(term) } }
            }
        }
    }

    private fun formsConflict(name: FoodName, product: FoodEvidence, tags: CategoryTerms?): Boolean {
        val text = name.text
        val shown = text.words + tags?.specificWords.orEmpty()
        val negated = formsNegatedBy(text.negated + text.neutral)
        return shown.any { word -> conflictingForms[word]?.any(product.forms::contains) == true } ||
            name.notForms.any(product.forms::contains) ||
            negated.any(formsIn(text.words + text.neutral)::contains) ||
            (tags != null && negated.any(tags.forms::contains)) ||
            formsIn(text.words).count { it in packageForms } > 1
    }

    private fun wordsConflict(name: FoodTerms, tags: CategoryTerms, terms: Set<Set<String>>): Boolean {
        val negated = name.negated + name.neutral
        if (negated.isEmpty() && tags.specific.none { it.negated.isNotEmpty() }) return false
        return tags.specific.any { tag ->
            terms.any(tag.words::containsAll) && (tag.words.any(negated::contains) || tag.negated.any(name.words::contains))
        }
    }

    private fun isSubstitute(word: String): Boolean = word in substitutes || substituteStarts.any(word::startsWith)

    private fun isOtherPreparation(product: FoodEvidence, tags: CategoryTerms?, result: FoodEntry): Boolean {
        val ofGroups = tags?.groups.orEmpty()
        val ofAllTags = tags?.specificWords.orEmpty()
        val shown = if (tags == null) product.words else product.words + tags.wordsFor(result)
        val animal = result.food.category in animalFoods
        if (result.food.category == Category.DAIRY && "dairy" in product.text.negated) return true
        if (result.food.category == Category.MEAT && "meat" in product.text.negated) return true
        if (result.food.category != Category.CANNED && result.food.category != Category.MEALS &&
            ofAllTags.any { it in preparedDishes && it !in result.vocabulary }
        ) return true
        if (result.food.category == Category.MEAT && "raw" in shown && "deli" in result.vocabulary) return true
        if (product.explicit.any { it in distinctForms && !result.describes(it) && it !in result.required }) return true
        if (CONCENTRATE in product.explicit && !result.describes(CONCENTRATE) && "paste" !in result.name) return true
        return hasDifferentCut(shown, result) || shown.any { word ->
            (word in preparations || isSubstitute(word)) && word !in result.vocabulary && formsIn(setOf(word)).none(result::describes)
        } || substitutePhrases.any { shown.containsAll(it) && !result.vocabulary.containsAll(it) } ||
            (product.words + ofGroups).any { it in substituteBases && it !in result.vocabulary } ||
            (animal && ofAllTags.any { word -> substituteStarts.any(word::startsWith) && word !in result.vocabulary })
    }

    private fun hasDifferentCut(shown: Set<String>, result: FoodEntry): Boolean {
        if (exclusiveForms.any(result::supports) || result.vocabulary.any(preparedWords::contains)) return false
        return shown.any { word ->
            word in cuts && word !in result.vocabulary && (word != PEELED || result.food.category == Category.PRODUCE)
        }
    }

    private fun namesOtherProduct(name: FoodName, heads: List<Set<String>>, tags: CategoryTerms?, form: FoodEntry, all: FoodIndex): Boolean {
        if (name.within.any { it in kinds && it !in liquids && it !in form.vocabulary }) return true
        val inWhat = name.within.lastOrNull()
        if (inWhat != null && inWhat in all.nameWords && inWhat !in liquids && inWhat !in form.vocabulary) return true
        if (name.added.any { it in kinds && it !in liquids && it !in form.vocabulary }) return true
        if (name.main.lastOrNull() in setOf("drink", "beverage") && "milk" !in form.name &&
            form.food.category != Category.BEVERAGE && form.food.category != Category.DAIRY
        ) return true
        val last = name.main.indexOfLast { word -> heads.any { word in it } }
        if (last < 0) return false
        val ofCategory = tags?.categoryWords.orEmpty()
        return name.main.drop(last + 1).any { word ->
            word !in form.vocabulary && word !in connectors && word !in generic && word !in ofCategory && (word in kinds || word in all.nameWords)
        }
    }

    private enum class Source { TYPED, SCANNED, SELECTED, SAVED }

    private class ProductName(val name: FoodName, val words: Set<String>, tags: CategoryTerms?, val all: FoodIndex, val fitted: Set<FoodEntry>?) {
        private val inName = name.main.toSet()
        private val last = name.main.lastOrNull()
        private val ofCategory = tags?.categoryWords.orEmpty()
        private val terms: List<Set<String>> = all.termsIn(inName).filterNot(name.text.reversed::contains)

        fun names(form: FoodEntry): Boolean = fitted?.contains(form) == true || form.terms.any { term ->
            val core = term - formVocabulary
            core.isNotEmpty() && inName.containsAll(core) && words.containsAll(term) && term !in name.text.reversed &&
                terms.none { longer ->
                    longer.size > core.size && longer.containsAll(core) && !form.vocabulary.containsAll(longer) &&
                        all.byName[form.name].orEmpty().none { longer in it.terms }
                }
        }

        fun namesOther(form: FoodEntry): Boolean {
            if (name.main.any { it in kinds && it !in form.vocabulary }) return true
            val noun = last?.takeIf { it !in form.vocabulary } ?: return false
            return noun in all.nameWords || terms.any { noun in it && !form.vocabulary.containsAll(it) }
        }

        fun isSure(form: FoodEntry): Boolean {
            val second = all.termsIn(name.added).any { !form.vocabulary.containsAll(it) }
            val known = last == null || last in form.vocabulary || last in knownWords || last in ofCategory ||
                last.any(Char::isDigit) || terms.any { last in it }
            return known && !second
        }
    }

    private val plainWords = setOf(
        "whole", "large", "medium", "small", "mini", "big", "jumbo", "extra", "xl", "xxl", "original", "classic", "traditional",
        "organic", "natural", "plain", "pure", "mild", "mature", "strong", "light", "family", "value",
    )

    private val knownWords: Set<String> by lazy {
        connectors + generic + cuts + pieces + units + formVocabulary + packageWords + shopWords + plainWords.mapTo(HashSet(), ::foodWord)
    }

    private fun identified(
        name: FoodName, tags: CategoryTerms?, all: FoodIndex, permitted: List<FoodEntry>, others: List<FoodEntry>,
        outside: Set<FoodEntry> = emptySet(), texts: List<TagText> = emptyList(), source: Source = Source.SAVED,
        checkActive: () -> Unit = {},
    ): FoodChoice {
        checkActive()
        if (name.text.words in name.text.reversed) return FoodChoice.None
        val terms = permitted.flatMapTo(LinkedHashSet()) { it.terms }.apply { removeAll(name.text.reversed) }
        val product = if (tags == null) FoodEvidence(name.text) else withTags(name.text, tags, texts, terms, permitted, all, checkActive) ?: return FoodChoice.None
        val words = product.words

        if (words.isEmpty() || formsConflict(name, product, tags) || (tags != null && wordsConflict(name.text, tags, terms))) return FoodChoice.None
        val heads = heads(words, terms)
        val forms = forms(words, terms, permitted) ?: return FoodChoice.None
        val longer = others.any { other ->
            other.terms.any { term -> words.containsAll(term) && heads.any { it.size < term.size && term.containsAll(it) } }
        }
        if (longer) return FoodChoice.None

        val main = name.main.toSet()
        val second = (product.completed || forms.any { it in outside }) && all.candidates(main).any { other ->
            other !in forms && other.terms.any { term -> main.containsAll(term) && forms.none { it.vocabulary.containsAll(term) } }
        }
        if (second) return FoodChoice.None

        val inWords = terms.filter(words::containsAll)
        fun isOtherKind(form: FoodEntry): Boolean = inWords.any { kind ->
            val owners = forms.filter { kind in it.terms && it.name == form.name }
            owners.isNotEmpty() && form !in owners && !form.vocabulary.containsAll(kind) &&
                form.terms.none { it.size < kind.size && kind.containsAll(it) } && owners.none { fits(kind, it, form) }
        }

        val (contradicted, open) = forms.partition { form ->
            form.contradicts(product.text, product.formWords, name.added, name.notForms, product.shown) || (source == Source.SCANNED && form.madeAtHome) ||
                isOtherKind(form)
        }

        val (wrongForm, inForm) = open.partition { form -> product.selectedForms.any(form::conflictsWith) }

        fun isAgainst(form: FoodEntry): Boolean {
            if (isOtherPreparation(product, tags, form) || namesOtherProduct(name, heads, tags, form, all)) return true

            if (!form.namesAlternative(words)) return true
            return namesSecondFood(name.text, product, form, forms, heads, all)
        }

        val (against, possible) = inForm.partition(::isAgainst)
        if (SHELF_STABLE in product.explicit && possible.none { it.describes(SHELF_STABLE) || SHELF_STABLE in it.required }) {
            return FoodChoice.None
        }
        val rivals = contradicted + wrongForm + against + others.filter { other -> heads.any(other.terms::contains) }
        val cutAway = against.filter { hasDifferentCut(product.words + tags?.wordsFor(it).orEmpty(), it) }
        val negatedForms = contradicted.filter { it.isNegatedBy(product.text) }

        fun isDifferent(found: List<FoodEntry>): Boolean = tags != null && name.text.words in all.terms &&
            found.none { form -> form.terms.any { it.containsAll(name.text.words) && words.containsAll(it) } }

        val byName = if (tags != null) ProductName(name, words, tags, all, forms(name.main.toSet(), terms, permitted)) else null
        val result = possible.singleOrNull { form ->
            checkActive()
            possible.all { it === form || selects(product, form, it) } &&
                negatedForms.all { other -> form.negated.any(product.text.negated::contains) || selects(product, form, other) } &&
                cutAway.all { other -> selects(product, form, other) } &&
                wrongForm.all { other -> selects(product, form, other) || product.selectedForms.any { other.conflictsWith(it) && form.describes(it) } } &&
                rivals.all { covers(product, form, it) }
        }

        fun isShown(form: FoodEntry): Boolean = source == Source.SELECTED || form.labelForms.containsAll(form.required - product.forms)
        if (result != null) {
            if (isDifferent(listOf(result))) return FoodChoice.None
            if (SHELF_STABLE in product.explicit && !result.describes(SHELF_STABLE) && SHELF_STABLE !in result.required) {
                return FoodChoice.None
            }

            val stated = source == Source.SELECTED || product.forms.containsAll(result.required)
            if (!stated && !(source == Source.SCANNED && isShown(result))) return FoodChoice.None
            if (byName != null) {
                if (!byName.names(result)) return if (byName.namesOther(result)) FoodChoice.None else FoodChoice.Forms(listOf(result.food))
                if (!byName.isSure(result)) return FoodChoice.Forms(listOf(result.food))
            }
            if (source == Source.TYPED && (name.added.isNotEmpty() || name.text.words !in result.terms)) return FoodChoice.None
            return if (stated && (tags != null || source != Source.SCANNED)) FoodChoice.One(result.food)
            else FoodChoice.Forms(listOf(result.food))
        }

        val equal = possible.filter { form ->
            possible.none { it !== form && selects(product, it, form) } && rivals.all { covers(product, form, it) } && isShown(form)
        }
        if (equal.size !in MIN_FORMS..MAX_FORMS || isDifferent(equal)) return FoodChoice.None

        if (byName != null && equal.none(byName::names) && equal.any(byName::namesOther)) return FoodChoice.None

        val apart = equal.any { form ->
            equal.any { other ->
                val own = describedWords(product, form, other).first
                val theirs = describedWords(product, other, form).first
                other !== form && own.any { it in form.description && it !in theirs } && theirs.any { it in other.description && it !in own }
            }
        }
        return if (apart) FoodChoice.None else FoodChoice.Forms(equal.sortedBy { it.position }.map { it.food })
    }

    private const val MIN_FORMS = 2
    const val MAX_FORMS = 4

    fun find(productName: String, tags: List<String>, foods: FoodTable, checkActive: () -> Unit = {}): FoodChoice {
        checkActive()
        if (productName.length > Names.MAX_FOOD_LENGTH || !ProductCategories.canRetain(tags) ||
            isPetProduct(productName) || ProductCategories.excluded(tags)
        ) return FoodChoice.None
        val words = foodTokens(productName)
        if (saysHomemade(words) || words.any { foodWord(it) in leftoverWords }) return FoodChoice.None
        val all = index(foods)
        val name = parseFoodName(productName, all, homeWords)
        if (tags.isEmpty()) {
            if (heads(name.text.words, all.termsIn(name.text.words).toSet() - name.text.reversed).none(name.main::containsAll)) return FoodChoice.None
            return identified(name, null, all, all.candidates(name.text.words), emptyList(), source = Source.SCANNED, checkActive = checkActive)
        }

        val inOtherPackage = formsIn(name.text.words).any { it in packageForms && it != CANNED }
        val evidence = CategoryTerms(
            ProductCategories.named(tags).map { (text, specific) ->
                checkActive()
                parseTerms(text) to specific
            }.filter { it.first.words.isNotEmpty() },
            ProductCategories.formWords(tags).filterNotTo(LinkedHashSet()) { inOtherPackage && it == CANNED },
            all,
        )
        checkActive()
        val filter = CategoryFilter(tags)
        val searchWords = name.text.words + evidence.specificWords + evidence.formWords
        val (inCategory, rest) = all.candidates(searchWords).partition(filter::permits)
        val texts = texts(evidence, all.terms)
        val outside = outside(texts, evidence, name.text, inCategory, rest, filter::permitsSpecificTag)
        if (inCategory.isEmpty() && outside.isEmpty()) return FoodChoice.None
        val (permitted, others) = rest.partition { it in outside }
        return identified(name, evidence, all, inCategory + permitted, others, outside, texts, Source.SCANNED, checkActive)
    }

    fun named(name: String, foods: FoodTable, checkActive: () -> Unit = {}): FoodChoice {
        checkActive()
        if (name.length > Names.MAX_FOOD_LENGTH || isPetProduct(name)) return FoodChoice.None
        val all = index(foods)
        val typed = parseFoodName(name, all)
        return identified(typed, null, all, all.candidates(typed.text.words), emptyList(), source = Source.TYPED, checkActive = checkActive)
    }

    fun stated(text: String, foods: FoodTable, checkActive: () -> Unit = {}): List<Food> {
        checkActive()
        if (text.length > Names.MAX_FOOD_LENGTH || isPetProduct(text)) return emptyList()
        val all = index(foods)
        val parsed = parseFoodName(text, all)
        if (parsed.added.isNotEmpty()) return emptyList()
        val split = parsed.text
        val words = split.words - connectors
        if (words.isEmpty() || split.words in split.reversed) return emptyList()
        return all.candidates(split.words).filter { entry ->
            checkActive()
            entry.vocabulary.containsAll(words) && entry.namesAlternative(words) && !entry.contradicts(split)
        }.map { it.food }
    }

    fun keeps(food: Food, name: String, foods: FoodTable, checkActive: () -> Unit = {}): Boolean {
        checkActive()
        if (name.length > Names.MAX_FOOD_LENGTH || isPetProduct(name)) return false
        val all = index(foods)
        val typed = parseFoodName(name, all)
        val words = typed.text.words
        if (words.isEmpty() || words in typed.text.reversed) return false
        val own = all.byId[food.id] ?: FoodEntry(food)
        if (!own.namesAlternative(words) || own.contradicts(typed.text, added = typed.added, notForms = typed.notForms)) return false
        if (typed.added.isEmpty() && own.terms.any { it == words && it !in typed.text.reversed }) return true
        if (all.termsIn(words).isNotEmpty()) {
            val match = identified(typed, null, all, all.candidates(words), emptyList(), source = Source.SELECTED, checkActive = checkActive)
            return match.food?.id == food.id || match.forms.any { it.id == food.id }
        }
        return typed.added.isEmpty() && own.subtitleWords.containsAll(words)
    }

    fun gives(food: Food, name: String, foods: FoodTable, checkActive: () -> Unit = {}): Boolean {
        checkActive()
        if (name.length > Names.MAX_FOOD_LENGTH || isPetProduct(name)) return false
        val all = index(foods)
        val typed = parseFoodName(name, all)
        return identified(typed, null, all, all.candidates(typed.text.words), emptyList(), checkActive = checkActive).food?.id == food.id
    }
}
