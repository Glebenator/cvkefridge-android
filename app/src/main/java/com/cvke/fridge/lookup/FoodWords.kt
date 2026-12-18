// Read the words, food forms and exclusions in names and labels.
package com.cvke.fridge.lookup

import java.text.Normalizer

private val petProduct = Regex("""(?i)\b(?:(?:pet|dog|cat|kitten|puppy|animal)[\s-]+(?:foods?|treats?|feed)|for\s+(?:dogs?|cats?|pets?))\b""")
internal fun isPetProduct(text: String): Boolean = petProduct.containsMatchIn(text)

private val notWord = Regex("[^\\p{L}\\p{N}]+")
private val clauseEnd = Regex("[();.]")
private val negations = setOf("no", "not", "without", "never", "sans", "ohne", "senza", "sin")
private const val REMOVED = "removed"
private const val FREE = "free"
private const val LESS = "less"
private const val MIN_LESS_LENGTH = 7
private val freeClaims = setOf("dairy", "meat", "lactose", "nitrite")
private val partPhrase = Regex("(?<![\\p{L}\\p{N}])(?:(bone)[\\s-]+in|(skin|shell|rind|head)[\\s-]+on)(?![\\p{L}\\p{N}])")
private val lessEnd = Regex("(?<=\\p{L})-less(?![\\p{L}\\p{N}])")
private const val ADDED = "added"
private const val FROM = "from"
private const val NEGATION_OF_ONE_WORD = "non"
private const val NEGATING_START = "un"
private const val MAX_PLAIN_UN = 4
private val affirmations = setOf("with", "but")
private val listWords = setOf("and", "or")
internal val connectors = setOf("a", "an", "and", "as", "etc", "for", "from", "in", "of", "on", "or", "such", "the", "to")
private const val MAX_PLAIN_END = 3
private const val MIN_IE_LENGTH = 5
private val endsBeforeEs = listOf("o", "ch", "sh", "ss", "x", "z")
private val singularEnds = listOf("ss", "us")
private val endsWithVes = listOf("eaves", "oaves", "lves")
private const val END_WITH_NIVES = "knives"
private const val MIN_ISED_LENGTH = 7
private val sameWords = mapOf(
    "flavour" to "flavor", "flavoured" to "flavor", "flavored" to "flavor", "pureed" to "puree", "soya" to "soy",
    "packet" to "pouch", "sachet" to "pouch",
)

private val translated: Map<String, String> = listOf(
    "fresh" to "frais fraiche frisch frische frischer frisches fresco fresca freschi fresche",
    "frozen" to "surgele surgelee congele congelee tiefgekuhlt tiefgefroren gefroren congelado congelada surgelato surgelata " +
        "surgelati congelato congelata bevroren mrozony mrozona mrozone",
    "smoked" to "fume fumee gerauchert geraucherte geraucherter gerauchertes ahumado ahumada affumicato affumicata affumicati " +
        "affumicate gerookt gerookte defumado defumada wedzony wedzona wedzone",
    "dried" to "seche sechee getrocknet getrocknete seco seca secco secca essiccato essiccata gedroogd gedroogde suszony suszona suszone",
    "cooked" to "cuit cuite gekocht gekochte gekochter cocido cocida cotto cotta gekookt gekookte cozido cozida gotowany gotowana gotowane",
    "grated" to "rape rapee gerieben geriebener geriebene rallado rallada grattugiato grattugiata geraspt geraspte ralado ralada",
    "sliced" to "tranche tranchee scheibe scheiben geschnitten geschnittene loncha loncheado fetta fette affettato affettata " +
        "gesneden fatia fatiado fatiada",
).flatMap { (english, words) -> words.split(' ').flatMap { listOf(it to english, singular(it) to english) } }.toMap()

internal const val FROZEN = "frozen"
internal const val CANNED = "canned"
private const val DRIED = "dried"
private const val SMOKED = "smoked"
internal const val COOKED = "cooked"
internal const val SHELF_STABLE = "shelf-stable"
internal const val POWDER = "powder"
internal const val CONCENTRATE = "concentrate"
private const val POUCH = "pouch"
private val formPhrases: Map<String, List<Set<String>>> = mapOf(
    FROZEN to listOf(setOf("frozen")),
    CANNED to listOf(setOf("canned"), setOf("tinned")),
    DRIED to listOf(setOf("dried"), setOf("dry")),
    SMOKED to listOf(setOf("smoked")),
    COOKED to listOf(setOf("cooked"), setOf("leftover"), setOf("boiled")),
    SHELF_STABLE to listOf(setOf("shelf", "stable"), setOf("uht"), setOf("long", "life")),
    "ultra-pasteurized" to listOf(setOf("ultra", "pasteurized"), setOf("ultrapasteurized")),
    POWDER to listOf(setOf("powder"), setOf("powdered")),
    CONCENTRATE to listOf(setOf("concentrate"), setOf("concentrated")),
    "instant" to listOf(setOf("instant")),
    POUCH to listOf(setOf(POUCH)),
)

