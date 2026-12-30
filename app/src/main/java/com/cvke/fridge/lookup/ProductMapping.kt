package com.cvke.fridge.lookup

import com.cvke.fridge.core.AfterDateClass
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.LaterDateOffer
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.Names
import java.math.BigDecimal
import java.text.Normalizer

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
 * - other comes first, for baby food and dietary supplements. The table has no category for them (ADR 0017: the
 *   foods of baby food are "other"). With no rule for them, the tag for an ingredient gave the category and the
 *   food: a baby food with "en:apples" is not the fresh apples.
 * - canned comes next: canned tuna is canned, not meat, and canned soup is canned, not a meal.
 * - meals comes before dairy and meat: a pizza with cheese is a meal.
 * - bakery comes before snacks: the taxonomy puts biscuits, cakes, and pastries under the sweet snacks.
 * - snacks comes before baking: chocolate for cooking is a snack, as the food "Chocolate".
 * - baking comes before condiment: salt and spices are under the condiments. It uses the oils and the animal fats,
 *   not all fats, because some spreads have the tag of the fats.
 * - condiment comes before grains: peanut butter is a spread and also a legume product.
 *
 * The category of each food of the table agrees with these rules, because [FoodMatch] looks first at the foods of
 * the category of the product. There are two exceptions: a milk substitute ([permits]), and a food that a specific
 * tag names ([permitsOutside]).
 *
 * Two tags are not in ADR 0017. "en:baby-foods" and "en:dietary-supplements" are roots of the taxonomy (checked on 19
 * November 2026), and the table has no category for these products.
 */
object ProductCategories {
    /**
     * The roots of the taxonomy that the table has no category for. Their products get the category other, and only
     * the foods of that category that are for such a product ([permits]).
     */
    private val roots = setOf("en:baby-foods", "en:dietary-supplements")

    private val rules: List<Pair<Category, Set<String>>> = listOf(
        Category.OTHER to roots,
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

    /**
     * The tags for products that are not food. Open Food Facts has such products by mistake. They get no category
     * and no food.
     */
    private val notFood = setOf("en:non-food-products")

    /** True when a tag says that the product is not food ([notFood]). */
    fun isNotFood(tags: List<String>): Boolean = tags.any { it.lowercase() in notFood }

    /** The category of the tags, or null when no rule matches, or the product is not food. Case has no effect. */
    fun of(tags: List<String>): Category? {
        if (isNotFood(tags)) return null
        val all = tags.mapTo(HashSet()) { it.lowercase() }
        return rules.firstOrNull { (_, ruleTags) -> ruleTags.any { it in all } }?.first
    }

    /**
     * A tag for products that are in place of a food. The products are not that food, and the table can have their
     * foods in the category of that food.
     *
     * @property category A second category where the foods of a product with the [tag] can be.
     * @property notNamed The name of the food that the product is not, in lower case.
     */
    private class Substitute(val tag: String, val category: Category, val notNamed: String)

    /**
     * A milk substitute, for example an oat drink or an almond milk, is a beverage by its tags. The table has the soy,
     * almond, rice, and coconut milk in the category dairy, so the foods of dairy are permitted also. This stays
     * correct when a later table has them in the category beverage. A food with the name "Milk" is not permitted: a
     * milk substitute is not milk. Thus the words of the product must give the plant ("Almond milk", "soya milk").
     */
    private val substitutes = listOf(Substitute("en:milk-substitutes", Category.DAIRY, "milk"))

    /**
     * The words of a tag for products that are in place of a food: "en:meat-substitutes", "en:meat-analogues",
     * "en:cheese-substitutes", "en:egg-substitutes". The other words of the tag name the food that the product is not.
     */
    private val inPlaceWords = setOf("substitute", "analogue", "analog", "alternative", "imitation", "replacer", "replacement")

    /** The words of a food that is itself in place of a food, with [inPlaceWords]: "Vegan Cheddar Cheese". */
    private val inPlaceKinds = setOf("plant", "vegan", "vegetarian")

    /** The words of a tag for products in place of a food that do not name that food: "en:plant-based-meat-substitutes". */
    private val inPlaceGlue = inPlaceKinds + setOf("based", "and", "or", "of", "for")

    /** The words of the tags of the rules of each category: "meat", "poultry", "fish", and "seafood" for the meat. */
    private val categoryWords: Map<Category, Set<String>> by lazy {
        rules.associate { (category, ruleTags) ->
            category to ruleTags.flatMapTo(HashSet()) { tag -> FoodMatch.words(tag.removePrefix(TAXONOMY)).map(FoodMatch::stem) }
        }
    }

    /**
     * The foods that a product with the [tags] is in place of, each as the words of its name: "meat" for
     * "en:meat-substitutes". They are the words of each tag with a word of [inPlaceWords], without that word.
     */
    private fun replaced(tags: List<String>): List<Set<String>> = tags
        .map { it.lowercase() }
        .filter { it.startsWith(TAXONOMY) }
        .map { tag -> FoodMatch.words(tag.removePrefix(TAXONOMY)).mapTo(HashSet(), FoodMatch::stem) }
        .filter { words -> words.any(inPlaceWords::contains) }
        .map { it - inPlaceWords - inPlaceGlue }
        .filter { it.isNotEmpty() }

    /**
     * Tells if a food can be the food of a product with the [tags], or null when the tags give no category. The
     * permitted foods are the foods of the category of the tags ([of]), and for a substitute ([substitutes]) also
     * the foods of its second category, but not the food that the product is not.
     *
     * A product with the tag of a root ([roots]) has the category other, but the category other has foods of other
     * kinds also (the tofu). Such a product gets only a food that has a word of the tag of the root in its name, its
     * subtitle, its aliases, or its keywords: "Baby food, strained fruit" for "en:baby-foods". Thus a tag for an
     * ingredient gives no food there: a dietary supplement with "en:tofu" is not the tofu.
     */
    fun permits(tags: List<String>): ((Food) -> Boolean)? {
        val category = of(tags) ?: return null
        val found = substitutes(tags)
        val isNot = isNot(tags)
        val all = tags.mapTo(HashSet()) { it.lowercase() }
        val ofRoots = roots.filter { it in all }
            .flatMapTo(HashSet()) { root -> FoodMatch.words(root.removePrefix(TAXONOMY)).map(FoodMatch::stem) }
        fun isForRoot(food: Food) = (listOf(food.name, food.subtitle.orEmpty()) + food.aliases + food.keywords)
            .any { text -> FoodMatch.words(text).any { FoodMatch.stem(it) in ofRoots } }
        return { food ->
            !isNot(food) && (food.category == category || found.any { it.category == food.category }) &&
                (ofRoots.isEmpty() || isForRoot(food))
        }
    }

    private fun substitutes(tags: List<String>): List<Substitute> {
        val all = tags.mapTo(HashSet()) { it.lowercase() }
        return substitutes.filter { it.tag in all }
    }

    /**
     * Tells if a food is the food that a product with the [tags] is in place of: "Milk" for a milk substitute. A tag
     * with a word of [inPlaceWords] gives the food by its other words ([replaced]). The product is then not:
     * - a food with these words as its name: "Milk" for "en:milk-substitutes", "Cheese" for "en:cheese-substitutes";
     * - a food of the category that these words name ([categoryWords]): each food of the meat for
     *   "en:meat-substitutes", so "Hot dogs" is not the food of a product with that tag. This does not apply to a
     *   second category that a substitute permits ([substitutes]: the dairy for a milk substitute), and not to a
     *   food that is itself in place of a food ("Egg substitutes, liquid", "Vegan Cheddar Cheese").
     */
    private fun isNot(tags: List<String>): (Food) -> Boolean {
        val found = substitutes(tags)
        val replaced = replaced(tags)
        if (replaced.isEmpty()) return { food -> found.any { FoodMatch.words(food.name) == listOf(it.notNamed) } }
        return { food ->
            val name = FoodMatch.words(food.name).mapTo(HashSet(), FoodMatch::stem)
            val itself = (FoodMatch.words(food.name) + FoodMatch.words(food.subtitle.orEmpty()))
                .any { word -> FoodMatch.stem(word).let { it in inPlaceWords || it in inPlaceKinds } }
            found.any { FoodMatch.words(food.name) == listOf(it.notNamed) } ||
                replaced.any { words ->
                    name == words ||
                        (!itself && found.none { it.category == food.category } && categoryWords[food.category].orEmpty().containsAll(words))
                }
        }
    }

    /**
     * Tells if a specific tag can give a food that is not in the category of the [tags] (step 1 of the rule of
     * [FoodMatch]). A specific tag that names a food says more about the product than a broad tag, so the category
     * does not hide the food. The conditions:
     * - The tags give no category, or a category of products that the person can check after their date (rule 9.1
     *   of the shared specification: the class "check", for example the grains and the condiments). A category of
     *   the class "strict" gives no food of a different category. These are the ready meals, the baby food, and the
     *   dietary supplements, where such a tag is for an ingredient: a meal with a tag for rice is not the dry rice,
     *   and a meal with a tag for tofu is not the tofu. They are also the meat, the dairy, and the produce: a
     *   different food there can keep for longer than the product.
     * - The food is not the food that the product is in place of ([substitutes]).
     *
     * A product that is not food gets no food.
     */
    fun permitsOutside(tags: List<String>): (Food) -> Boolean {
        if (isNotFood(tags)) return { false }
        val strict = of(tags)?.let { category ->
            val product = Product(id = "", name = "", category = category, unit = null, barcode = null, foodId = null)
            LaterDateOffer.afterDateClass(product, FoodTable(emptyList())) == AfterDateClass.STRICT
        } ?: false
        if (strict) return { false }
        val isNot = isNot(tags)
        return { food -> !isNot(food) }
    }

    /** The tags of the rules. Such a tag is a broad tag: it gives the category, and it gives no words to [FoodMatch]. */
    private val broad: Set<String> = rules.flatMapTo(HashSet()) { it.second }

    /**
     * The tags that state the form of each product that has them, with the word for the form. The taxonomy has one
     * such tag for the canned products and one for the frozen products.
     */
    private val formTags = mapOf("en:canned-foods" to "canned", "en:frozen-foods" to "frozen")

    /**
     * The specific tags, as text with spaces: "en:whole-milks" gives "whole milks". They are the tags of the English
     * taxonomy that are not a tag of the rules and not a form tag. Their order has no effect on the food
     * ([FoodMatch]). A tag of a different language is a text that the taxonomy does not know, and it gives nothing.
     */
    fun specific(tags: List<String>): List<String> = named(tags).filter { it.second }.map { it.first }

    /**
     * The tags of the English taxonomy that are not a form tag, as text with spaces. The second value is true for a
     * specific tag ([specific]), and false for a tag of the rules.
     */
    fun named(tags: List<String>): List<Pair<String, Boolean>> = tags
        .map { it.lowercase() }
        .filter { it.startsWith(TAXONOMY) && it !in formTags }
        .distinct()
        .map { it.removePrefix(TAXONOMY).replace('-', ' ') to (it !in broad) }

    /** The words for the form that the form tags of the product state: "canned" or "frozen". */
    fun formWords(tags: List<String>): Set<String> = tags.mapNotNullTo(LinkedHashSet()) { formTags[it.lowercase()] }

    /** The start of each tag of the English taxonomy. */
    private const val TAXONOMY = "en:"
}

/**
 * What the words of a scanned product or of a typed name give ([FoodMatch]). The three results are different types,
 * so that a list of forms is never used as a food: only [One] has a food.
 */
sealed interface FoodChoice {
    /** The words identify this food. */
    data class One(override val food: Food) : FoodChoice

    /**
     * The foods that the person selects from. The app gives no food by itself: the person selects one of the foods,
     * or none. The foods are in the order of the table. The words fit each of the foods equally, and they select
     * none of them: the list then has 2 to [FoodMatch.MAX_FORMS] foods. The list has 1 food only for a scanned
     * product, in these cases: the product has no tags (step 14 of the rule of [FoodMatch]); the words identify the
     * food, and they do not state a form that the food requires and that its label shows (step 15); the tags
     * identify the food, and the name does not identify it, or does not give it with no doubt (step 16).
     */
    data class Forms(val foods: List<Food>) : FoodChoice

    /** The words give no food. */
    data object None : FoodChoice

    /** The food that the words identify, or null. A list of forms is not a food. */
    val food: Food? get() = null