internal val packageForms = setOf(CANNED, POUCH)
private val irregularRoots = mapOf("freez" to FROZEN, "froz" to FROZEN)
internal val formVocabulary: Set<String> by lazy {
    formPhrases.values.flatMapTo(HashSet()) { phrases -> phrases.flatten() } + freshWords + conflictingForms.keys
}

internal val exclusiveForms = setOf(FROZEN, CANNED, DRIED, SMOKED, COOKED)
internal val freshWords = setOf("fresh", "raw")
private val notCold = setOf(FROZEN, CANNED, DRIED, SHELF_STABLE, POWDER)
private val notRaw = setOf(CANNED, COOKED)
internal val conflictingForms = mapOf(
    "fresh" to notCold, "chilled" to notCold, "refrigerated" to notCold, "raw" to notRaw, "uncooked" to notRaw,
    "reconstituted" to setOf(POWDER, DRIED, CONCENTRATE),
)

private val readyToEat = setOf("ready", "eat")
private const val GARDEN = "garden"
internal val liquids = setOf("brine", "water", "oil", "juice", "syrup", "vinegar")
internal val leftoverWords = setOf("leftover", "reste", "resto", "sobra", "avanzo", "avanzi", "kliekje", "resztki")
internal val stateWords = setOf(
    "opened", "open", "thawed", "defrosted", "previously", "ouvert", "ouverte", "geoffnet", "abierto", "abierta", "aperto",
    "aperta", "decongele", "decongelee", "aufgetaut", "descongelado", "descongelada", "scongelato", "scongelata",
) + leftoverWords

internal val explicitForms = setOf(FROZEN, COOKED)
internal val requiredForms = exclusiveForms + setOf(SHELF_STABLE, "ultra-pasteurized")
internal val homeWords = setOf("homemade", "home", "leftover")
internal const val HOMEMADE = "homemade"
private val homemadeWords = setOf(HOMEMADE, "maison", "hazi")
private val homemadeStarts = listOf(
    "hausgemacht", "selbstgemacht", "huisgemaakt", "zelfgemaakt", "thuisgemaakt", "casero", "casera", "casaling", "caseiro",
    "caseira", "domow", "domac", "hemgjord", "hemlagad", "hemmagjord", "hembakad", "hjemmelav", "hjemmelag", "kotiteko", "σπιτικ",
)