    /** The foods that the person can select from, or an empty list. */
    val forms: List<Food> get() = (this as? Forms)?.foods.orEmpty()
}

/**
 * Finds the food of the table of foods that the words of a product identify, for the expiry estimate. The words must
 * identify the food and its form. The result is never a food that the product only can be: no food is better than a
 * wrong food, because a wrong food can give an estimate that is too long. When the words fit several forms of a food
 * equally, the result is the list of these forms, and the person selects one (step 13). A match thus has three
 * results ([FoodChoice]): one food, a list of forms, or nothing.
 *
 * The name identifies the food, and the tags only refine (step 16). A scanned product gets a food by itself only
 * when its name names the food. The tags select the form among the foods that the name fits, they are against a
 * food, and they remove a food. They do not give a food that the name does not name.
 *
 * Words. A word is a sequence of letters and digits, in lower case, with no accents ("purée" is "puree"). The singular
 * and the plural of a word are the same word ([stem]): "Eggs" and "egg", "potatoes" and "potato", "berries" and
 * "berry". Two spellings of a word are the same word also ([sameWords]): "flavour" and "flavor", "pasteurised" and
 * "pasteurized", "puréed" and "purée". A word of a different language for a form or a preparation is its English
 * word ([translated]): "fumé" and "geräuchert" are "smoked", "râpé" is "grated", and "Scheiben" is "sliced". This
 * is the same for each text: a product name, a tag, a name, an alias, a subtitle, and a keyword.
 *
 * The words after "with" in a product name ([nameOf]) give the things that the food has with it. They are not
 * words of the name: they are not a part of a term, and they state and select no form ("Milk with oat powder" is
 * not the powdered milk). They stay words against a food that negates them ("Pasta with eggs"), and against a food
 * that is not frozen or cooked when they state that form ("Rice with frozen vegetables" is not the dry rice).
 *
 * The order of the words. In an English name the last word is the noun. A term of two or more words is in a product
 * name only when the name has the noun of the term after its other words ([inOrder]): "milk chocolate" is not in
 * "Chocolate Milk". A word that the name has in the singular before its last word describes the noun. It is not a
 * thing that a food names in the plural only: "White" in "White Eggs" is not the "whites" of "Eggs, raw whites,
 * yolks" ([Entry.described]). "bone-in" and "skin-on" are one phrase ([partPhrase]).
 *
 * Negated words. Each text can negate words. They are not words of the text:
 * - the words after "no", "not", "never", or "without" ([negations] has the word for "without" in more languages).
 *   They stop at a bracket, a semicolon, a full stop, the word "with" or "but", and the end of the text. They stop at
 *   a comma also, but not in a list, which has "and" or "or" after the comma: "without meat, fish, poultry, or egg"
 *   negates four words, and "without sauce, made with eggs" negates one. A claim has only its own words: "no sugar
 *   added" ends with "added", "no added sugar" has one word after "added", and "not from concentrate" has one word
 *   after "from". Thus "No Sugar Added Apple Juice" does not negate the apple juice;
 * - the word after "non" ("non-vacuum");
 * - the word in a word of more than 4 characters that starts with "un": "unpasteurized" negates "pasteurized". The
 *   word with "un" stays a word of the text;
 * - the word before "removed" ("shell removed"), the word for a part before "free" ("bone free", [parts]), and the
 *   word in a word of 7 or more characters that ends with "less" ("boneless", "shell-less"). The word with "less"
 *   stays a word of the text.
 *
 * "no", "not", "without", "non", "with", and "but" are not words of a text. A word that a text has and also negates
 * says nothing ("shell or no shell"): it is not a word of the text and not a negated word. A negated word is
 * compared with the endings of a verb removed ([root]): "without shredding" is against a food that is "shredded",
 * and "without freezing" is against a food that is "frozen" ([formsNegatedBy]).
 *
 * Terms. A term of a food is the set of the words of its name, or of one of its aliases. A term is in a set of words
 * when each of its words is one of them.
 *
 * Description. The negated words of a food are those of its subtitle, and those of its keywords that are not words of
 * its subtitle. The description of a food is the words of its subtitle and its keywords that are not glue words
 * ("and", "in", "or") and not negated words of the food. The words that a food has are the words of its terms and of
 * its description.
 *
 * Forms. A form is a state of a food that changes how long it keeps ([formPhrases]): frozen, canned ("canned",
 * "tinned"), dried ("dried", "dry"), smoked, cooked, shelf-stable ("shelf-stable", "UHT", "long life"),
 * ultra-pasteurized, powder, concentrate, instant, and in a pouch ("pouch", "packet", "sachet"). The words of one
 * form are one vocabulary for the stated and for the negated words: "not dried" is against a food that is "dry",
 * and "not tinned" against a canned food. A can and a pouch are two packages ([packages]): a product in one of them
 * is not a food in the other, a package in the name comes before the broad tag "en:canned-foods", and a name that
 * states the two gives nothing.
 * - A product states a form with a word of its name, with a word of a specific tag ("en:dry-pastas",
 *   "en:uht-milks"), or with a form tag ("en:frozen-foods"). A canned product is shelf-stable also.
 * - A food requires the forms that its name or its subtitle states ("Pizza, frozen", "Lentils, dried", "Milk,
 *   shelf-stable"). A word that is negated ("not cooked"), one of two words with "or" between them ("bottled or
 *   canned"), and a word after "such as" (an example) state nothing. A food of the after-date class "strict" with
 *   days for the pantry only requires the form shelf-stable ("Bacon, fully cooked", 180 days in the pantry).
 *
 * The rule for a product name, its tags, and the permitted foods ([find]):
 * 1. The permitted foods are the foods of the category of the tags ([ProductCategories.permits] has one more rule,
 *    for a milk substitute), and the foods that a specific tag gives although they are in a different category.
 *    The category is there because a broad word of a different aisle must not select a food: "milk" in "Milk
 *    Chocolate" is not the food "Milk". A specific tag that is clear for a food (step 2) is itself the evidence of
 *    what the product is, so the category does not hide that food: "en:tofu" gives "Tofu" (category other) to a
 *    product with no category, and "en:margarines" gives "Margarine" (dairy) to a product with the tags of a spread.
 *    The conditions ([outside]):
 *    - The tags permit a food of a different category ([ProductCategories.permitsOutside]). A ready meal, a baby
 *      food, and a dietary supplement get no such food: there the tag is for an ingredient ("en:tofu" for a meal
 *      with tofu, "en:fresh-pastas" for a lasagne).
 *    - No food of the category has a term in the tag. If one has, the tag is about the foods of the category.
 *    - The tag gives all the foods that it is clear for, or none of them. It gives none when one of them is not in
 *      the form of the product (step 5: "en:mangoes" with "en:canned-foods" is not the fresh mango, and "en:fries"
 *      with no "en:frozen-foods" is not the frozen fries), or has a subtitle, and the name has no term of the food
 *      and states no word of the subtitle ("en:dips" for "Taramasalata" is not "Dips, sour cream based"). A word
 *      that is true for each product with a barcode ("commercial", "packaged") does not count.
 *    With no tags, and with tags that give no category and no such food, there is no food. A scanned product is not
 *    a food that a person makes at home: such a food is not the result (step 5). A home word in the product name
     *    ("Home Chips") is not a word of the product. A product name that says "homemade" or "home made", or the word
 *    for it in a different language ("Mayonnaise maison"), gets no food: the product is then not the commercial
 *    food of the table, and a product with a barcode is not the homemade one.
 *    The order of the tags has no effect on the result. Open Food Facts gives the tags from general to specific,
 *    but the data of a product does not always have that order.
 * 2. The words of the product are the words of its name, and the words of the tags that are about its food. The tags
 *    are a fixed English vocabulary, so they give the food when the name is a brand or is in a different language:
 *    "Lait Demi-Écrémé UHT" with "en:uht-milks" has the words "uht" and "milk". A tag is a text as a name is, with
 *    its negated words ("en:non-alcoholic-beers").
 *    - Only a specific tag gives words ([ProductCategories.specific]). A tag that gives the category ("en:dairies",
 *      "en:meats") is broad: it gives no words. A specific tag gives words only when a term of a permitted food is
 *      in it ("en:uht-milks" has "milk"). Thus "en:plant-based-foods" gives nothing, and a word of a tag selects a
 *      form only if the tag names the food.
 *    - A tag is clear when one permitted food has a term in it and has each of its words ("en:uht-milks",
 *      "en:breakfast-cereals"). The term is complete: one general word of a longer name is not sufficient. A tag
 *      with a word that the food does not have is for a kind of the food that the table does not know:
 *      "en:apple-compotes" is not the food "Apples". Such a tag does not give the food.
 *    - A tag is one level up from a food when the description of the food has the head terms of the tag (step 3:
 *      "en:butters" for "Ghee", which has the keyword "clarified butter"), when each food that the tag is clear for
 *      has a term of the food in its words ("en:fatty-fishes" for a tuna: "Fatty fish" has the word "tuna"), and
 *      when the tag has a word for a group of products ("and", "products", "foods": "en:chips-and-fries",
 *      "en:fermented-milk-products"). The app does not have the taxonomy, so the table says which food is a kind
 *      of a second food.
 *    - When the name has a term of a permitted food, the name gives the food. A clear tag is about that food when
 *      the name and the tag together are clear (step 4): "en:lactose-free-milks" for "Semi-Skimmed Milk Drink", and
 *      "en:frozen-peas" for "Garden Peas", which then has the longer term "frozen peas". When no clear tag is
 *      about the food of the name, and one clear tag is not one level up, the name and the tags conflict, and
 *      there is no food: "Raisin blanc" (white grapes in French) with "en:grapes" is not the dried fruit with the
 *      alias "raisins", and "Dried Mango" with "en:dried-fruits" is not the fresh mango. If one clear tag is about
 *      the food, the name and that tag agree, and the tags for other foods are ignored: the name decides between
 *      them ("en:creams" for "Crème Fraîche" with "en:cremes-fraiches", and "en:herbs" for "Fresh Basil" with
 *      "en:basil").
 *    - When the name has no term of a permitted food, the clear tags give the food. Each clear tag must be about
 *      one food, or be one level up from it: "en:uht-milks" and "en:semi-skimmed-milks" together are the same
 *      words as "UHT Semi-Skimmed Milk". Two clear tags for two foods give no food ("en:sausages" and
 *      "en:hot-dogs" for a name in German), in each order of the tags.
 *    - A specific tag that is clear for a food that is not permitted, and that is not one level up, is a tag for a
 *      different food. When the name and one clear tag do not agree on a food, there is no food: "en:butters" and
 *      "en:tofu" with the tags of a dairy for a name with no term, and "Tuna Steaks" with "en:tunas", where
 *      "steaks" is an alias of the beef. A tag for a food that the product cannot be in its form is not such a
 *      tag: "en:mangoes" names the fresh mango, and a product with "en:canned-foods" is not that food.
 *    - A tag that is not clear gives its words only when the head terms (step 3) stay the same with them. Its
 *      words can describe a form or be against the result (steps 10 and 11), but they do not change the food. When
 *      the name has no term, and such a tag changes the head terms, the tag names a different food, and there is
 *      no food: "en:oat-flakes" with "en:breakfast-cereals" is not the cereal that is ready to eat. A tag for a
 *      group of products ("en:fermented-milk-products" for a yogurt) names no food.
 *    - A form tag states the form of each product that has it ([ProductCategories.formWords]: "canned", "frozen").
 *      Its word is a word for the description of a form (step 6). It is a word for a term only together with one
 *      specific tag, when the two are all the words of a term: "canned" and "en:tomatoes" are the alias "canned
 *      tomatoes". It does not make a term with a word of the name: "Tomato Paste" in a can is not the alias "canned
 *      tomatoes".
 *    - A tag that does not have a head term (step 3) of the name, or of the tag that gives the food, is one level
 *      up from the food: "en:fruit-juices" for "Apple Juice". A word that only such a tag gives does not select a
 *      form (step 8): "fruit" does not select the juice in cartons from the apple juice that is fresh squeezed. It
 *      stays a word against a form, and a word of a term. When the two forms that are compared have the word, it
 *      says nothing about them. When two clear tags give the food of a name with no term, and no one of them has
 *      all the words of the other ("en:fruit-juices" and "en:apple-juices"), the order does not show which is one
 *      level up. Then the words that only one of them has do not select a form.
 *    - The words can be against each other. Then there is no food and no list ([formsConflict], [wordsConflict]):
 *      the name negates a form that the tags state ("Pizza Not Frozen" and "Pizza without freezing" with
 *      "en:frozen-foods"); the name states a form and negates it ("Frozen Pizza Not Frozen"); the name or a tag has
 *      a word for a state, and the product states a form that such a product is not in ([notIn]: "Fresh Chicken"
 *      and "Uncooked Canned Chicken" with "en:canned-foods", "Fresh Milk" with "en:uht-milks", "Chilled Powdered
 *      Milk", "Reconstituted Milk Powder"); a phrase of the name says that the product is not dried, and a tag
 *      states that form ([Name.notForms]: "Lentils in Brine" with "en:dried-lentils"); the name states two
 *      packages ("Canned Tuna in a Pouch"); the name negates a word of a tag that names the food ("Unpasteurised
 *      Crab Meat" with "en:pasteurized-crab-meats").
 *    - A food that only a tag gives with a form tag ("canned" and "en:chickens"), and a food of a different
 *      category, have less evidence than a food of the name. There is no food when the name has a term of a second
 *      food that the food does not have in its words: "Chicken Curry" with "en:canned-foods" and "en:chickens" is
 *      not the canned chicken, and "Pork and Tofu Dinner" with "en:tofu" is not the tofu. The words after "in" give
 *      the liquid or the sauce that the food is in, and they are not a second food: "Sardines in Olive Oil".
 *    - There is no food when the words of the name are a term of a food, and the result has no term in the words
 *      of the product that has the words of the name: the name "Egg" with the tags of an eggplant, and the name
 *      "Tofu" with the tags of a sausage. "Spinach" with "en:frozen-spinachs" is the alias "frozen spinach".
 * 3. The head terms are the terms of the permitted foods that are in the words of the product, but not a term that
 *    is a part of a longer one of them: "Butter" in "Peanut Butter", the name "Chicken" in the alias "chicken
 *    breast". A name and an alias are equal here. All the terms in the words are compared before a food is accepted.
 *    When a food that is not permitted has a term in the words, and a head term is a part of that term, the words
 *    name that food, and there is no food: with the tags of a dairy, "Soya Milk" is not the food "Milk", because
 *    "soya milk" is an alias of a food of the beverages.
 * 4. The forms of a head term are the permitted foods that have it, the permitted foods with the name of one of
 *    these foods, and the permitted foods that have a term of one of these foods that is in the words. An alias thus
 *    identifies the group of the forms, and not one form: "sliced bread" is an alias of the commercial bread, and its
 *    forms include the food "Bread, homemade", because "bread" is a term of the two. When two head terms have
 *    different forms, the product is not clear, and there is no food ("Pork Sausages").
 *    Two more foods are forms of a head term, because the words fit them as much as the foods above. Then step 8
 *    gives no food, if no other word selects one of them:
 *    - a food that the words of the head term state: it has a term that is a part of the head term, and it has
 *      each word of the head term. "Whipped cream" (aerosol can) is the name of a food, and "Cream, whipped,
 *      sweetened" has the term "cream" and the word "whipped". "Butter" does not have "peanut", so it is not a form
 *      of "Peanut butter";
 *    - a food that the food of an alias only gives as an example: "rolled oats" is an alias of "Cereal, cook before
 *      eating (oatmeal, etc.)", and "Oats" is the name of a food. When a term in the words is a part of the alias,
 *      is in the description of the food of the alias, and no word of it is in the name of that food, the
 *      permitted foods with that term are forms also. The name "Yams/sweet potatoes" has the word "potatoes", so
 *      "Potatoes" is not a form of the alias "sweet potato".
 *    An alias in the words that does not have the name of the food names a kind of the food ("gouda" for the
 *    hard cheese, "mince" for the ground beef). Each alias in the words counts, also an alias that is a part of
 *    a longer term ("mince" in "steak mince"). A form with the name of the food of the alias is a different kind
 *    when it does not have the words of that alias, the alias does not fit it (step 7), and no term of the form is
 *    a part of the alias. A food with a different name is not compared: "Oats" for "porridge oats" (see above).
 *    A different kind is contradicted: "Shredded Gouda" is not "Cheese, parmesan; shredded or grated", and "Lean
 *    Steak Mince" is not the steaks. An alias with the name of the food ("whole milk", "beef mince") names the
 *    food, and not a kind.
 * 5. A form is contradicted when a negated word of the form is a word of the product ("Egg pasta" for "Pasta, dry,
 *    without eggs") or the word of a form tag ("en:frozen-foods" for a food that is "not frozen"), or a negated word
 *    of the product is in the description of the form ("Eggs no shell" and "Eggs, shell removed" for "Eggs, in
 *    shell", and "Pasta not dried" for "Pasta, dry"), or is a word of the name of the form ("Cheddar not cheese"
 *    for "Cheese"). A form is contradicted also by a word for a state that it does not have: the name has
 *    "opened", "open", "thawed", "defrosted", "previously", or "leftover" ([stateWords]), and the form does not
 *    have the word, because a food of the table is the product as the shop sells it; or the name has "fresh",
 *    "chilled", or "refrigerated", and the form says or requires that it is frozen, canned, dried, shelf-stable, or
 *    a powder ([notIn]: "Chilled Orange Juice" is not the frozen concentrate); or a phrase of the name says that
 *    the product is not dried, and the form says or requires that it is ([Name.notForms]: "Ready-to-Eat Lentils",
 *    "Lentils in Brine", and "Garden Peas" are not a dried food); or the name states a package, and the form
 *    states a different one ("Tuna Pouch" for "Tuna, canned"). For a scanned product, a food that a person makes at home is contradicted also: a food
 *    of the category of the leftovers, a food with "homemade" in its name or its subtitle ("Bread, homemade",
 *    "Coleslaw, homemade, prepared"), and a food with "home" or "leftover" there ("Coffee, home ground"), if it
 *    has no word for a shop ("bakery", "commercial", "deli", "prepared"). A word for a shop is not against an
 *    explicit "homemade". A contradicted form is not the result. A negated word of the product does not select
 *    the form that stays: "Tuna not tinned" is not the tuna in a packet, because a fresh tuna has the same words.
 *    The result must negate the word also ("Almonds no shell" for "Almonds, no shell"), or the words must select
 *    it (step 8).
 *    A product in a form is not a food that is not in that form. This is for the forms frozen, canned, dried,
 *    smoked, and cooked. A food states such a form with its words, with the category of the canned foods (canned),
 *    with days for the freezer only (frozen), or with the category of the leftovers (cooked). The product is not the
 *    food when the food does not state the form of the product, and one of these is true: the form is frozen or
 *    cooked; the food states a different form, or has the word "fresh" or "raw"; the food has days for the fridge.
 *    Thus a frozen basil is not "Basil, fresh", cooked lentils are not "Lentils, dried", and canned peaches are not
 *    the fresh peaches. This does not depend on a subtitle such as "not cooked".
 *    A food that the product is not is not the result. The result does not need more words than that food (step 8)
 *    when the words of the result state the form of the product that the food is not in: for a frozen bagel,
 *    "Bagel, commercially frozen" is the result without a word against "Bagel, fresh baked". If the words of the
 *    result do not state that form, the words of the product must select it (step 8): a food is not the result
 *    only because the product is not the other food.
 * 6. The described words of a form are the words of its terms that are in the words of the product, and the words of
 *    the product and of its form tags that are in its description.
 * 7. An alias of one form that is in the words fits a second form also, when one of its words is in the
 *    description of the second form, and none of its words is in the description of the first form only. The words
     *    of the terms that the two forms have do not count. "smoked salmon" fits each smoked fish, "cheddar" fits the
 *    shredded cheese, and "grated cheese" fits the grated parmesan. "rump steak" does not fit the rump roast,
 *    because "steak" describes the steaks only. The words of an alias that fits the two forms are described words of
 *    the two forms, so the alias does not select one of them.
 *    An alias of one form fits a second form with the same name also when the subtitle of the second form is an
 *    open list of examples ("etc.") that has an alias of the first form. "Cheese, shredded; cheddar, mozzarella,
 *    etc." gives kinds of the hard cheese and of the soft cheese. Thus "gouda", "comté", and "feta" fit the
 *    shredded cheese also: "Gouda Scheiben" (slices, in German) is not the cheese in a block (180 days) by itself.
 *    An alias with a word that describes the first form only does not fit: "brie" is in the subtitle of the soft
 *    cheese, and "block cheddar" has the word "block" of the hard cheese.
 * 8. A form is the result only when the words select it from each other form that is not contradicted: the described
 *    words of the other form are a part of its described words, and are fewer. When the other form has an alias in
 *    the words that is not a term of the form, one of the words that the other form does not have must be in the
 *    description of the form: an alias does not decide against an alias ("Grated Mozzarella Cheese"). If no form
 *    is selected, there is no food. This is the same for foods of the after-date class "strict" and "check". Nothing
 *    other than the words selects a form: not the order of the table, not `common`, not a storage hint, and not the
 *    number of days.
 * 9. The product must state each form that the result requires (see "Forms"), also when the result is the only food
 *    with the name. "Pizza Margherita" with "en:pizzas" is not "Pizza, frozen": a chilled pizza has the same words.
 *    "Lentils" is not "Lentils, dried": cooked lentils have the same words. With "en:frozen-pizzas", or with the
 *    word "dried", the product states the form. The table cannot show that a food has only one form, so the rule
 *    has no exception. A food that has only one form in the shops must not state the form in its name or its
 *    subtitle.
     *    Only a storage state is required: frozen, canned, dried, smoked, cooked, shelf-stable, and
 *    ultra-pasteurized. Powder, concentrate, and instant describe a form, and they are not required.
 *    The described words of each contradicted form, of each form that the product is not in (step 5), and of each
 *    food that is not permitted and has a head term, must be a part of the described words of the result. If not,
 *    there is no food: "commercial" in "Commercial Hummus, unpasteurized" describes the form that "unpasteurized"
 *    contradicts, and "Fresh Ham" with the tags of canned food is not the canned ham.
 * 10. A word for a different product is against the result. There is no food when a word of the product that the
 *    result does not have is in the name of a second food, and that name has a word of the name of the result, or
 *    of a term of the result that is in the words. "Smoked" in "Smoked Salmon" is in "Hot-smoked fish", and the
 *    alias "salmon" is the fresh "Fatty fish". "Nuggets" in "Cooked Chicken Nuggets" is in "Chicken nuggets,
 *    patties", and "cooked chicken" is the rotisserie chicken. The words of the tags that are about the food are
 *    words of the product here also ("en:smoked-salmons"). The foods of all categories are compared, but not a food
 *    with the name of the result, not a form of step 4, and not a food with a term that is a part of a head term:
 *    step 3 compared that food. Thus "fruit" from "en:fruit-juices" is not against "Orange juice", although "juice"
 *    is an alias of "Fruit Juice in cartons".
 *    A word of the name of the product in the subtitle of such a second food is against the result also: "soup" in
 *    "Canned Chicken Soup" is in the subtitle of "Canned goods, low acid (such as ... soups ...)", so the product is
 *    not the food "Canned chicken". "Liquid" in "Liquid Egg Whites" is in "Egg substitutes, liquid".
 *    A word after the head terms in the name is against the result also, when it names a product that the result
 *    is not ([namesOtherProduct]): a word for a product that is made from a food ([kinds]: "soup", "salad", "jam",
 *    "pâté", "spread", "marmalade"), or the noun of the name of a food of the table ("chips" of "Potato chips").
 *    In an English name the last noun gives the product: "Chicken Soup" is a soup, and "Strawberry Yogurt" is a
 *    yogurt. Thus "Apple Jam", "Carrot Sauce", "Apple Chips", "Onion Rings", "Chicken Kiev", and "Smoked Salmon
 *    Salad" get no food of the ingredient. An alias of a food after the name of a product is not such a word: it
 *    is often a thing that the product has on it ("Pizza Mozzarella"). A word for such a product after "in" or
 *    after "with" is against the result also: a food in a sauce is a prepared dish ("Chicken Breasts in Tomato
 *    Sauce"). A liquid that the food is packed in is not a sauce ([liquids]: "Tuna in Brine", "Peaches in Syrup").
 * 11. A word for a preparation ([preparations]: "mashed", "roasted", "grilled", "pickled", "puréed") and a word for
 *    a substitute ([isSubstitute]: "vegan", "meatless", "végétalien", "style", "flavour", and "plant-based",
 *    "meat-free", "dairy-free") are against a result that does not have the word. The word is a word of the name,
 *    or of a specific tag that has a term of the result ("en:mashed-potatoes" for "Potatoes"). "Mashed Potato" is
 *    not the whole potatoes, and "Vegan Hot Dogs" are not the hot dogs of meat. A food that has the word stays the
 *    result ("Baked beans", "Plant-based burgers"). A word for a cut ([cuts]: "sliced", "grated", "diced",
 *    "ground") is against a food of each category that does not have the word: "Grated Carrot" is not the carrots,
 *    "Gouda Slices" are not the cheese in a block, and "Ground Almonds" are not the almonds. It is not against a
 *    food that is frozen, canned, dried, smoked, or cooked, and not against a food that a shop or a factory
 *    prepared ("Milano Salami Slices" for the salami from the deli). Such a food does not have the word, so the
 *    cut does not select it: when the cut is against a different form of the food, the words must select the
 *    result (step 8), and if not there is no food by itself. A tag for a product that is in place of a food
 *    ("en:meat-substitutes") removes that food from the permitted foods ([ProductCategories.permits]). A word for a
 *    food that such products are made from ([substituteBases]: "tofu", "seitan"), in the name or in a tag for a
 *    group of products ("en:tofu-based-products"), is against a result that does not have the word, and a tag for
 *    a vegan or a vegetarian product is against a food of the meat or of the dairy.
     * 12. A name of a food with "or" gives the kinds of the food ("Soy or rice beverage"). A product that has no word
 *    of that name is a different kind, and there is no food: an oat drink is not that food, also when the table has
 *    "oat milk" as an alias of it.
 * 13. A list of forms ([FoodChoice.Forms]). When the words select no form in step 8, the app gives no food by
 *    itself. It gives the forms that the words fit equally, and the person selects one: the choice of the person
 *    identifies the form, so the app does not guess, and it does not need to give nothing. This is the decision
 *    of the owner of 19 November 2026 (ADR 0019 in the cvkefridge repository). The list has the forms that are
 *    not contradicted and that the product can be in its form (step 5), that no other such form is selected
 *    against (step 8), that have the described words of each contradicted form (step 9), and that no word is
 *    against (steps 10, 11, and 12). They are the foods with the same name or alias ("Egg", "Cheddar"), and the
 *    foods of a general name that differ by their form ("Milk": fresh, shelf-stable, canned). The list is in the
 *    order of the table. Shelf life, `common`, and a storage hint have no effect on it. A list has 2 to 4 foods:
 *    with one food, or with more than 4, the result is nothing. Each conflict of the steps before stays nothing,
 *    and is not a list: a negated form, a form that a food does not state, a second food in the name, and a word
 *    for a preparation or a substitute. A food that requires a form that the product does not state is in a list
 *    only when its name or its subtitle states that form, because the label of the food shows these two texts:
 *    "Bacon, fully cooked" (180 days in the pantry by its days only) is not offered for "Bacon". A form that a
 *    word is against (steps 10, 11, and 12) is not in a list, and each food of the list has its described
 *    words, as for a contradicted form (step 9). When two foods of
 *    the list each have a word of their description that the other does not have, the words of the product state
 *    two forms that are not one food, and there is no list: "Hot Cold Smoked Salmon Vacuum Pack".
 * 14. A scanned product with no tags. The name is the only evidence, and it never gives a food by itself. The
 *    result is a list (step 13) or nothing. When the name identifies one food among the foods of all categories,
 *    the list has that one food, and the person must still select it. A list of one food is permitted only here.
 *    The name does not need to state a form that the food requires (step 9), when the name or the subtitle of the
 *    food states it: the list shows these two texts.
 *    A food that a person makes at home is not in the list of a scan (step 5). A term of the name must be in the
 *    words before "in": the words after it give the liquid or the sauce, and "Chickpeas in Water" is not the water.
 * 15. A scanned product with tags, and one food that needs a form. When the words identify one food, nothing is
 *    against it (steps 2 to 12), and the only thing that is missing is a form that the food requires (step 9), the
 *    result is the list of that one food: "Tomato Ketchup" for "Ketchup, commercial, shelf-stable", and "Pure
 *    Basmati Rice" for "Rice, white or wild, dry". The person confirms the form with a tap, and the app gives no
 *    food by itself. The name or the subtitle of the food must state the missing form, because the label of the
 *    food shows these two texts. A form that only the days of the food give is not on the label, and the result
 *    is then nothing ("Bacon, fully cooked", 180 days in the pantry). This is the decision of the owner of
 *    19 November 2026. A typed name does not get such a list: its suggestions show the food.
 * 16. The name identifies the food, and the tags only refine ([ByName]). This is for a scanned product with tags.
 *    The steps before give one food from the words of the name and of the tags. The app gives that food by itself
 *    only when the name identifies it: the food is one of the forms of the head terms in the words of the name
 *    alone (step 4), or a term of the food is in the words, and the name has each of its words that is not a word
 *    for a form ("Pizza" with "en:frozen-pizzas" names "Frozen pizza"). The tags then select the form among the
 *    foods that the name fits, they are against a food (steps 2, 5, and 11), and they remove a food (step 1).
 *    - When the name identifies no food, and the tags identify one food with no conflict, the result is the list
 *      of that one food, and the person confirms it. The name is a brand ("Honey Nut Cheerios"), or it is in a
 *      language that the table does not know ("Würstchen" with "en:hot-dogs").
 *    - When the name names a product that the food of the tags is not, there is no food and no list: the name
 *      has a word for a product that is made from a food ("Tomato soup" with "en:hot-dogs"), or its last word,
 *      which is the noun of an English name, is the noun or a word of a term of a different food.
 *    - When the name identifies the food, but not with no doubt, the result is the list of that one food also. The
 *      last word of the name is after the term, and the app does not know it ("Brie de Meaux", "Butter Lurpak").
 *      In an English name the last word is the noun, so it can be a different product, as "Kiev" is in "Chicken
 *      Kiev". Or the words after "with" have a term of a second food ("Tuna with Beans").
 *    Each conflict of the steps before is first: a contradicted food is not the one food of a list. A list of two
 *    or more foods that only the tags give is nothing when the name names a different product.
 *    The add form has no rule of its own for a name that the person changed. It computes the result again from
 *    the new name and the tags: a name that does not identify the food does not keep a food that the app gave.
 *    This is the decision of 19 November 2026 after review 4 (ADR 0019 in the cvkefridge repository).
 *
 * The lists of words of this rule are open: the words for a state, a preparation, a substitute, a product that is
 * made from a food, and "homemade", in English and in the larger European languages. A word that is not in a list
 * has no effect, and the rule then uses the other words and the tags.
 *
 * The shared specification has no rule for this yet (see the top of this file).
 */
object FoodMatch {
    private val notWord = Regex("[^\\p{L}\\p{N}]+")

    /** The characters that end the negated words. A comma ends them only when no list follows ([split]). */
    private val clauseEnd = Regex("[();.]")

    /**
     * The words that negate the words after them: English, and "without" in French, German, Italian, and Spanish. The
     * list is open.
     */
    private val negations = setOf("no", "not", "without", "never", "sans", "ohne", "senza", "sin")

    /** The word after a word that says that the thing is not there: "shell removed". */
    private const val REMOVED = "removed"

    /** The word after the word for a part ([parts]) that says that the part is not there: "bone free". */
    private const val FREE = "free"

    /** The end of a word that says that the thing is not there: "boneless", "skinless", "shell-less". */
    private const val LESS = "less"

    /** The shortest word in which "less" at the end negates the other letters: "boneless". Not "unless". */
    private const val MIN_LESS_LENGTH = 7

    /** The words for a part of a food that a product can be with or without: "bone-in", "skin-on", "shell removed". */
    private val parts = setOf("bone", "skin", "shell", "rind", "head")

    /**
     * A part of a food that the product has: "bone-in", "bone in", "skin-on". The two words are one phrase, and "in"
     * is then not the word before a liquid ([IN]). The text gets the word for the part, and one word for the phrase.
     */
    private val partPhrase = Regex("(?<![\\p{L}\\p{N}])(?:(bone)[\\s-]+in|(skin|shell|rind|head)[\\s-]+on)(?![\\p{L}\\p{N}])")

    /** "-less" after a word: "shell-less" is one word, as "boneless" is. */
    private val lessEnd = Regex("(?<=\\p{L})-less(?![\\p{L}\\p{N}])")

    /** The word that ends a claim about a thing that is not added: "no sugar added", "no added sugar". */
    private const val ADDED = "added"

    /** The first word of a claim about the source of a food: "not from concentrate". */
    private const val FROM = "from"

    /** The word that negates only the next word. */
    private const val NEGATION_OF_ONE_WORD = "non"

    /** The start of a word that negates the other letters of the word, in a word of more than [MAX_PLAIN_UN] characters. */
    private const val NEGATING_START = "un"

    private const val MAX_PLAIN_UN = 4

    /** The words that end the negated words: "without sauce, made with eggs". */
    private val affirmations = setOf("with", "but")

    /** The words that show a list after a comma: "without meat, fish, or egg". */
    private val listWords = setOf("and", "or")

    /** Words that connect other words. They say nothing about the form of a food. */
    private val glue = setOf("a", "an", "and", "as", "etc", "for", "from", "in", "of", "on", "or", "such", "the", "to")

    /** The longest word that keeps an "s" or an "e" at its end: "gas" is not the plural of "ga". */
    private const val MAX_PLAIN_END = 3

    /** The shortest word in which "ie" at the end is the same as "y": "cookie", and "berrie" from "berries". Not "brie". */
    private const val MIN_IE_LENGTH = 5

    /** The ends of a word that gets "es" in the plural: "potato", "peach", "dish", "glass", "box". */
    private val endsBeforeEs = listOf("o", "ch", "sh", "ss", "x", "z")

    /** The ends of a singular word that keeps its "s": "swiss", "hummus", "asparagus", "couscous". */
    private val singularEnds = listOf("ss", "us")

    /** The ends of a plural with "ves" for "f": "leaves" and "leaf", "loaves" and "loaf", "halves" and "half". Not "olives". */
    private val endsWithVes = listOf("eaves", "oaves", "lves")

    /** The end of a plural with "ves" for "fe": "knives" and "knife". Not "olives" and not "chives". */
    private const val END_WITH_NIVES = "knives"

    /** The shortest word in which "ised" at the end is the same as "ized": "pasteurised". */
    private const val MIN_ISED_LENGTH = 7

    /** Two spellings or two endings of one word. Each text uses the second word for the first one (after [stem]). */
    private val sameWords = mapOf(
        "flavour" to "flavor", "flavoured" to "flavor", "flavored" to "flavor", "pureed" to "puree", "soya" to "soy",
        // One package: a pouch, a packet, and a sachet.
        "packet" to "pouch", "sachet" to "pouch",
    )

    /**
     * The words of a different language for a form or for a preparation, each with its English word. A product name
     * on Open Food Facts is often not in English, and "Saumon fumé" is a smoked salmon as "Smoked salmon" is. The
     * words are those of the larger European languages (French, German, Spanish, Italian, Dutch, Portuguese, and
     * Polish) for fresh, frozen, smoked, dried, cooked, grated, and sliced. The list is open: a language or a word
     * that is not here gives no English word, and the name then states no form.
     */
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
    ).flatMap { (english, words) -> words.split(' ').flatMap { listOf(it to english, stem(it) to english) } }.toMap()

    private const val FROZEN = "frozen"
    private const val CANNED = "canned"
    private const val DRIED = "dried"
    private const val SMOKED = "smoked"
    private const val COOKED = "cooked"
    private const val SHELF_STABLE = "shelf-stable"
    private const val POWDER = "powder"
    private const val CONCENTRATE = "concentrate"
    private const val POUCH = "pouch"

    /**
     * The forms of a food that change how long it keeps, each with the sets of words that state it. A form is stated
     * when each word of one set is there. "leftover" and "boiled" state "cooked": leftovers and boiled eggs are cooked
     * food. A pouch, a packet, and a sachet are one package ([sameWords]).
     */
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

    /**
     * The forms that are a package. A product in one package is not a food in a different one: a tuna in a pouch is
     * not the canned tuna (540 days and 1,095 days in the pantry). A name that states two packages is not clear.
     */
    private val packages = setOf(CANNED, POUCH)

    /** The roots ([root]) of the forms of a verb that do not have the root of its form word: "freezing" for "frozen". */
    private val irregularRoots = mapOf("freez" to FROZEN, "froz" to FROZEN)

    /** The words of [formPhrases], [freshWords], and [notIn]: the words for a form or a state, and not for a food. */
    private val formVocabulary: Set<String> by lazy {
        formPhrases.values.flatMapTo(HashSet()) { phrases -> phrases.flatten() } + freshWords + notIn.keys
    }