private val homemadePhrases = listOf(listOf("home", "made"), listOf("en", "casa"), listOf("in", "casa"), listOf("em", "casa"))
internal val shopWords = setOf("bakery", "commercial", "deli", "prepared")
internal val packageWords = shopWords + setOf("commercially", "packaged", "store", "bought")
private val additionStart = Regex("(?<![\\p{L}\\p{N}])(?:with|mit|avec|con)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
private val marks = Regex("\\p{M}+")

private fun expanded(normalized: String): String {
    var words = normalized
    if ("bone" in words || "skin" in words || "shell" in words || "rind" in words || "head" in words) {
        words = words.replace(partPhrase) { match -> (match.groupValues[1] + match.groupValues[2]).let { "$it ${it}on" } }
    }
    return if ("-less" in words) words.replace(lessEnd, LESS) else words
}

private fun splitWords(text: String): List<String> = when {
    text.isEmpty() -> emptyList()
    text.all(Char::isLetterOrDigit) -> listOf(text)
    else -> text.split(notWord).filter { it.isNotEmpty() }
}

internal fun foodTokens(text: String): List<String> = splitWords(expanded(withoutAccents(text.lowercase())))

internal class FoodLabel(val text: String, val words: List<String> = splitWords(withoutAccents(text).lowercase())) {
    val stems = words.map(::foodWord)
    val plain = words.joinToString(" ")
}

private typealias Clause = List<List<String>>

private fun clauses(normalized: String): List<Clause> {
    val sections = if (normalized.any { it in "();." }) normalized.split(clauseEnd) else listOf(normalized)
    return sections.map { section ->
        if (',' in section) section.split(',').map(::splitWords) else listOf(splitWords(section))
    }
}

private fun List<Clause>.tokens(): List<String> =
    if (size == 1 && first().size == 1) first().first() else flatMap { it.flatten() }

internal class FoodText(text: String) {
    private val normalized = withoutAccents(text.lowercase())
    private val expanded = expanded(normalized)
    private val clauses = clauses(expanded)
    val tokens = clauses.tokens()
    val terms = parseTerms(clauses)
    val label = FoodLabel(text, if (normalized == expanded) tokens else splitWords(normalized))

    fun followedBy(other: FoodText): FoodTerms {
        if (other.tokens.isEmpty()) return terms
        val joined = clauses.last() + other.clauses.first()
        return parseTerms(clauses.dropLast(1) + listOf(joined) + other.clauses.drop(1))
    }
}

internal const val IN = "in"

internal class FoodName(val text: FoodTerms, val main: List<String>, val within: List<String>, val added: Set<String>, val notForms: Set<String>)

internal fun isPlural(raw: String): Boolean =
    raw.length > MAX_PLAIN_END && raw.endsWith('s') && singularEnds.none(raw::endsWith)

private fun inOrder(spelling: List<String>, order: List<String>): Boolean {
    val noun = order.lastIndexOf(spelling.last())
    return spelling.dropLast(1).all { order.indexOf(it) < noun }
}

internal fun parseFoodName(productName: String, foods: FoodIndex, ignored: Set<String> = emptySet()): FoodName {
    val joined = foods.joinCompound(productName)
    val cut = additionStart.findAll(joined).firstOrNull { foodTokens(joined.take(it.range.first)).isNotEmpty() }
    val mainText = if (cut == null) joined else joined.take(cut.range.first)
    val parsed = clauses(expanded(withoutAccents(mainText.lowercase())))
    val first = parseTerms(parsed)
    val second = cut?.let { parseTerms(joined.drop(it.range.last + 1)) }
    val against = second?.negated.orEmpty()
    val neutral = first.neutral + against.intersect(first.words)
    val kept = first.words - neutral - ignored
    val raw = parsed.tokens()
    val order = raw.map(::foodWord)
    val at = raw.indexOf(IN).takeIf { it > 0 } ?: raw.size
    val main = order.take(at).filter { it in kept }
    val within = order.drop(at + 1).filter { it in kept }
    val reversed = foods.termsIn(kept).filterTo(HashSet()) { term ->
        foods.spellings[term]?.none { inOrder(it, order) } == true
    }

    val modifiers = raw.take(at).dropLast(1).filterNot(::isPlural).mapTo(HashSet(), ::foodWord)
    val text = FoodTerms(kept, first.negated + against - neutral, neutral, reversed, modifiers)
    val notDried = (kept.containsAll(readyToEat) || within.any(liquids::contains) || GARDEN in kept) && DRIED !in formsIn(kept)
    return FoodName(text, main, within, second?.words.orEmpty() - first.words - connectors, if (notDried) setOf(DRIED) else emptySet())
}

internal fun singular(word: String): String {
    if (word.endsWith(END_WITH_NIVES)) return word.dropLast(3) + "fe"
    if (endsWithVes.any(word::endsWith)) return word.dropLast(3) + "f"
    val one = if (word.length > MAX_PLAIN_END && word.endsWith('s') && singularEnds.none(word::endsWith)) word.dropLast(1) else word
    return when {
        one.length >= MIN_IE_LENGTH && one.endsWith("ie") -> one.dropLast(2) + "y"
        one.length > MAX_PLAIN_END && one.endsWith('e') && endsBeforeEs.any(one.dropLast(1)::endsWith) -> one.dropLast(1)
        else -> one
    }
}

internal fun withoutAccents(text: String): String =
    if (text.all { it.code < FIRST_NOT_ASCII }) text else Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "")

private const val FIRST_NOT_ASCII = 128

internal fun foodWord(text: String): String {
    val spelled = if (text.length >= MIN_ISED_LENGTH && text.endsWith("ised")) text.dropLast(4) + "ized" else text
    val stemmed = singular(spelled)
    return sameWords[stemmed] ?: translated[spelled] ?: translated[stemmed] ?: stemmed
}

private const val MAX_PLAIN_ED = 4
private const val VOWELS = "aeiouy"
private const val MAX_PLAIN_ING = 5