    /** The forms for which a product in the form is not a food that is not in the form (step 5 of the rule). */
    private val exclusive = setOf(FROZEN, CANNED, DRIED, SMOKED, COOKED)

    /** The words of a food that is not processed. */
    private val freshWords = setOf("fresh", "raw")

    /** The forms of a product that is not in the fridge section: frozen, canned, dried, shelf-stable, and powder. */
    private val notCold = setOf(FROZEN, CANNED, DRIED, SHELF_STABLE, POWDER)

    /** The forms that a raw product is not in. */
    private val notRaw = setOf(CANNED, COOKED)

    /**
     * The words of a product for a state, each with the forms that such a product is not in (steps 2 and 5 of the
     * rule). A fresh, a chilled, and a refrigerated product are not frozen, canned, dried, shelf-stable, or a powder.
     * A raw and an uncooked product are not canned and not cooked. A reconstituted product has its water again: it
     * is not a powder, not dried, and not a concentrate.
     */
    private val notIn = mapOf(
        "fresh" to notCold, "chilled" to notCold, "refrigerated" to notCold, "raw" to notRaw, "uncooked" to notRaw,
        "reconstituted" to setOf(POWDER, DRIED, CONCENTRATE),
    )

    /** The words of "ready to eat". Such a product is not a food that is dried, which a person must cook ([Name.notForms]). */
    private val readyToEat = setOf("ready", "eat")

    /**
     * The word for a vegetable that is picked green: "Garden Peas". Such a product is not dried ([Name.notForms]). It
     * can be frozen or canned.
     */
    private const val GARDEN = "garden"

    /**
     * The liquids that a food is packed in: "in brine", "in water", "in olive oil", "in juice", "in syrup". The
     * words after "in" with one of them are not a sauce and not a dish (step 10 of the rule), and the food is then
     * not dried ([Name.notForms]).
     */
    private val liquids = setOf("brine", "water", "oil", "juice", "syrup", "vinegar")

    /**
     * The words for food that stays after a meal, in English, French, German, Spanish, Portuguese, Italian, Dutch,
     * and Polish, as [word] gives them. A leftover is a state of a food, and no shop sells it: a scanned product
     * with such a word in its name gets no food ([find]), and a typed name gets only a food that has the word.
     */
    private val leftoverWords = setOf("leftover", "reste", "resto", "sobra", "avanzo", "avanzi", "kliekje", "resztki")

    /**
     * The words of a product name for a state that the product did not have in the shop: it is open, it is thawed,
     * or it is a leftover ("Opened canned tuna", "Open tin", "Thawed", "Defrosted", "Previously frozen", "Leftover
     * chicken"). A food of the table is the product as the shop sells it. Such a product is only a food that has the
     * word (step 5 of the rule). The words of the larger European languages are here also, and the list is open.
     */
    private val stateWords = setOf(
        "opened", "open", "thawed", "defrosted", "previously", "ouvert", "ouverte", "geoffnet", "abierto", "abierta", "aperto",
        "aperta", "decongele", "decongelee", "aufgetaut", "descongelado", "descongelada", "scongelato", "scongelata",
    ) + leftoverWords

    /**
     * The forms that a food must state, with no other condition. A frozen product that is not in the freezer keeps
     * for a short time, and a cooked product is a different food.
     */
    private val alwaysStated = setOf(FROZEN, COOKED)

    /**
     * The forms that a food requires of a product when its name or its subtitle states them (step 9 of the rule): the
     * forms of [exclusive], shelf-stable, and ultra-pasteurized. Such a form is a storage state, and the same food
     * that is not in it keeps for a shorter time. Powder, concentrate, and instant are kinds of a product: they
     * describe a form, and they are not required ("Orange juice, commercially frozen concentrate" requires "frozen").
     */
    private val requiredForms = exclusive + setOf(SHELF_STABLE, "ultra-pasteurized")

    /** The forms that have a form tag in the taxonomy ([ProductCategories.formWords]). */
    private val formsOfTags = setOf(FROZEN, CANNED)

    /** The words in the name or the subtitle of a food that a person makes at home (the scan rule of [find]). */
    private val homeWords = setOf("homemade", "home", "leftover")

    /** The word of a food of the table that says that a person makes it at home. No word for a shop is against it. */
    private const val HOMEMADE = "homemade"

    /**
     * The words of a product name that say "homemade": English, French ("maison"), and Hungarian ("házi"). The
     * words are compared with no accents. [saysHomemade] has the rule, and the lists of the three properties are
     * open: a language or a word that is not here does not say "homemade" to the app.
     */
    private val homemadeWords = setOf(HOMEMADE, "maison", "hazi")

    /**
     * The starts of the words that say "homemade" in the languages that change the end of the word: German
     * ("hausgemachte"), Dutch, Spanish ("casera"), Italian ("casalinga"), Portuguese, Polish ("domowy"), Czech and
     * Croatian ("domácí", "domaća"), Swedish ("hemgjord"), Danish, Norwegian, Finnish, and Greek.
     */
    private val homemadeStarts = listOf(
        "hausgemacht", "selbstgemacht", "huisgemaakt", "zelfgemaakt", "thuisgemaakt", "casero", "casera", "casaling", "caseiro",
        "caseira", "domow", "domac", "hemgjord", "hemlagad", "hemmagjord", "hembakad", "hjemmelav", "hjemmelag", "kotiteko", "σπιτικ",
    )

    /**
     * The phrases that say "homemade": "home made", and "in the house" after a word for "made" in Spanish ("hecha en
     * casa"), Italian ("fatto in casa"), and Portuguese ("feito em casa").
     */
    private val homemadePhrases = listOf(listOf("home", "made"), listOf("en", "casa"), listOf("in", "casa"), listOf("em", "casa"))

    /** The words of a food that a shop makes or sells. A food with one of them is not only made at home. */
    private val shopWords = setOf("bakery", "commercial", "deli", "prepared")

    /** The words of a subtitle that are true for each product with a barcode (step 1 of the rule). */
    private val packageWords = shopWords + setOf("commercially", "packaged", "store", "bought")

    /**
     * The words for a preparation that makes a different food (step 11 of the rule): the food is cooked ("grilled",
     * "roasted"), or it is made into a different product ("mashed", "pickled", "puree").
     */
    private val preparations = setOf(
        "mashed", "cooked", "roasted", "fried", "baked", "pickled", "marinated", "stuffed", "breaded", "smoked", "dried", "puree",
        "grilled", "barbecued", "boiled", "steamed", "braised", "stewed", "poached", "toasted", "sauteed", "caramelized", "candied",
        "glazed", "battered", "creamed", "juiced",
    ).mapTo(HashSet(), ::word)

    /**
     * The words for a food that is cut (step 11 of the rule). A cut food keeps for a shorter time than the whole
     * food: grated carrots are not the carrots, cheese in slices is not the cheese in a block, and ground almonds are
     * not the almonds. These words are against a food of each category that does not have the word. There are two
     * exceptions, because the cut does not change how long the food keeps:
     * - a food that states that it is frozen, canned, dried, smoked, or cooked ("Mango Slices in Syrup" for the
     *   canned fruit);
     * - a food that a shop or a factory prepared ([preparedWords]): the meat from the deli is in slices ("Milano
     *   Salami Slices" for "Salami, pre-packaged, unopened; luncheon/deli meat").
     *
     * "peeled" is a cut of the fruit and the vegetables only ([PEELED]).
     */
    private val cuts =
        setOf("sliced", "slice", "diced", "chopped", "shredded", "grated", PEELED, "crushed", "minced", "ground").mapTo(HashSet(), ::word)

    /**
     * The cut that is against a food of the produce only. A fruit or a vegetable with no peel keeps for a shorter
     * time. Shellfish with no shell keeps as the shellfish in its shell: "Peeled Prawns" stays the raw shrimp.
     */
    private const val PEELED = "peeled"

    /** The forms of a food that a cut does not change ([cuts]). */
    private val keptForms = exclusive

    /** The words of a food that a shop or a factory prepared. Its days are for the food as it is in the package ([cuts]). */
    private val preparedWords = packageWords + setOf("processed", "luncheon", "cured")

    /**
     * The words for a piece of a food, after the name of the food: "Tuna Chunks", "Salmon Fillets". They name no
     * different product (step 16 of the rule).
     */
    private val pieces = setOf("chunk", "piece", "fillet", "portion")

    /** The words for a unit or a number of packages at the end of a product name: "Butter 250 g". */
    private val units = setOf("g", "kg", "ml", "l", "cl", "dl", "oz", "lb", "pack", "pk", "pcs", "x")

    /**
     * The words that are a name for each product of a category. After the term of a food, they do not name a
     * different product ([namesOtherProduct]): "Coconut Milk Drink".
     */
    private val generic = setOf("drink", "beverage", "food", "product")

    /** The words for a product that is in place of a food, or has only its taste (step 11 of the rule). */
    private val substitutes = setOf(
        "vegan", "vegetarian", "alternative", "imitation", "substitute", "style", "flavor", "meatless", "veggie", "mock", "faux",
        "analogue", "replacement",
    ).mapTo(HashSet(), ::word)

    /**
     * The starts of the words for a product with no meat and no milk in the larger European languages: "vegane",
     * "vegano", "vegetarisch", "végétarien", "végétalien", "vegetale". "vegetable" does not start with one of them.
     */
    private val substituteStarts = listOf("vegan", "vegetar", "vegetal")

    /**
     * The words for a food that products in place of meat and of milk are made from. A product with one of them in
     * its name, or in a specific tag for a group of products ("en:tofu-based-products", "en:seitan-products"), is
     * not a food that does not have the word: hot dogs of tofu are not the hot dogs of meat (step 11 of the rule).
     * The list is open.
     */
    private val substituteBases = setOf("tofu", "seitan", "tempeh", "soy", "quorn")

    /** The word of a tag for the products that are made from a food: "en:tofu-based-products". */
    private const val BASED = "based"

    /** The categories of the foods of animals. A tag for a vegan or a vegetarian product is against them ([substituteStarts]). */
    private val animalFoods = setOf(Category.MEAT, Category.DAIRY)

    /**
     * The words for a product that is made from a food, and that is not that food (step 10 of the rule): "soup",
     * "salad", "sauce", "jam", "juice", "pâté", "spread". The names of the foods of the table give more such words
     * ([Parsed.nameWords]). These are the words that the table can be without. The list is open.
     */
    private val kinds = setOf(
        "soup", "salad", "sauce", "jam", "jelly", "marmalade", "compote", "curd", "chip", "crisp", "juice", "pie", "cake", "spread",
        "dip", "mousse", "paste", "pate", "chutney", "relish", "smoothie", "crumble", "tart", "lasagne", "lasagna", "casserole",
        "risotto", "curry", "stew", "kebab", "quiche", "fritter", "croquette", "waffle", "pancake", "dumpling", "ravioli", "nectar",
        "cordial", "syrup", "extract", "seasoning", "sorbet", "powder", "sandwich", "burger",
        // A dish, and a food in a coat or in a sauce.
        "ring", "bake", "kiev", "goujon", "schnitzel", "wellington", "gratin", "omelette", "omelet", "frittata", "stroganoff",
        "korma", "tikka", "masala", "biryani", "paella", "pilaf", "burrito", "taco", "wrap", "pasty", "strudel", "cobbler",
        "pudding", "custard", "trifle", "hotpot", "satay", "tempura", "fajita", "enchilada", "finger", "nugget", "gravy",
        "batter", "breadcrumb", "marinade", "dressing",
    ).mapTo(HashSet(), ::word)

    /**
     * The words of a product name that start the things that the food has with it: "with" in English, German,
     * French, Spanish, and Italian. The list is open ([nameOf]).
     */
    private val additionStart = Regex("(?<![\\p{L}\\p{N}])(?:with|mit|avec|con)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)

    /** The combining marks of the letters with an accent, after the letters are taken apart. */
    private val marks = Regex("\\p{M}+")

    /** The pairs of words for a product that is in place of a food: "plant-based", "meat-free", "dairy-free". */
    private val substitutePhrases = listOf(setOf("plant", "based"), setOf("meat", "free"), setOf("dairy", "free"))

    /** The word that makes a list of examples in a subtitle an open list: "shredded; cheddar, mozzarella, etc.". */
    private const val OPEN_LIST = "etc"

    /** The start of the examples in a subtitle: "hard such as cheddar, swiss". */
    private const val EXAMPLES = "such as"

    /**
     * The words of a text in lower case. A phrase for a part that the food has is the word for the part and one word
     * for the phrase ([partPhrase]: "bone-in" is "bone" and "boneon"), and "-less" is the end of the word before it
     * ([lessEnd]).
     */
    fun words(text: String): List<String> = text.lowercase()
        .replace(partPhrase) { match -> (match.groupValues[1] + match.groupValues[2]).let { "$it ${it}on" } }
        .replace(lessEnd, LESS)
        .split(notWord).filter { it.isNotEmpty() }

    /** The word of a product name that comes before the liquid or the sauce that the food is in: "Sardines in Olive Oil". */
    private const val IN = "in"

    /**
     * A product name as the rule uses it.
     *
     * @property text The words and the negated words of the name. The words after "with" are not words of the name.
     *   It has the terms that the name has in a different order ([Split.reversed]), and the words that the name has
     *   before its last word in the singular ([Split.modifiers]).
     * @property main The words that name the food, in the order of the name: the words before the first "with" and
     *   before the first "in". The words after "in" give the liquid or the sauce that the food is in ("Sardines in
     *   Olive Oil", "Chickpeas in Water"), and they are not the food of the product. A name with no "in", and a name
     *   that starts with it, has all its words.
     * @property within The words after "in" and before "with": the liquid, the sauce, or the dish that the food is
     *   in ("Tomato Sauce" for "Chicken Breasts in Tomato Sauce").
     * @property added The words after "with" ([additionStart]): the things that the food has with it ("Milk with
     *   oat powder"). They are not a part of a term, and they state and select no form: the product is not the
     *   powdered milk. They stay words against a food that negates them ("Pasta with eggs" for "Pasta, dry, without
     *   eggs"), and against a food that is not in a form that they state ("Rice with frozen vegetables").
     * @property notForms The forms that the phrases of the name say that the product is not in. A product that is
     *   "ready to eat", a product in a liquid ([liquids]: "Lentils in Brine"), and a vegetable of the garden
     *   ([GARDEN]: "Garden Peas") are not dried. This is not for a name that itself states "dried" ("Ready to eat
     *   dried apricots", "Sun-dried tomatoes in oil").
     */
    private class Name(val text: Split, val main: List<String>, val within: List<String>, val added: Set<String>, val notForms: Set<String>)

    /** True for a word with the "s" of a plural ([stem]): "whites", "eggs". Not "swiss", and not "hummus". */
    private fun isPlural(raw: String): Boolean =
        plain(raw).let { it.length > MAX_PLAIN_END && it.endsWith('s') && singularEnds.none(it::endsWith) }

    /**
     * True when the [order] of the words of a name has the words of the [spelling] of a term with the noun of the term
     * as the last of them. In an English term the last word is the noun: "milk chocolate" is a chocolate, and
     * "chocolate milk" is a milk.
     */
    private fun inOrder(spelling: List<String>, order: List<String>): Boolean {
        val noun = order.lastIndexOf(spelling.last())
        return spelling.dropLast(1).all { order.indexOf(it) < noun }
    }

    /**
     * The [Name] of a product name. The [ignored] words are not words of the name. The [foods] give the terms that
     * the name can have in a different order.
     */
    private fun nameOf(productName: String, foods: Parsed, ignored: Set<String> = emptySet()): Name {
        val cut = additionStart.findAll(productName).firstOrNull { words(productName.take(it.range.first)).isNotEmpty() }
        val mainText = if (cut == null) productName else productName.take(cut.range.first)
        val first = split(mainText)
        val second = cut?.let { split(productName.drop(it.range.last + 1)) }
        val against = second?.negated.orEmpty()
        val neutral = first.neutral + against.intersect(first.words)
        val kept = first.words - neutral - ignored
        val raw = words(mainText)
        val order = raw.map(::word)
        val at = raw.indexOf(IN).takeIf { it > 0 } ?: raw.size
        val main = order.take(at).filter { it in kept }
        val within = order.drop(at + 1).filter { it in kept }
        // A term of two or more words that the name has only with its noun before a different word of the term.
        val reversed = foods.spellings.filter { (term, spellings) -> kept.containsAll(term) && spellings.none { inOrder(it, order) } }.keys
        // A word in the singular before the last word of the name describes the noun: "White" in "White Eggs".
        val modifiers = raw.take(at).dropLast(1).filterNot(::isPlural).mapTo(HashSet(), ::word)
        val text = Split(kept, first.negated + against - neutral, neutral, reversed, modifiers)
        val notDried = (kept.containsAll(readyToEat) || within.any(liquids::contains) || GARDEN in kept) && DRIED !in formsIn(kept)
        return Name(text, main, within, second?.words.orEmpty() - first.words - glue, if (notDried) setOf(DRIED) else emptySet())
    }

    /**
     * The form of a word that is the same for its singular and its plural. It is not always a correct word. Each
     * comparison of two words uses it for the two words, so the only conditions are that a singular and its plural
     * get the same form, and that two different words do not:
     * 1. A word that ends in "eaves", "oaves", or "lves" gets "f" for "ves": "leaves" and "leaf", "loaves" and
     *    "loaf", "halves" and "half". "leave" is a different word, and "olives" is "olive". A word that ends in
     *    "knives" gets "fe" for "ves": "knives" and "knife".
     * 2. If not, a word of more than 3 characters loses the "s" at its end, but not after "s" or "u": "eggs" and
     *    "egg". "swiss", "hummus", "asparagus", and "couscous" stay.
     * 3. Then "ie" at the end of a word of 5 characters or more becomes "y": "berries" and "berry". "cookies" and
     *    "cookie" get "cooky".
     * 4. If not, a word of more than 3 characters loses the "e" at its end after "o", "ch", "sh", "ss", "x", or "z",
     *    the ends that get "es" in the plural: "potatoes" and "potato", "peaches" and "peach", "glasses" and "glass".
     *    A singular with "e" after such an end loses it also, as its plural: "quiche" and "quiches" get "quich", and
     *    "molasses" gets "molass".
     */
    fun stem(word: String): String {
        if (word.endsWith(END_WITH_NIVES)) return word.dropLast(3) + "fe"
        if (endsWithVes.any(word::endsWith)) return word.dropLast(3) + "f"
        val one = if (word.length > MAX_PLAIN_END && word.endsWith('s') && singularEnds.none(word::endsWith)) word.dropLast(1) else word
        return when {
            one.length >= MIN_IE_LENGTH && one.endsWith("ie") -> one.dropLast(2) + "y"
            one.length > MAX_PLAIN_END && one.endsWith('e') && endsBeforeEs.any(one.dropLast(1)::endsWith) -> one.dropLast(1)
            else -> one
        }
    }

    /** The letters of a word with no accents: "purée" is "puree", "râpé" is "rape", and "geräuchert" is "gerauchert". */
    private fun plain(text: String): String =
        if (text.all { it.code < FIRST_NOT_ASCII }) text else Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "")

    private const val FIRST_NOT_ASCII = 128

    /**
     * The word of a text for each comparison. The letters have no accents ([plain]). A word of 7 or more characters
     * that ends in "ised" ends in "ized" ("pasteurised" and "pasteurized" are one word). Then the word is its [stem],
     * the one spelling of the word ([sameWords]), or the English word for it ([translated]).
     */
    private fun word(text: String): String {
        val spelled = plain(text).let { if (it.length >= MIN_ISED_LENGTH && it.endsWith("ised")) it.dropLast(4) + "ized" else it }
        val stemmed = stem(spelled)
        return sameWords[stemmed] ?: translated[spelled] ?: translated[stemmed] ?: stemmed
    }

    /** The longest word that keeps "ed" at its end in [root]: "seed". */
    private const val MAX_PLAIN_ED = 4

    /** The letters that a word has before the ending of a verb ([root]). */
    private const val VOWELS = "aeiouy"

    /** The longest word that keeps "ing" at its end in [root]: "icing". */
    private const val MAX_PLAIN_ING = 5

    /**
     * The part of a word that is the same for the endings of a verb, for the negated words only: "shredded",
     * "shredding", and "shred" get "shred", "sliced" and "slicing" get "slic", and "dried" and "drying" get "dry".
     * The word loses "ed" or "ing" at its end, then one of two equal letters at its end, and "i" becomes "y". If
     * not, it loses "e". It is not always a correct word. Two different words can get the same part: a negated
     * word is then against one more food, and that gives no wrong food. A word with no vowel before the ending
     * keeps it: "shred", "string".
     */
    private fun root(word: String): String {
        val ending = when {
            word.length > MAX_PLAIN_ING && word.endsWith("ing") -> 3
            word.length > MAX_PLAIN_ED && word.endsWith("ed") -> 2
            else -> 0
        }
        val cut = word.dropLast(ending)
        // "shred" and "string" do not have the ending of a verb: the letters before it have no vowel.
        if (ending == 0 || cut.none { it in VOWELS }) return if (word.length > MAX_PLAIN_END && word.endsWith('e')) word.dropLast(1) else word
        return when {
            cut.length > 2 && cut[cut.length - 1] == cut[cut.length - 2] -> cut.dropLast(1)
            cut.endsWith('i') -> cut.dropLast(1) + "y"
            else -> cut
        }
    }

    /** The forms that the [words] state ([formPhrases]). */
    private fun formsIn(words: Set<String>): Set<String> =
        formPhrases.filterValues { phrases -> phrases.any(words::containsAll) }.keys

    /**
     * The forms that the negated [words] are against. A negated word is compared with the endings of a verb removed
     * ([root]): "without freezing" and "not frozen" are against "frozen", and "without cooking" against "cooked".
     */
    private fun formsNegatedBy(words: Set<String>): Set<String> {
        val roots = words.mapTo(HashSet(), ::root)
        val ofVerbs = formPhrases.filterValues { phrases -> phrases.any { it.size == 1 && root(it.first()) in roots } }.keys
        return formsIn(words) + ofVerbs + roots.mapNotNull(irregularRoots::get)
    }

    /**
     * The words of a text, and its negated words.
     *
     * @property neutral The words that the text has and also negates. They are not in [words] and not in [negated].
     * @property reversed The terms of two or more words that a product name has with its words in a different order
     *   ([nameOf]): "milk chocolate" in "Chocolate Milk". Such a term is not a term in the words of the name.
     * @property modifiers The words that a product name has in the singular before its last word ([nameOf]): "white"
     *   in "White Eggs". Such a word describes the noun. It is not a thing that a food names in the plural ("raw
     *   whites, yolks"), so it does not describe that food ([Entry.described]).
     */
    private class Split(
        val words: Set<String>, val negated: Set<String>, val neutral: Set<String>,
        val reversed: Set<Set<String>> = emptySet(), val modifiers: Set<String> = emptySet(),
    ) {
        /** The words of this text and of the [other] text together. A word that one has and the other negates says nothing. */
        operator fun plus(other: Split): Split {
            val plain = words + other.words
            val against = negated + other.negated
            val nothing = neutral + other.neutral + plain.intersect(against)
            return Split(plain - nothing, against - nothing, nothing, reversed + other.reversed, modifiers + other.modifiers)
        }
    }

    /** True when the [word] after the word [before] says that the thing is not there: "shell removed", "bone free". */
    private fun removes(word: String, before: String): Boolean = word == REMOVED || (word == FREE && before in parts)

    private fun split(text: String): Split {
        val plain = LinkedHashSet<String>()
        val negated = LinkedHashSet<String>()
        text.split(clauseEnd).forEach { clause ->
            val parts = clause.split(',').map(::words)
            var negating = false
            parts.forEachIndexed { index, part ->
                var negatingOne = false
                // The number of words that the negation has still, or -1 for no limit.
                var left = -1
                // The word before this one, if this text has it as a word and it came with that word only.
                var before: String? = null
                part.forEachIndexed { at, word ->
                    val previous = before
                    before = null
                    when {
                        word in negations -> {
                            negating = true
                            left = -1
                        }
                        word == NEGATION_OF_ONE_WORD -> negatingOne = true
                        word in affirmations -> negating = false
                        // "not from concentrate": the claim is about the next word only.
                        negating && word == FROM && left < 0 -> left = 1
                        negating || negatingOne -> {
                            negated += word(word)
                            negatingOne = false
                            // "no added sugar" has one more word, and "no sugar added" ends with "added".
                            if (negating) {
                                val first = part.getOrNull(at - 1)?.let { it in negations } == true
                                left = when {
                                    word == ADDED && first -> 1
                                    word == ADDED -> 0
                                    left > 0 -> left - 1
                                    else -> left
                                }
                                if (left == 0) negating = false
                            }
                        }
                        // "shell removed", and "bone free" for a part: the word before is not there.
                        previous != null && removes(word, previous) -> {
                            plain -= previous
                            negated += previous
                        }
                        else -> {
                            val one = word(word)
                            if (plain.add(one)) before = one
                            if (word.length > MAX_PLAIN_UN && word.startsWith(NEGATING_START)) negated += word(word.drop(NEGATING_START.length))
                            // "boneless" and "shell-less" negate the word before "less".
                            if (word.length >= MIN_LESS_LENGTH && word.endsWith(LESS)) negated += word(word.dropLast(LESS.length))
                        }
                    }
                }
                val listFollows = parts.drop(index + 1).any { later -> later.any(listWords::contains) }
                if (!listFollows) negating = false
            }
        }
        val neutral = plain.intersect(negated)
        return Split(plain - neutral, negated - neutral - glue, neutral)
    }

    /**
     * The evidence of the tags of a product (step 2 of the rule).
     *
     * @property all The tags that are not a form tag. The second value is true for a specific tag.
     * @property formWords The words of the form tags.
     */
    private class Tags(val all: List<Pair<Split, Boolean>>, val formWords: Set<String>) {
        /** The specific tags. */
        val specific: List<Split> = all.filter { it.second }.map { it.first }

        /**
         * The forms that the tags state: the words of the form tags, and the words of each specific tag
         * ("en:frozen-basils", "en:canned-tunas", "en:dry-pastas", "en:smoked-salmons", "en:uht-milks").
         */
        val forms: Set<String> = formsIn(formWords) + specific.flatMap { formsIn(it.words) }
    }

    /**
     * The words of a product (steps 2 and 6 of the rule).
     *
     * @property text The words and the negated words of the name and of the tags that are about the food.
     * @param tags The tags of the product, or null for a name with no tags.
     * @property weak The words that only a tag one level up gives (step 2 of the rule).
     * @property completed True when a tag gives the food only together with the word of a form tag.
     */
    private class Evidence(val text: Split, tags: Tags? = null, val weak: Set<String> = emptySet(), val completed: Boolean = false) {
        /** The words of the form tags. */
        val formWords: Set<String> = tags?.formWords.orEmpty()

        /** The words for the terms. */
        val words: Set<String> get() = text.words

        /** The words for the description of a form. */
        val describing: Set<String> = text.words + formWords

        /** The forms that the product states, with its words and with its tags. A canned product is shelf-stable also. */
        val forms: Set<String> = (formsIn(describing) + tags?.forms.orEmpty()).let { if (CANNED in it) it + SHELF_STABLE else it }

        /** The forms of [exclusive] that the product states. */
        val exclusiveForms: Set<String> = forms.intersect(exclusive)

        /** The forms of [exclusive] that the tags of the product state. The words of the name do not count. */
        val tagForms: Set<String> = tags?.forms.orEmpty().intersect(exclusive)
    }

    /** The characters that end the first part of the name of a food: "Soup, stews", "Yams/sweet potatoes". */
    private val nameParts = Regex("[,/;(]")

    /** A food with its terms, its negated words, and its description. */
    private class Entry(val food: Food) {
        val name: Set<String> = split(food.name).words

        /**
         * The noun of the name: the last word of its first part, before "in". It is "soup" for "Soup, stews", "chip"
         * for "Potato chips", "bread" for "Whole wheat bread", and "juice" for "Fruit Juice in cartons". In an
         * English name, the last word is the noun, and the words before it describe it ("whole", "hot", "baby"). A
         * later part of a name can be a word that describes the food ("Artichokes, whole"), so it gives no noun.
         */
        val nouns: Set<String> = words(food.name.split(nameParts).first())
            .let { all -> all.take(all.indexOf(IN).takeIf { it > 0 } ?: all.size) }
            .takeLast(1).mapTo(HashSet(), ::word) - glue
        val aliases: List<Set<String>> = food.aliases.map { split(it).words }.filter { it.isNotEmpty() }
        val terms: List<Set<String>> = (listOf(name).filter { it.isNotEmpty() } + aliases).distinct()

        /** The words of the subtitle that are not negated and not glue words. */
        val subtitleWords: Set<String>

        /** The negated words of the subtitle, and those of the keywords that are not words of the subtitle. */
        val negated: Set<String>

        /** The description: the words of the subtitle and the keywords that are not negated and not glue words. */
        val description: Set<String>

        /** The words that the food has: the words of its terms and of its description. */
        val vocabulary: Set<String>

        /** The forms that the words of the food state. */
        val stated: Set<String>

        /** The forms that the food requires of a product (see "Forms" in the rule). */
        val required: Set<String>

        /**
         * The required forms that the name or the subtitle of the food states with a word. The label of the food
         * shows them to the person (step 15 of the rule). A form that only the days of the food give is not here.
         */
        val worded: Set<String>

        /**
         * The words of the description that the subtitle and the keywords have only in the plural: "whites" and
         * "yolks" of "Eggs, raw whites, yolks". Such a word is a thing that the food names, and not a word that
         * describes it ([Split.modifiers]).
         */
        val pluralNouns: Set<String>

        init {
            val subtitle = split(food.subtitle.orEmpty())
            val keywords = food.keywords.map(::split)
            val described = (listOf(food.subtitle.orEmpty()) + food.keywords).flatMap(::words)
            pluralNouns = described.filter(::isPlural).mapTo(HashSet(), ::word) - described.filterNot(::isPlural).mapTo(HashSet(), ::word)
            subtitleWords = subtitle.words - glue
            negated = subtitle.negated + (keywords.flatMapTo(HashSet()) { it.negated } - subtitle.words - subtitle.neutral)
            description = subtitleWords + (keywords.flatMapTo(HashSet()) { it.words } - negated - subtitle.neutral - glue)
            vocabulary = terms.flatMapTo(HashSet()) { it } + description
            stated = formsIn(vocabulary)
            // The words after "such as" are examples. One of two words with "or" between them is not stated.
            val stating = food.name + ", " + food.subtitle.orEmpty().lowercase().substringBefore(EXAMPLES)
            val tokens = words(stating)
            val alternatives = tokens.indices.filter { tokens[it] == "or" }
                .flatMapTo(HashSet()) { listOfNotNull(tokens.getOrNull(it - 1), tokens.getOrNull(it + 1)).map(::word) }
            val shelfStable = food.afterDate == AfterDateClass.STRICT && food.days.keys == setOf(StorageKind.PANTRY)
            worded = formsIn(split(stating).words - alternatives).intersect(requiredForms)
            required = worded + if (shelfStable) setOf(SHELF_STABLE) else emptySet()
        }

        /**
         * True for a food that a person makes at home:
         * - a food of the category of the leftovers;
         * - a food with "homemade" in its name or its subtitle ("Homemade ketchup", "Bread, homemade", "Coleslaw,
         *   homemade, prepared"). A word for a shop in the same food is not against it: the text says that a person
         *   made the food, and a product with a barcode is not that food;
         * - a food with a different home word in its name or its subtitle ("Coffee, home ground"), if it has no word
         *   for a shop ("bakery", "commercial", "deli", "prepared").
         */
        val homePrepared: Boolean = food.category == Category.LEFTOVERS || HOMEMADE in name + subtitleWords ||
            ((name + subtitleWords).any(homeWords::contains) && vocabulary.none(shopWords::contains))

        /** True when the subtitle is an open list of examples: it has "etc.". */
        private val openList: Boolean = OPEN_LIST in words(food.subtitle.orEmpty())

        /**
         * True when the subtitle of this food is an open list of examples that gives kinds of the [other] food (step
         * 7 of the rule): the two foods have the same name, and the list has an alias of the other food. "Cheese,
         * shredded; cheddar, mozzarella, etc." gives kinds of the hard cheese, which has the alias "cheddar".
         */
        fun givesKindsOf(other: Entry): Boolean = openList && name == other.name && other.aliases.any(subtitleWords::containsAll)

        /** The aliases that are in the [words]. */
        fun aliasesIn(words: Set<String>): List<Set<String>> = aliases.filter(words::containsAll)

        /** The words of the terms of this food that are in the words of the [product]. */
        private fun termWords(product: Evidence): Set<String> = terms.filter(product.words::containsAll).flatMapTo(HashSet()) { it }