internal fun wordRoot(word: String): String {
    val ending = when {
        word.length > MAX_PLAIN_ING && word.endsWith("ing") -> 3
        word.length > MAX_PLAIN_ED && word.endsWith("ed") -> 2
        else -> 0
    }
    val cut = word.dropLast(ending)

    if (ending == 0 || cut.none { it in VOWELS }) return if (word.length > MAX_PLAIN_END && word.endsWith('e')) word.dropLast(1) else word
    return when {
        cut.length > 2 && cut[cut.length - 1] == cut[cut.length - 2] -> cut.dropLast(1)
        cut.endsWith('i') -> cut.dropLast(1) + "y"
        else -> cut
    }
}

internal fun formsIn(words: Set<String>): Set<String> =
    if (words.isEmpty()) emptySet() else formPhrases.filterValues { phrases -> phrases.any(words::containsAll) }.keys

internal fun formsNegatedBy(words: Set<String>): Set<String> {
    if (words.isEmpty()) return emptySet()
    val roots = words.mapTo(HashSet(), ::wordRoot)
    val ofVerbs = formPhrases.filterValues { phrases -> phrases.any { it.size == 1 && wordRoot(it.first()) in roots } }.keys
    return formsIn(words) + ofVerbs + roots.mapNotNull(irregularRoots::get)
}

internal class FoodTerms(
    val words: Set<String>, val negated: Set<String>, val neutral: Set<String>,
    val reversed: Set<Set<String>> = emptySet(), val modifiers: Set<String> = emptySet(),
) {
    operator fun plus(other: FoodTerms): FoodTerms {
        val plain = words + other.words
        val against = negated + other.negated
        val nothing = neutral + other.neutral + plain.intersect(against)
        return FoodTerms(plain - nothing, against - nothing, nothing, reversed + other.reversed, modifiers + other.modifiers)
    }
}

private fun removes(word: String, before: String): Boolean = word == REMOVED || (word == FREE && before !in freeClaims)

internal fun parseTerms(text: String): FoodTerms = parseTerms(clauses(expanded(withoutAccents(text.lowercase()))))

private fun parseTerms(clauses: List<Clause>): FoodTerms {
    val plain = LinkedHashSet<String>()
    val negated = LinkedHashSet<String>()
    clauses.forEach { parts ->
        val lastList = parts.indexOfLast { it.any(listWords::contains) }
        var negating = false
        parts.forEachIndexed { index, part ->
            var negatingOne = false
            var remaining = -1
            var before: String? = null
            part.forEachIndexed { at, word ->
                val previous = before
                before = null
                when {
                    word == FREE && part.getOrNull(at + 1) == FROM -> negating = true
                    word in negations -> {
                        negating = true
                        remaining = -1
                    }
                    word == NEGATION_OF_ONE_WORD -> negatingOne = true
                    word in affirmations -> negating = false

                    negating && word == FROM && remaining < 0 -> remaining = 1
                    negating || negatingOne -> {
                        negated += foodWord(word)
                        negatingOne = false

                        if (negating) {
                            val first = part.getOrNull(at - 1)?.let { it in negations } == true
                            remaining = when {
                                word == ADDED && first -> 1
                                word == ADDED -> 0
                                remaining > 0 -> remaining - 1
                                else -> remaining
                            }
                            if (remaining == 0) negating = false
                        }
                    }

                    previous != null && removes(word, previous) && part.getOrNull(at + 1) != "range" -> {
                        plain -= previous
                        negated += previous
                    }
                    word == FREE && previous !in freeClaims &&
                        part.getOrNull(at + 1) != "range" -> Unit
                    else -> {
                        val one = foodWord(word)
                        plain.add(one)
                        before = one
                        if (word.length > MAX_PLAIN_UN && word.startsWith(NEGATING_START)) negated += foodWord(word.drop(NEGATING_START.length))

                        if (word.length >= MIN_LESS_LENGTH && word.endsWith(LESS)) negated += foodWord(word.dropLast(LESS.length))
                    }
                }
            }
            if (index >= lastList) negating = false
        }
    }
    val neutral = plain.intersect(negated)
    return FoodTerms(plain - neutral, negated - neutral - connectors, neutral)
}

internal fun saysHomemade(words: List<String>): Boolean {
    return words.indices.any { index ->
        val word = words[index]
        word in homemadeWords || homemadeStarts.any(word::startsWith) ||
            homemadePhrases.any { phrase -> words.subList(index, minOf(words.size, index + phrase.size)) == phrase }
    }
}