        /**
         * The words of the [product] that can select this form: not the words that only a tag one level up gives
         * (step 2 of the rule), but a word of a term of this form that is in the words is not such a word.
         */
        fun selecting(product: Evidence): Set<String> = product.describing - (product.weak - termWords(product))

        /**
         * The described words of this form for the [product] (step 6 of the rule). When this form is the result that
         * the words must select ([selecting] is true), only the words of [Entry.selecting] count. A word that the
         * name has in the singular before its noun does not describe a food that names the thing in the plural only:
         * "White" in "White Eggs" is not the "whites" of "Eggs, raw whites, yolks", and "Egg Whites" is.
         */
        fun described(product: Evidence, selecting: Boolean = false): Set<String> =
            termWords(product) + (if (selecting) selecting(product) else product.describing)
                .filter { it in description && !(it in pluralNouns && it in product.text.modifiers) }

        /** The forms that this food negates: "not frozen", "not cooked". */
        private val negatedForms: Set<String> = formsIn(negated)

        /** The words of the description as the negated words are compared ([root]). */
        private val descriptionRoots: Set<String> = description.mapTo(HashSet(), ::root)

        /**
         * True when a negated word of the [text] is against this form:
         * - it is in the description, also with a different ending ("without shredding" for a food that is
         *   "shredded", [root]);
         * - it is a word of the name of this food ("Cheddar not cheese" for the food "Cheese"). An alias is one of
         *   several names of the food, so a negated word of an alias is not against the food: "Unsalted butter"
         *   negates "salted", and the food "Butter" has the aliases "salted butter" and "unsalted butter";
         * - it is a word for a form that the words of this food state ("not dried" for a food that is "dry").
         */
        fun isNegatedBy(text: Split): Boolean = text.negated.any { root(it) in descriptionRoots } ||
            name.any(text.negated::contains) || formsNegatedBy(text.negated).any(stated::contains)

        /**
         * True when the words of the [text], the [formWords] of the form tags, or the [added] words after "with"
         * are against this form (step 5 of the rule):
         * - this food negates one of the words ("Egg pasta" and "Pasta with eggs" for "Pasta, dry, without eggs");
         * - the text negates this form ([isNegatedBy]);
         * - a word for a form is against a food that negates a different word for that form ("tinned" for a food
         *   that is "not canned");
         * - the text has a word for a state that this food does not have ([stateWords]: "Opened" for each food that
         *   is not opened);
         * - the text has a word for a state that this food is not in ([notIn]): "Chilled" and "Fresh" for a food
         *   that says or requires that it is frozen, canned, dried, or shelf-stable, and "Uncooked" for a canned food;
         * - a phrase of the name says that the product is not in a form ([notForms]) that this food says or requires:
         *   "Ready-to-Eat Lentils" and "Lentils in Brine" for "Lentils, dried", and "Garden Peas" for "Peas, dried split";
         * - the text states a package, and this food states a different one ([packages]: "Tuna Pouch" for "Tuna,
         *   canned");
         * - the words after "with" state that a part of the product is frozen or cooked, and this food is not in
         *   that form ([isNotIn]: "Rice with frozen vegetables" for "Rice, dry").
         */
        fun contradicts(
            text: Split, formWords: Set<String> = emptySet(), added: Set<String> = emptySet(), notForms: Set<String> = emptySet(),
        ): Boolean =
            negated.any { it in text.words || it in formWords || it in added } || isNegatedBy(text) ||
                (negatedForms.isNotEmpty() && formsIn(text.words + formWords).any(negatedForms::contains)) ||
                text.words.any { it in stateWords && it !in vocabulary } ||
                text.words.any { word -> notIn[word]?.any { says(it) || it in required } == true } ||
                notForms.any { says(it) || it in required } ||
                formsIn(text.words + formWords).let { shown -> packages.any { it in shown && !says(it) && packages.any(::says) } } ||
                formsIn(added).any { it in alwaysStated && isNotIn(it) }

        /** True when the words of this food state the [form]. */
        fun says(form: String): Boolean = form in stated

        /**
         * True when this food states the [form]: with its words, with the category of the canned foods for "canned",
         * with days for the freezer only for "frozen", or with the category of the leftovers for "cooked".
         */
        fun states(form: String): Boolean = says(form) ||
            (form == CANNED && food.category == Category.CANNED) ||
            (form == FROZEN && food.days.keys == setOf(StorageKind.FREEZER)) ||
            (form == COOKED && food.category == Category.LEFTOVERS)

        /**
         * True when a product in the [form] is not this food (step 5 of the rule). The food does not state the form,
         * and one of these is true: the form is "frozen" or "cooked"; the food states a different form, or that it
         * is fresh or raw; the food has days for the fridge.
         */
        fun isNotIn(form: String): Boolean {
            if (states(form)) return false
            val otherForm = stated.any { it in exclusive && it != form }
            return form in alwaysStated || otherForm || vocabulary.any(freshWords::contains) || StorageKind.FRIDGE in food.days
        }
    }

    /** The parsed foods of one table, and the terms of all of them. */
    private class Parsed(val table: FoodTable, val entries: List<Entry>) {
        val terms: Set<Set<String>> = entries.flatMapTo(LinkedHashSet()) { it.terms }

        /** The nouns of the names of the foods ([Entry.nouns]). Each of them is the name of a product. */
        val nameWords: Set<String> = entries.flatMapTo(HashSet()) { it.nouns }

        /**
         * The terms of two or more words, each with the order of its words in the names and the aliases that give
         * it ([inOrder]). A name of a food with more than one part ("Soup, stews") has no order.
         */
        val spellings: Map<Set<String>, List<List<String>>> = entries
            .flatMap { entry -> (listOf(entry.food.name).filter { nameParts.find(it) == null } + entry.food.aliases) }
            .map { text -> split(text).words.let { kept -> kept to words(text).map(::word).filter { it in kept }.distinct() } }
            .filter { (term, order) -> term.size > 1 && order.size == term.size }
            .groupBy({ it.first }, { it.second })
    }

    /** The parsed foods of the table of the last call. The app has one table, so a name edit does not parse it again. */
    @Volatile
    private var parsed: Parsed? = null

    /**
     * The parsed foods of the table. The result for a table with foods stays for the next calls with that table. A
     * table with no foods is the table that the screens have before the app read the table: its result does not
     * stay, so it does not take the place of the result for the table of the app.
     */
    private fun parsed(foods: FoodTable): Parsed {
        parsed?.takeIf { it.table === foods }?.let { return it }
        val result = Parsed(foods, foods.foods.map(::Entry))
        if (foods.foods.isNotEmpty()) parsed = result
        return result
    }

    /**
     * Parses the foods of the table for the rule, and keeps the result for the next calls with this table. The app
     * calls it one time where it reads the table, not on the main thread. If not, the first name edit parses the
     * table on the main thread. The function is safe from each thread, and a second call with the same table does
     * nothing.
     */
    fun prepare(foods: FoodTable) {
        parsed(foods)
    }

    /** True when the rule has the parsed foods of this table ([prepare]). */
    internal fun isPrepared(foods: FoodTable): Boolean = parsed?.table === foods

    /**
     * True when the [alias] of the form [from] fits the form [to] also (step 7 of the rule): one of its words is in
     * the description of the second form, or the subtitle of the second form is an open list that gives kinds of the
     * first form, and none of its words is in the description of the first form only. The words of the terms that
     * the two forms have do not count.
     */
    private fun fits(alias: Set<String>, from: Entry, to: Entry): Boolean {
        val shared = from.terms.filter { it in to.terms }.flatMapTo(HashSet()) { it }
        val own = alias - shared
        return alias !in to.terms && (own.any(to.description::contains) || to.givesKindsOf(from)) &&
            own.none { it in from.description && it !in to.description }
    }

    /**
     * The described words of the forms [first] and [second], with the words of the aliases that fit the two (step 7).
     * The form [first] is the result that the words must select: the words that only a tag one level up gives are
     * not its described words (step 2).
     */
    private fun describedWords(product: Evidence, first: Entry, second: Entry): Pair<Set<String>, Set<String>> {
        val words = product.words
        fun fitting(from: Entry, to: Entry) = from.aliasesIn(words).filter { alias -> fits(alias, from, to) }
        val ofBoth = (fitting(first, second) + fitting(second, first)).flatMapTo(HashSet()) { it }
        // A word that only a tag one level up gives, and that the two forms have, says nothing about the two.
        val ofTagOneLevelUp = product.weak.filterTo(HashSet()) { it in first.vocabulary && it in second.vocabulary }
        return (first.described(product, selecting = true) - ofTagOneLevelUp + ofBoth) to (second.described(product) - ofTagOneLevelUp + ofBoth)
    }

    /** True when the words of the [product] select the form [first] and not the form [second] (step 8). */
    private fun selects(product: Evidence, first: Entry, second: Entry): Boolean {
        val (described, other) = describedWords(product, first, second)
        if (described.size <= other.size || !described.containsAll(other)) return false
        val otherHasAlias = second.aliasesIn(product.words).any { it !in first.terms }
        return !otherHasAlias || first.description.any { it in first.selecting(product) && it !in other }
    }

    /** True when the described words of the form [second] are a part of those of the form [first] (step 9). */
    private fun covers(product: Evidence, first: Entry, second: Entry): Boolean {
        val (described, other) = describedWords(product, first, second)
        return described.containsAll(other)
    }

    /** The [terms] that are in the [words], but not a term that is a part of a longer one of them (step 3). */
    private fun heads(words: Set<String>, terms: Set<Set<String>>): List<Set<String>> {
        val inWords = terms.filter(words::containsAll)
        return inWords.filter { term -> inWords.none { it.size > term.size && it.containsAll(term) } }
    }

    /**
     * The forms of the head terms in the [words], or null when there is no head term, or when two head terms have
     * different forms (step 4). The [terms] are the terms of the [permitted] foods.
     */
    private fun forms(words: Set<String>, terms: Set<Set<String>>, permitted: List<Entry>): List<Entry>? {
        val heads = heads(words, terms)
        val forms = heads.map { head ->
            val owners = permitted.filter { head in it.terms }
            permitted.filter { entry ->
                owners.any { owner -> owner.name == entry.name || owner.terms.any { it in entry.terms && words.containsAll(it) } }
            }
        }.distinct().singleOrNull() ?: return null
        fun partOf(head: Set<String>, term: Set<String>) = term.size < head.size && head.containsAll(term)
        // The foods that the words of a head term state.
        val stated = permitted.filter { entry ->
            entry !in forms && heads.any { head -> entry.vocabulary.containsAll(head) && entry.terms.any { partOf(head, it) } }
        }
        // The terms of the foods that the food of an alias only gives as an example.
        val examples = heads.flatMapTo(HashSet()) { head ->
            forms.filter { head in it.aliases && it.name != head }.flatMap { owner ->
                terms.filter { term ->
                    partOf(head, term) && term !in owner.terms && owner.description.containsAll(term) && term.none(owner.name::contains)
                }
            }
        }
        if (stated.isEmpty() && examples.isEmpty()) return forms
        return permitted.filter { entry -> entry in forms || entry in stated || entry.terms.any(examples::contains) }
    }

    /**
     * True when the food [entry] has a term in the [tag] and has each word of the tag: the tag is clear for the food.
     * The term is a complete name or alias, so one general word of a longer name does not make a tag clear.
     */
    private fun names(tag: Split, entry: Entry): Boolean =
        entry.terms.any(tag.words::containsAll) && entry.vocabulary.containsAll(tag.words - glue)

    /**
     * A specific tag of a product as a text for the terms.
     *
     * @property completed True for a tag together with the word of a form tag.
     */
    private class TagText(val text: Split, val completed: Boolean)

    /**
     * The specific tags of a product for the [terms]. A specific tag and a form word that together are all the words
     * of a term are one more text (step 2 of the rule).
     */
    private fun texts(tags: Tags, terms: Set<Set<String>>): List<TagText> = tags.specific.flatMap { tag ->
        listOf(TagText(tag, false)) + (tags.formWords - tag.words)
            .map { tag + Split(setOf(it), emptySet(), emptySet()) }
            .filter { it.words in terms }
            .map { TagText(it, true) }
    }

    /** The words of a tag for a group of products: "en:chips-and-fries", "en:fermented-milk-products", "en:fermented-foods". */
    private val groupWords = setOf("and", "product", "food")

    /**
     * True when the [tag] is not a tag for a food that is different from the [forms] of the [product] (step 2 of the
     * rule). It is one level up from them, or it is for a food that the product cannot be:
     * - the tag has a word for a group of products ([groupWords]); or
     * - a form has each head term of the tag in its description ("en:butters" for "Ghee"); or
     * - each food that the tag is clear for has a term of the forms, which is in the words, in its own words
     *   ("en:fatty-fishes" for a tuna), or is not in a form that the tags of the product state (step 5: "en:mangoes"
     *   names the fresh mango, and a product with "en:canned-foods" is not that food). A form that only the name
     *   states does not count: "Dried Raisins" with "en:grapes" and no tag for a dried product stays a conflict.
     *
     * The [terms] give the head terms of the tag, and the [foods] are the foods that the tag can be clear for.
     */
    private fun isLevelUp(tag: Split, forms: List<Entry>, product: Evidence, terms: Set<Set<String>>, foods: List<Entry>): Boolean {
        if (tag.words.any(groupWords::contains)) return true
        if (heads(tag.words, terms).all { term -> forms.any { it.description.containsAll(term) } }) return true
        val own = forms.flatMap { it.terms }.filter(product.words::containsAll)
        val named = foods.filter { it !in forms && !it.homePrepared && names(tag, it) }
        return named.isNotEmpty() && named.all { food -> own.any(food.vocabulary::containsAll) || product.tagForms.any(food::isNotIn) }
    }

    /**
     * The foods that a specific tag gives although they are not in the category of the tags (step 1 of the rule).
     * A tag gives the foods that it is clear for, when no food of the category has a term in it. The order of the
     * tags has no effect.
     *
     * The tag gives all the foods that it is clear for, or none of them, so that these conditions do not select a
     * form. It gives none when one of the foods:
     * - is not permitted outside the category ([permitted]);
     * - is not in a form that the tags state (step 5): "en:mangoes" with "en:canned-foods" is not the fresh mango;
     * - has words that state that it is frozen or canned, and the form tags, the tag, and the [name] do not state
     *   that form. The taxonomy has a form tag for the frozen and for the canned products: "en:fries" with no
     *   "en:frozen-foods" is not the frozen fries;
     * - has a subtitle, and the name has no term of the food, and the name, the tag, and the form tags state no word
     *   of the subtitle: "en:dips" for a name in a different language is not "Dips, sour cream based". The words
     *   that are true for each product with a barcode do not count ([packageWords]). This is for a tag that has the
     *   name of the food, which the subtitle makes smaller. A tag that has an alias of the food names the food
     *   itself: "en:frozen-fried-potatoes" is the alias "frozen fried potatoes" of the frozen potato products.
     *
     * The [inCategory] foods are the foods of the category of the tags, and the [rest] are the other foods of the
     * table. A food that a person makes at home is not a food of a tag.
     */
    private fun outside(
        texts: List<TagText>, tags: Tags, name: Split, inCategory: List<Entry>, rest: List<Entry>, permitted: (Food) -> Boolean,
    ): Set<Entry> = texts.flatMapTo(LinkedHashSet()) { tag ->
        if (inCategory.any { entry -> entry.terms.any(tag.text.words::containsAll) }) return@flatMapTo emptyList()
        val named = rest.filter { !it.homePrepared && names(tag.text, it) }
        val product = Evidence(name + tag.text, tags)
        val notGiven = named.any { entry ->
            !permitted(entry.food) || product.exclusiveForms.any(entry::isNotIn) ||
                formsOfTags.any { entry.says(it) && it !in product.forms } ||
                (entry.terms.none(name.words::containsAll) && entry.aliases.none(tag.text.words::containsAll) &&
                    (entry.subtitleWords - packageWords).let { kind -> kind.isNotEmpty() && kind.none(product.describing::contains) })
        }
        if (notGiven) emptyList() else named
    }

    /**
     * The words of the [name] and of the tags that are about the food of the product, or null when the name and the
     * tags conflict (step 2 of the rule). The [texts] are the specific tags, and [all] has all the foods of the table.
     */
    private fun withTags(
        name: Split, tags: Tags, texts: List<TagText>, terms: Set<Set<String>>, permitted: List<Entry>, all: Parsed,
    ): Evidence? {
        val naming = texts.filter { tag -> terms.any(tag.text.words::containsAll) }
        val (clearTexts, otherTexts) = naming.partition { tag -> permitted.any { names(tag.text, it) } }
        val clear = clearTexts.map { it.text }
        val others = otherTexts.map { it.text }
        // A tag that is clear for a food that is not permitted, and that has no term of a permitted food.
        val foreign = texts.map { it.text }.filter { tag ->
            terms.none(tag.words::containsAll) && all.entries.any { it !in permitted && !it.homePrepared && names(tag, it) }
        }
        fun levelUp(tag: Split, forms: List<Entry>, text: Split): Boolean {
            val product = Evidence(text, tags)
            return if (tag in foreign) isLevelUp(tag, forms, product, all.terms, all.entries) else isLevelUp(tag, forms, product, terms, permitted)
        }
        // The name gives the food. With no term in the name, the clear tags give it: each of them is about one food, or one level up.
        val named = terms.any(name.words::containsAll)
        if (!named && clear.isEmpty()) return Evidence(name, tags)
        val giving = if (named) emptyList() else clear.filter { tag ->
            val text = name + tag
            val forms = forms(text.words, terms, permitted) ?: return@filter false
            clear.all { other -> other === tag || forms(text.words + other.words, terms, permitted) != null || levelUp(other, forms, text) }
        }
        if (!named && giving.isEmpty()) return null
        val base = giving.fold(name, Split::plus)
        val forms = forms(base.words, terms, permitted) ?: return null
        val about = clear.filter { tag -> forms(base.words + tag.words, terms, permitted) != null }
        // A clear tag that is not about the food, and not one level up, names a different food.
        val apart = clear.filter { it !in about && !levelUp(it, forms, base) }
        // The name decides between the tags when one clear tag is about its food. If not, a tag for a different food gives no food.
        val agreed = named && about.isNotEmpty()
        if (!agreed && (apart.isNotEmpty() || foreign.any { !levelUp(it, forms, base) })) return null
        val text = about.fold(base, Split::plus)
        val heads = heads(text.words, terms)
        val (same, different) = others.partition { tag -> heads(text.words + tag.words, terms) == heads }
        // A tag that is not clear names a different food, and the name does not decide. A tag for a group of products names no food.
        if (!named && different.any { tag -> tag.words.none(groupWords::contains) }) return null
        // A tag that does not have a head term of the name, or of the tag that gives the food, is one level up.
        val given = heads(base.words, terms)
        val (exact, oneLevelUp) = (about + same).partition { tag -> given.any(tag.words::containsAll) }
        val weak = oneLevelUp.flatMapTo(HashSet()) { it.words } - base.words - exact.flatMapTo(HashSet()) { it.words }
        // Two tags give the food, and no one of them has the words of the others: it is not known which is one level up.
        val oneHasAll = giving.isEmpty() || giving.any { tag -> giving.all { tag.words.containsAll(it.words) } }
        val ofSomeTags = if (oneHasAll) emptySet() else
            giving.flatMapTo(HashSet()) { it.words } - giving.map { it.words }.reduce { shared, words -> shared.intersect(words) } - name.words
        val completed = clearTexts.any { it.completed && it.text in giving }
        return Evidence(same.fold(text, Split::plus), tags, weak + ofSomeTags, completed)
    }

    /**
     * True when a word of the [product] that the [form] does not have is in the name of a second food, and that name
     * has a word of the name of the form, or of a term of the form that is in the words (step 10). A word of the
     * [name] of the product in the subtitle of the second food is such a word also, if the product can be that food
     * in its form (step 5): "mango" in "Fruits, dried (raisins, apricots, mangoes)" is not against the canned fruit
     * for a mango in a can. The [forms] are compared in step
     * 8, and a food with a term that is a part of one of the [heads] in step 3, and not here.
     */
    private fun namesSecondFood(
        name: Split, product: Evidence, form: Entry, forms: List<Entry>, heads: List<Set<String>>, all: List<Entry>,
    ): Boolean {
        val words = product.words
        val own = (form.name + form.terms.filter(words::containsAll).flatMapTo(HashSet()) { it }) - glue
        fun isAgainst(word: String) = word !in form.vocabulary && word !in glue
        return all.any { other ->
            other.name != form.name && other !in forms && other.name.any(own::contains) &&
                (other.name.any { it in words && isAgainst(it) } ||
                    (product.exclusiveForms.none(other::isNotIn) && other.subtitleWords.any { it in name.words && isAgainst(it) })) &&
                other.terms.none { term -> heads.any { head -> term.size < head.size && head.containsAll(term) } }
        }
    }

    /**
     * True when the words of the [product] are against each other in the form that they state (step 2). The product
     * then gets no food and no list:
     * - the name or a specific tag has a word for a state ("fresh", "chilled", "refrigerated", "raw"), and the
     *   product states a form that such a product is not in ([notIn]: "Fresh Milk" with "en:uht-milks");
     * - a phrase of the name says that the product is not in a form that the product states ([Name.notForms]:
     *   "Lentils in Brine" with "en:dried-lentils");
     * - the name states a form and negates it ("Frozen Pizza Not Frozen"). A word that a name has and also negates
     *   says nothing about a food, but for a form it shows a name that is not clear;
     * - the name negates a form that the tags state, in each form of the verb ([formsNegatedBy]: "Pizza Not Frozen"
     *   and "Pizza without freezing" with "en:frozen-foods");
     * - the name states two packages ([packages]: "Canned Tuna in a Pouch").
     */
    private fun formsConflict(name: Name, product: Evidence, tags: Tags?): Boolean {
        val text = name.text
        val shown = text.words + tags?.specific.orEmpty().flatMap { it.words }
        val negated = formsNegatedBy(text.negated + text.neutral)
        return shown.any { word -> notIn[word]?.any(product.forms::contains) == true } ||
            name.notForms.any(product.forms::contains) ||
            negated.any(formsIn(text.words + text.neutral)::contains) ||
            (tags != null && negated.any(tags.forms::contains)) ||
            formsIn(text.words).count { it in packages } > 1
    }

    /**
     * True when the [name] and a specific tag that has one of the [terms] are against each other in a word (step 2):
     * the name negates a word of the tag ("Unpasteurised Crab Meat" with "en:pasteurized-crab-meats"), or the tag
     * negates a word of the name. Two tags can be against each other, because a tag has its parents in the taxonomy
     * ("en:non-alcoholic-beers" and "en:alcoholic-beverages"): that is not a conflict.
     */
    private fun wordsConflict(name: Split, tags: Tags, terms: Set<Set<String>>): Boolean {
        val negated = name.negated + name.neutral
        return tags.specific.any { tag ->
            terms.any(tag.words::containsAll) && (tag.words.any(negated::contains) || tag.negated.any(name.words::contains))
        }
    }

    /** True for a word for a product that is in place of a food ([substitutes] and [substituteStarts]). */
    private fun isSubstitute(word: String): Boolean = word in substitutes || substituteStarts.any(word::startsWith)

    /**
     * True when a word for a preparation or for a substitute is against the [result] (step 11): the result does not
     * have the word, and the word is in the words of the [product], or in a specific tag that has a term of the
     * result. A word for a form ("dried") is not against a result that states the form with a different word ("dry").
     */
    private fun isOtherPreparation(product: Evidence, tags: Tags?, result: Entry): Boolean {
        // A tag for the products that are made from a food has a word for a group: "en:tofu-based-products". The tag
        // "en:tofu" is a tag for the tofu itself, and the name decides between that food and the result (step 2).
        val ofGroups = tags?.specific.orEmpty().filter { tag -> tag.words.any { it in groupWords || it == BASED } }.flatMap { it.words }
        val ofAllTags = tags?.specific.orEmpty().flatMap { it.words }
        val ofTags = tags?.specific.orEmpty().filter { tag -> result.terms.any(tag.words::containsAll) }.flatMap { it.words }
        val shown = product.words + ofTags
        val animal = result.food.category in animalFoods
        return isCutAway(product, tags, result) || shown.any { word ->
            (word in preparations || isSubstitute(word)) && word !in result.vocabulary && formsIn(setOf(word)).none(result::says)
        } || substitutePhrases.any { shown.containsAll(it) && !result.vocabulary.containsAll(it) } ||
            // A tag for a product that is made from tofu or seitan, or that is vegan, is against a food that is not.
            (product.words + ofGroups).any { it in substituteBases && it !in result.vocabulary } ||
            (animal && ofAllTags.any { word -> substituteStarts.any(word::startsWith) && word !in result.vocabulary })
    }

    /**
     * True when a word for a cut is against the [result] (step 11, [cuts]): the word is in the words of the
     * [product], or in a specific tag that has a term of the result, and the result does not have it. A cut does not
     * change a food in a form that keeps, and a food that a shop or a factory prepared.
     */
    private fun isCutAway(product: Evidence, tags: Tags?, result: Entry): Boolean {
        if (keptForms.any(result::states) || result.vocabulary.any(preparedWords::contains)) return false
        val ofTags = tags?.specific.orEmpty().filter { tag -> result.terms.any(tag.words::containsAll) }.flatMap { it.words }
        return (product.words + ofTags).any { word ->
            word in cuts && word !in result.vocabulary && (word != PEELED || result.food.category == Category.PRODUCE)
        }
    }

    /**
     * True when a word of the [name] after the head terms names a product that the [form] is not (step 10): "soup"
     * in "Chicken Soup", "salad" in "Smoked Salmon Salad", "jam" in "Apple Jam", and "chips" in "Apple Chips". The
     * [heads] are the head terms in the words of the product (step 3). In an English name, the last noun gives the
     * product, and the words before it give its kind or its taste. Thus a word before the last word of a head term
     * is not against the form ("Strawberry Yogurt"), and a word after it is. The word is a
     * word for a product that is made from a food ([kinds]), or the noun of the name of a food of the table
     * ([Entry.nouns]), and the form does not have it. An alias of a food is not such a word: after the name of
     * a product, it is often a thing that the product has on it or in it ("Pizza Mozzarella"). A word that is a
     * name for each product of the category is not such a word: a word of
     * [generic], and a word of a tag that gives the category ("fish" in "Tuna Fish" with "en:fishes"). A name with
     * no word of a head term gives nothing here: the tags gave the food.
     *
     * A word for such a product after "in" or after "with" is against the form also: the product is then a food in
     * a sauce, or a dish ("Chicken Breasts in Tomato Sauce", "Hot Dogs with Tomato Soup"). A liquid that a food is
     * packed in is not a sauce and not a dish ([liquids]: "Peaches in Syrup", "Tuna in Brine").
     */
    private fun namesOtherProduct(name: Name, heads: List<Set<String>>, tags: Tags?, form: Entry, all: Parsed): Boolean {
        if ((name.within + name.added).any { it in kinds && it !in liquids && it !in form.vocabulary }) return true
        val last = name.main.indexOfLast { word -> heads.any { word in it } }
        if (last < 0) return false
        val ofCategory = categoryWords(tags)
        return name.main.drop(last + 1).any { word ->
            word !in form.vocabulary && word !in glue && word !in generic && word !in ofCategory && (word in kinds || word in all.nameWords)
        }
    }

    /** The words of the tags that give the category: "fish" of "en:fishes". Each product of the category has that name. */
    private fun categoryWords(tags: Tags?): Set<String> = tags?.all.orEmpty().filter { !it.second }.flatMapTo(HashSet()) { it.first.words }

    /** What [identified] found: one food, or the foods that the person selects from. */
    private sealed interface Found {
        class One(val entry: Entry) : Found

        class Several(val entries: List<Entry>) : Found
    }

    /** The food of [Found.One], or null. */
    private val Found?.one: Entry? get() = (this as? Found.One)?.entry

    /**
     * How [identified] uses the evidence of a product.
     *
     * @property strict When false, the product does not need to state the forms that the result requires (step 9),
     *   and the label of a food does not need to state them: the person selected the food before, and saw it.
     * @property scanned When true, the product has a barcode, and it is not a food that a person makes at home (step 5).
     * @property confirm When true, one food that the words identify, and that requires a form that the product does
     *   not state, is a list of one food (step 15). When false, it is nothing.
     * @property byName When true, the product has tags, and the result is a food by itself only when the name
     *   identifies it (step 16).
     */
    private class Mode(val strict: Boolean = true, val scanned: Boolean = false, val confirm: Boolean = false, val byName: Boolean = false)

    /**
     * How the name of a product with tags identifies a food (step 16 of the rule). The tags only refine: they select
     * a form, they are against a food, and they remove a food. They do not give a food that the name does not name.
     *
     * @property words The words of the product: those of the name, and those of the tags that are about the food.
     * @property fitted The forms of the head terms in the words of the name alone (step 4 of the rule), or null when
     *   the name has no head term, or has two head terms with different forms.
     */
    private class ByName(val name: Name, val words: Set<String>, tags: Tags?, val all: Parsed, val fitted: List<Entry>?) {
        private val inName = name.main.toSet()
        private val last = name.main.lastOrNull()
        private val ofCategory = categoryWords(tags)

        /** The terms of all the foods that are in the words of the name. */
        private val terms: List<Set<String>> = all.terms.filter { it !in name.text.reversed && inName.containsAll(it) }

        /**
         * True when the name identifies the [form]. One of these is necessary:
         * - The form is one of the forms of the head terms in the words of the name ([fitted]). The name fits these
         *   foods, and the tags select one of them: "Smoked Salmon" names each smoked fish, and "Whole Milk" names
         *   each food "Milk".
         * - A term of the form is in the words of the product, and the name has each of its words that is not a
         *   word for a form or a state ("pizza" of "Frozen pizza", and "peas" of the alias "frozen peas": the tags
         *   can state the form). The name must not have a longer term of a different food with these words, if the
         *   form does not have the words of that term: "Peanut Butter" does not name the butter.
         */
        fun names(form: Entry): Boolean = fitted?.contains(form) == true || form.terms.any { term ->
            val core = term - formVocabulary
            core.isNotEmpty() && inName.containsAll(core) && words.containsAll(term) && term !in name.text.reversed &&
                terms.none { longer ->
                    longer.size > core.size && longer.containsAll(core) && !form.vocabulary.containsAll(longer) &&
                        all.entries.none { it.name == form.name && longer in it.terms }
                }
        }

        /**
         * True when the name names a product that the [form] is not, for a form that the name does not identify:
         * the name has a word for a product that is made from a food ([kinds]: "Tomato soup", "Chocolate cake"), or
         * its last word, the noun of an English name, is a word of a term of a different food, or the noun of the
         * name of a food. The form does not have that word. Then the tags are not about the product of the name, and
         * there is no food and no list. A name that is a brand, or that is in a language that the table does not
         * know, names no product here ("Honey Nut Cheerios", "Wiener Würstchen").
         */
        fun namesOther(form: Entry): Boolean {
            if (name.main.any { it in kinds && it !in form.vocabulary }) return true
            val noun = last?.takeIf { it !in form.vocabulary } ?: return false
            return noun in all.nameWords || terms.any { noun in it && !form.vocabulary.containsAll(it) }
        }

        /**
         * True when the name gives the [form] with no doubt. One of these makes a doubt, and the form is then not a
         * food by itself:
         * - The last word of the name is after the terms, and the app does not know it. In an English name the last
         *   word is the noun: "Kiev" in "Chicken Kiev" can be a different product. The app knows a word that the
         *   form has, a word of a term in the name ("Pizza Mozzarella"), a word for a cut, a piece, a form, a
         *   package, a size, or a quality ([knownWords]), a word that each product of the category has, a number,
         *   and a unit.
         * - The words after "with" have a term of a food that the form does not have in its words: "Tuna with
         *   Beans" is a product of two foods.
         */
        fun isSure(form: Entry): Boolean {
            val second = all.terms.any { name.added.containsAll(it) && !form.vocabulary.containsAll(it) }
            val known = last == null || last in form.vocabulary || last in knownWords || last in ofCategory ||
                last.any(Char::isDigit) || terms.any { last in it }
            return known && !second
        }
    }

    /**
     * The words for a size or a quality of a product. After the name of a food, such a word is not the noun of a
     * different product: "Eggs Large", "Almonds, whole", "Cheddar Mature". The list is open.
     */
    private val plainWords = setOf(
        "whole", "large", "medium", "small", "mini", "big", "jumbo", "extra", "xl", "xxl", "original", "classic", "traditional",
        "organic", "natural", "plain", "pure", "mild", "mature", "strong", "light", "family", "value",
    )

    /** The words at the end of a product name that name no different product ([ByName.isSure]). */
    private val knownWords: Set<String> by lazy {
        glue + generic + cuts + pieces + units + formVocabulary + packageWords + shopWords + plainWords.mapTo(HashSet(), ::word)
    }

    /**
     * The food that the words of the [name] and of the [tags] identify among the [permitted] foods, the foods that
     * the person selects from (steps 13 and 15 of the rule), or null. The [others] are the foods that cannot be the
     * result, and [all] has all the foods of the table. The [outside] foods are the permitted foods that are not in
     * the category of the tags, and the [texts] are the specific tags. The [mode] says how the evidence is used.
     */
    private fun identified(
        name: Name, tags: Tags?, all: Parsed, permitted: List<Entry>, others: List<Entry>,
        outside: Set<Entry> = emptySet(), texts: List<TagText> = emptyList(), mode: Mode = Mode(scanned = tags != null),
    ): Found? {
        // A term that the name has with its words in a different order is not a term in the words (step 3).
        val terms = (if (permitted === all.entries) all.terms else permitted.flatMapTo(LinkedHashSet()) { it.terms }) - name.text.reversed
        val product = if (tags == null) Evidence(name.text) else withTags(name.text, tags, texts, terms, permitted, all) ?: return null
        val words = product.words
        // The words are against each other (step 2). This is before a food and before a list.
        if (words.isEmpty() || formsConflict(name, product, tags) || (tags != null && wordsConflict(name.text, tags, terms))) return null
        val heads = heads(words, terms)
        val forms = forms(words, terms, permitted) ?: return null
        // A food that is not permitted has a longer term in the words: the words name that food (step 3).
        val longer = others.any { other ->
            other.terms.any { term -> words.containsAll(term) && heads.any { it.size < term.size && term.containsAll(it) } }
        }
        if (longer) return null
        // A food with less evidence than a food of the name: the name must not have a term of a second food (step 2).
        val main = name.main.toSet()
        val second = (product.completed || forms.any { it in outside }) && all.entries.any { other ->
            other !in forms && other.terms.any { term -> main.containsAll(term) && forms.none { it.vocabulary.containsAll(term) } }
        }
        if (second) return null
        // An alias in the words names a kind of the food. A form with the same name that does not have the alias, and that the
        // alias does not fit, is a different kind (step 4). Each term in the words counts, also a term that is a part of a longer
        // one ("mince" in "steak mince").
        val inWords = terms.filter(words::containsAll)
        fun isOtherKind(form: Entry): Boolean = inWords.any { kind ->
            val owners = forms.filter { kind in it.terms && it.name == form.name }
            owners.isNotEmpty() && form !in owners && !form.vocabulary.containsAll(kind) &&
                form.terms.none { it.size < kind.size && kind.containsAll(it) } && owners.none { fits(kind, it, form) }
        }
        // A scanned product is not a food that a person makes at home (step 5).
        val (contradicted, open) = forms.partition { form ->
            form.contradicts(product.text, product.formWords, name.added, name.notForms) || (mode.scanned && form.homePrepared) ||
                isOtherKind(form)
        }
        // A form that the product is not in. The result needs no more words than this form, if its words state the form of the product.
        val (inOtherForm, inForm) = open.partition { form -> product.exclusiveForms.any(form::isNotIn) }
        // The words that are against one food (steps 10, 11, and 12).
        fun isAgainst(form: Entry): Boolean {
            if (isOtherPreparation(product, tags, form) || namesOtherProduct(name, heads, tags, form, all)) return true
            // A name with "or" gives the kinds of the food. The product has a word of one of them (step 12).
            if ("or" in words(form.food.name) && (form.name - glue).none(words::contains)) return true
            return namesSecondFood(name.text, product, form, forms, heads, permitted + others)
        }
        // A form that a word is against is not the result, and it is not in a list. The result has its described words (step 9).
        val (against, possible) = inForm.partition(::isAgainst)
        val rivals = contradicted + inOtherForm + against + others.filter { other -> heads.any(other.terms::contains) }
        // A form that a word for a cut is against. A food that the cut does not change does not have the word, so it
        // is not the result only because the cut is against the other form: the words must select it (step 11).
        val cutAway = against.filter { isCutAway(product, tags, it) }
        // A form that a negated word of the product is against. The result negates that word also, or the words select it.
        val negatedAway = contradicted.filter { it.isNegatedBy(product.text) }
        // The name of a scanned product is a term of a food, and no one of the foods has a term in the words with the words of the name (step 2).
        fun isDifferent(found: List<Entry>): Boolean = tags != null && all.terms.any { it == name.text.words } &&
            found.none { form -> form.terms.any { it.containsAll(name.text.words) && words.containsAll(it) } }
        // The name of a product with tags must identify the food (step 16).
        val byName = if (mode.byName) ByName(name, words, tags, all, forms(name.main.toSet(), terms, permitted)) else null
        val result = possible.firstOrNull { form ->
            possible.all { it === form || selects(product, form, it) } &&
                negatedAway.all { other -> form.negated.any(product.text.negated::contains) || selects(product, form, other) } &&
                cutAway.all { other -> selects(product, form, other) } &&
                inOtherForm.all { other -> selects(product, form, other) || product.exclusiveForms.any { other.isNotIn(it) && form.says(it) } } &&
                rivals.all { covers(product, form, it) }
        }
        // The label of a food shows its name and its subtitle. The person can select a food from a list only when the label
        // states each form that the food requires and that the product does not state (steps 13 and 15).
        fun isShown(form: Entry): Boolean = !mode.strict || form.worded.containsAll(form.required - product.forms)
        if (result != null) {
            if (isDifferent(listOf(result))) return null
            // The product states each form that the result requires (step 9). If only the form is missing, and the label of
            // the food states it, the person confirms the form (step 15).
            val stated = !mode.strict || product.forms.containsAll(result.required)
            if (!stated && !(mode.confirm && isShown(result))) return null
            if (byName != null) {
                // The tags gave the food, and the name does not name it: the person confirms it, if the name names no
                // different product (step 16).
                if (!byName.names(result)) return if (byName.namesOther(result)) null else Found.Several(listOf(result))
                if (!byName.isSure(result)) return Found.Several(listOf(result))
            }
            return if (stated) Found.One(result) else Found.Several(listOf(result))
        }
        // The words select no form. The foods that the words fit equally are a choice for the person (step 13).
        val equal = possible.filter { form ->
            possible.none { it !== form && selects(product, it, form) } && rivals.all { covers(product, form, it) } && isShown(form)
        }
        if (equal.size !in MIN_FORMS..MAX_FORMS || isDifferent(equal)) return null
        // The tags gave the foods of the list, and the name names a different product: no list (step 16).
        if (byName != null && equal.none(byName::names) && equal.any(byName::namesOther)) return null
        // Two of the foods each have a word of their description that the other does not have: the words of the product
        // state two forms that are not one food (step 13).
        val apart = equal.any { form ->
            equal.any { other ->
                val own = describedWords(product, form, other).first
                val theirs = describedWords(product, other, form).first
                other !== form && own.any { it in form.description && it !in theirs } && theirs.any { it in other.description && it !in own }
            }
        }
        return if (apart) null else Found.Several(all.entries.filter(equal::contains))
    }

    /** The smallest number of foods in a list of forms that the words fit equally. */
    private const val MIN_FORMS = 2

    /** The largest number of foods in a list of forms. With more foods, the list of suggestions is the better tool. */
    const val MAX_FORMS = 4

    /** The result of [identified] as the result of a match. */
    private fun choice(found: Found?): FoodChoice = when (found) {
        is Found.One -> FoodChoice.One(found.entry.food)
        is Found.Several -> FoodChoice.Forms(found.entries.map { it.food })
        null -> FoodChoice.None
    }

    /**
     * The food that a product name identifies in the category of its tags, or null. The comment of [FoodMatch] has
     * the rule. With no [category], the result is null: the name alone can be a food of a different kind ("Chicken
     * in Jelly Cat Food" is not chicken). The tags are not known here, so only the name gives words, and the foods
     * that a person makes at home are foods as the others are. A list of forms (step 13) is not a food: the result
     * is null. The app does not use this function. It is for the tests of the rule with one category.
     */
    fun find(productName: String, category: Category?, foods: FoodTable): Food? {
        if (category == null) return null
        val all = parsed(foods)
        val (permitted, others) = all.entries.partition { it.food.category == category }
        return identified(nameOf(productName, all), null, all, permitted, others).one?.food
    }

    /**
     * True when a product name says that a person made the food at home: it has a word of [homemadeWords], a word
     * that starts with one of [homemadeStarts], or the words of one of [homemadePhrases] one after the other
     * ("Mayonnaise maison", "Mayonesa hecha en casa", "Majonez domowy", "Majonäs hemgjord"). The words are compared
     * with no accents. The lists have the words of the larger European languages, and they are open: the app cannot
     * know the word of each language, and a name in a language that is not there gets the food of its tags.
     */
    private fun saysHomemade(productName: String): Boolean {
        val words = words(productName).map(::plain)
        return words.indices.any { index ->
            val word = words[index]
            word in homemadeWords || homemadeStarts.any(word::startsWith) ||
                homemadePhrases.any { phrase -> words.subList(index, minOf(words.size, index + phrase.size)) == phrase }
        }
    }

    /**
     * What the name and the [tags] of a scanned product give: one food, a list of forms, or nothing. This is the one
     * entry point for a scan. The comment of [FoodMatch] has the rule. The permitted foods are the foods of the
     * category of the tags ([ProductCategories.permits]) and the foods that a specific tag gives ([outside]). With
     * tags that give no category and no food, the result is nothing.
     *
     * A scanned product is not a food that a person makes at home ([Entry.homePrepared]): such a food is not the
     * result, and it is not in a list. A home word in the product name ("Home Chips") is not a word of the product.
     * A name that says "homemade" gets nothing ([saysHomemade]), and a name with a word for a leftover gets nothing
     * also ([leftoverWords]: "Leftover chicken meat"): no shop sells a leftover.
     *
     * With no tags, the name is the only evidence, and it never gives a food by itself (step 14 of the rule). The
     * result is a list or nothing. The list has the foods that the name fits equally among the foods of all
     * categories. When the name identifies one food, the list has that one food, and the person must still select
     * it. The name does not need to state a form that the food requires (step 9): the list shows the subtitle.
     *
     * With tags, the result is a food by itself only when the name identifies the food (step 16). The tags select
     * the form among the foods that the name fits, they are against a food, and they remove a food. A food that
     * only the tags give is a list of that one food, and the person confirms it. One food that requires a form
     * that the product does not state is a list of that one food also, if the name or the subtitle of the food
     * states the form (step 15).
     *
     * The add form uses this function again after each change of the name, with the tags of the scan. It has no
     * second rule for a name that the person changed: a name that does not identify the food does not keep it.
     */
    fun find(productName: String, tags: List<String>, foods: FoodTable): FoodChoice {
        if (saysHomemade(productName) || words(productName).any { word(it) in leftoverWords }) return FoodChoice.None
        val all = parsed(foods)
        val name = nameOf(productName, all, homeWords)
        if (tags.isEmpty()) {
            // The words after "in" are the liquid or the sauce: "Chickpeas in Water" is not the water.
            if (heads(name.text.words, all.terms - name.text.reversed).none(name.main::containsAll)) return FoodChoice.None
            val mode = Mode(scanned = true, confirm = true)
            return when (val found = identified(name, null, all, all.entries, emptyList(), mode = mode)) {
                is Found.One -> FoodChoice.Forms(listOf(found.entry.food))
                else -> choice(found)
            }
        }
        // A package in the name comes before the broad tag of the canned foods: a tuna in a pouch has that tag also.
        val inOtherPackage = formsIn(name.text.words).any { it in packages && it != CANNED }
        val evidence = Tags(
            ProductCategories.named(tags).map { (text, specific) -> split(text) to specific }.filter { it.first.words.isNotEmpty() },
            ProductCategories.formWords(tags).filterNotTo(LinkedHashSet()) { inOtherPackage && it == CANNED },
        )
        val permits = ProductCategories.permits(tags)
        val (inCategory, rest) = all.entries.partition { permits != null && permits(it.food) }
        val texts = texts(evidence, all.terms)
        val outside = outside(texts, evidence, name.text, inCategory, rest, ProductCategories.permitsOutside(tags))
        if (inCategory.isEmpty() && outside.isEmpty()) return FoodChoice.None
        val (permitted, others) = rest.partition { it in outside }
        val mode = Mode(scanned = true, confirm = true, byName = true)
        return choice(identified(name, evidence, all, inCategory + permitted, others, outside, texts, mode))
    }

    /**
     * What a name gives when the person types it and selects no suggestion: one food, a list of forms, or nothing.
     * This is the one entry point for a typed name. The rule of [find] gives the result for the name, with the foods
     * of all categories as the permitted foods.
     * - One food: the words of the name are the words of the name of the food, or of one of its aliases, and the
     *   rule identifies the food ("Butter", "Yoghurt"). A name that does not state a form that the food requires
     *   gives no food (step 9 of the rule): "Lentils" is not "Lentils, dried", and "Dried lentils" is.
     * - A list of forms: the name fits several forms equally ("Egg", "Cheddar", "Smoked salmon"). The name can have
     *   more words than a name or an alias, because a list does not give a food by itself.
     * - Nothing: each other name.
     */
    fun named(name: String, foods: FoodTable): FoodChoice {
        val all = parsed(foods)
        val typed = nameOf(name, all)
        return when (val found = identified(typed, null, all, all.entries, emptyList())) {
            is Found.One -> {
                val isTerm = typed.added.isEmpty() && found.entry.terms.any { it == typed.text.words && it !in typed.text.reversed }
                if (isTerm) FoodChoice.One(found.entry.food) else FoodChoice.None
            }
            else -> choice(found)
        }
    }

    /**
     * The foods that the words of a text state, for the suggestions: a term of the food is in the words, each word
     * that is not a glue word is a word that the food has, and no word is against the food (step 5 of the rule).
     * "UHT milk" states the shelf-stable milk, "tea bags" the tea in bags, and "beef steak" the steaks of beef. A
     * word that the food does not have gives nothing: "milk chocolate" does not state the food "Milk". The foods are
     * in the order of the table.
     */
    fun stated(text: String, foods: FoodTable): List<Food> {
        val split = split(text)
        val words = split.words - glue
        if (words.isEmpty()) return emptyList()
        return parsed(foods).entries
            .filter { it.terms.any(split.words::containsAll) && it.vocabulary.containsAll(words) && !it.contradicts(split) }
            .map { it.food }
    }

    /**
     * True when a product keeps the [food] that the person selected from the suggestions after its name changes to
     * [name]. The words of the name must not contradict the food (step 5 of the rule of [FoodMatch]: "Eggs without
     * shell" for the eggs in the shell). Then one of these is necessary:
     * 1. the words of the name are the words of the name of the food, or of one of its aliases; or
     * 2. a term of a food of the table is in the name, and the rule of [find] gives the [food] for the name, with
     *    the foods of all categories as the permitted foods. The name does not need to state a form that the food
     *    requires (step 9): the person saw the subtitle of the food in the suggestion; or
     * 3. no term of a food of the table is in the name, and each word of the name is a word of the subtitle of the
     *    food that is not negated and not a glue word ("Halibut" for "Lean fish: cod, flounder, haddock, halibut").
     *
     * A name with no words keeps no food.
     */
    fun keeps(food: Food, name: String, foods: FoodTable): Boolean {
        val all = parsed(foods)
        val typed = nameOf(name, all)
        val words = typed.text.words
        if (words.isEmpty()) return false
        val own = all.entries.firstOrNull { it.food === food } ?: Entry(food)
        if (own.contradicts(typed.text, added = typed.added, notForms = typed.notForms)) return false
        if (typed.added.isEmpty() && own.terms.any { it == words && it !in typed.text.reversed }) return true
        if (all.terms.any(words::containsAll)) {
            return when (val found = identified(typed, null, all, all.entries, emptyList(), mode = Mode(strict = false))) {
                is Found.One -> found.entry.food.id == food.id
                is Found.Several -> found.entries.any { it.food.id == food.id }
                null -> false
            }
        }
        return typed.added.isEmpty() && own.subtitleWords.containsAll(words)
    }

    /**
     * True when the words of the [name] identify the [food]: the rule of [find] gives it for the name, with the foods
     * of all categories as the permitted foods. This is the condition for a food that the app gave, and that the
     * person did not select: the food stays only while the words give it. "Egg" does not give the eggs in the shell,
     * and "Cheddar" does not give the cheese in a block.
     */
    fun gives(food: Food, name: String, foods: FoodTable): Boolean {
        val all = parsed(foods)
        return identified(nameOf(name, all), null, all, all.entries, emptyList()).one?.food?.id == food.id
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
