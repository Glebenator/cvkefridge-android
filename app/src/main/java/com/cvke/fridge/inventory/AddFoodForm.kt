package com.cvke.fridge.inventory

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.lookup.FoodChoice
import com.cvke.fridge.lookup.ScanSource
import com.cvke.fridge.lookup.Scanned
import java.util.Locale

/** Why a name in a form is not good. */
enum class NameError { EMPTY, TOO_LONG, IN_USE }

/**
 * What the person typed and selected in the form that adds food. The form is one value, and each change of a field
 * gives a new value.
 *
 * @property foodId The food of the table of foods that gives the expiry estimate, or null.
 * @property foodChosen True when the person selected the food, from the suggestions or from the forms ([forms]). Such
 *   a food stays while the name fits it ([FoodSuggestions.fits]), and while it is one of the forms. A food that the
 *   app gave stays only while the words of the name, and the tags of a scan, give it ([withName]).
 * @property choices The foods that the words of the name, and the tags of a scan, fit equally, by identifier, in the
 *   order of the table, or an empty list. The form shows them below the name field ("Which one is it?"), and the app
 *   gives no food by itself: the person selects one of them ([withChoice]), or saves with no food. Each change of the
 *   name gives the list again ([withName]). The saved state keeps it, as it keeps the [tags].
 * @property categoryChosen True after the person selected the category. A food then does not change it.
 * @property quantity The text of the quantity field.
 * @property areaKept True when a food does not change the storage area: the person selected it, or it is the storage
 *   area of the newest batch of the product.
 * @property startAreaId The storage area of the form when the scan has no storage hint and the food has no usual
 *   storage kind.
 * @property hintKind The storage kind of the storage hint of the scan, or null. It comes before the usual storage
 *   kind of the food, because it is about the scanned product.
 * @property storageText The storage text of the scan, or null. The person cannot change it. The product gets it.
 * @property dateType What the package says about the printed date, or null when it is not known. Only a printed date
 *   has a date type (ADR 0014 in the cvkefridge repository), so the form saves it only with [ExpiryInput.Printed].
 * @property checked True after the person selected "Save" one time. The form then shows the problem of each field.
 * @property barcode The barcode of a scan, or null. The form shows it but does not let the person change it.
 * @property note The text of the note field. A product that the person selected from the suggestions, or with "Add
 *   again", puts its note in the field.
 * @property noteEdited True after the person typed in the note field. The form then does not change the note.
 * @property tags The category tags of the scanned product, or an empty list. They gave the food of the scan, and
 *   they give the food again when the person changes the name ([withName]).
 * @property productFound True for the form of a scan that Open Food Facts found. The name is then the name of the
 *   product, and each name edit gets its food, or its forms, with the rule for a scanned product ([withName]).
 * @property categoryBefore The category of the form before a food that the person selected changed it, or null. The
 *   form gets it back when that food is removed ([withChoice], [withName]).
 */
data class AddFoodForm(
    val name: String = "",
    val foodId: String? = null,
    val category: Category = Category.OTHER,
    val categoryChosen: Boolean = false,
    val quantity: String = DEFAULT_QUANTITY,
    val unit: MeasureUnit? = MeasureUnit.PCS,
    val storageAreaId: String = StorageArea.fridge.id,
    val areaKept: Boolean = false,
    val startAreaId: String = storageAreaId,
    val hintKind: StorageKind? = null,
    val expiry: ExpiryInput = ExpiryInput.Suggested,
    val checked: Boolean = false,
    val barcode: String? = null,
    val note: String = "",
    val noteEdited: Boolean = false,
    val storageText: String? = null,
    val dateType: DateType? = null,
    val tags: List<String> = emptyList(),
    val foodChosen: Boolean = false,
    val productFound: Boolean = false,
    val choices: List<String> = emptyList(),
    val categoryBefore: Category? = null,
) {
    /** The product in the inventory with this name. The form then adds a batch to it, and makes no second product. */
    fun product(products: List<Product>): Product? {
        val cleaned = Names.clean(name)
        return if (cleaned.isEmpty()) null else products.firstOrNull { Names.same(it.name, cleaned) }
    }

    /** The food that gives the expiry estimate: the food of the product in the inventory, or the food of the form. */
    fun food(products: List<Product>, foods: FoodTable): Food? = (product(products)?.let { it.foodId } ?: foodId)?.let(foods::food)

    /**
     * What the words of a name give to this form: one food, a list of forms, or nothing. The form of a scan that
     * found a product ([productFound]) uses the rule for a scanned product with the tags of the scan
     * ([FoodSuggestions.ofScan]), and no rule for a typed name. Each other form uses the rule for a typed name
     * ([FoodSuggestions.ofName]).
     */
    private fun choiceOf(text: String, foods: FoodTable): FoodChoice =
        if (productFound) FoodSuggestions.ofScan(text, tags, foods) else FoodSuggestions.ofName(text, foods)

    /**
     * The form after the person typed in the name field. The same name with other capital letters or spaces changes
     * nothing about the food: the food and the forms stay, and a form with no food gets no food (a scan with no
     * tags has no food, and a space does not give it one). For a different name, the result is computed again from
     * the new name, and for a scan from the tags that the form kept ([choiceOf]):
     * 1. A food that the person selected ([foodChosen]) stays while it is one of the forms of the new result, or
     *    the name fits it ([FoodSuggestions.fits]): the person made the choice, and "Cheddar" keeps the cheese in a
     *    block. If not, it is removed.
     * 2. If not, the form gets the one food of the new result. For a scan, the result is a food only when the new
     *    name identifies it, and the tags select its form ([FoodSuggestions.ofScan]): "Hot dogs XXL" keeps the hot
     *    dogs of "Hot dogs", and "Tomato soup" and "Chocolate cake" do not keep them. A name that conflicts with
     *    the tags ("Dry pasta" for a fresh pasta) and a name of a different food ("Egg" for an eggplant) give no
     *    food. A scan with no tags gets no food from a name: "Salted butter" after "Butter" gives the list with
     *    the butter only.
     * 3. For a typed name, the food that the app gave stays while the words of the name give it
     *    ([FoodSuggestions.gives]): "Butter salted" keeps the butter of "Butter".
     * 4. If not, there is no food. When the new result is a list of forms, the form shows it ([choices]).
     *
     * Thus a food that the app gave does not stay for a name that fits several forms ("Egg" after "Eggs in shell").
     * A food gives its category, if the person did not select one. When a food that the person selected is removed
     * and no food comes in its place, the form gets back the category that it had before that food
     * ([categoryBefore]). A change of the food gives the storage area of the food ([withUsualArea]).
     */
    fun withName(text: String, foods: FoodTable, areas: List<StorageArea>): AddFoodForm {
        // A note that came from a selected product goes away with its name.
        val noteNow = if (noteEdited) note else ""
        if (Names.same(name, text)) return copy(name = text, note = noteNow)
        return matched(text, noteNow, foods, areas)
    }

    /**
     * The form after the app read the table of foods. The screens show the form before that, with a table that has
     * no foods, and a name that the person typed then got no food and no forms. This function computes the result
     * of the name again with the table ([withName]). A form with no name, a form with a food, and a form with forms
     * does not change: it has its result.
     */
    fun withTable(foods: FoodTable, areas: List<StorageArea>): AddFoodForm =
        if (name.isBlank() || foodId != null || choices.isNotEmpty() || foods.foods.isEmpty()) this else matched(name, note, foods, areas)

    /** The form with the [text] as its name, and with the food and the forms that the rule gives for it ([withName]). */
    private fun matched(text: String, noteNow: String, foods: FoodTable, areas: List<StorageArea>): AddFoodForm {
        val result = choiceOf(text, foods)
        val current = foodId?.let(foods::food)
        val chosen = current?.takeIf { foodChosen && (it in result.forms || FoodSuggestions.fits(it, text, foods)) }
        val given = current?.takeIf { !productFound && FoodSuggestions.gives(it, text, foods) }
        val food = chosen ?: result.food ?: given
        return copy(
            name = text,
            foodId = food?.id,
            foodChosen = chosen != null,
            choices = result.forms.map { it.id },
            category = when {
                categoryChosen -> category
                food != null -> food.category
                else -> categoryBefore ?: category
            },
            categoryBefore = categoryBefore.takeIf { chosen != null },
            note = noteNow,
        ).afterFoodOf(this, foods, areas)
    }

    /** The category to keep in [categoryBefore] when the person selects a food: the first one, before a food changed it. */
    private fun categoryToKeep(): Category? = if (categoryChosen) null else categoryBefore ?: category

    /**
     * The form after the person selected a suggestion. A food of the table is then the choice of the person
     * ([foodChosen]), and the form shows the forms that the name of the food fits, with this food selected. The
     * food of a product in the inventory is not a choice: the product has no record of how it got the food. A
     * change of the food gives the storage area of the food.
     *
     * A product suggestion is not a food. It is a product that the person has, with its name, its unit, and its
     * note, and the form then adds a batch to that product. Thus a product suggestion stays in the list when one of
     * the forms is the food of that product ([suggestions]): "Cheddar block" stays for the typed name "Cheddar",
     * although the forms show the cheese in a block also. The form of the food makes a new product with the typed
     * name, and the suggestion adds to the product that is there.
     */
    fun withSuggestion(suggestion: Suggestion, foods: FoodTable, areas: List<StorageArea>): AddFoodForm = when (suggestion) {
        is Suggestion.OfProduct -> copy(
            name = suggestion.product.name,
            foodId = suggestion.product.foodId,
            foodChosen = false,
            choices = emptyList(),
            categoryBefore = null,
            note = if (noteEdited) note else suggestion.product.note.orEmpty(),
        )
        is Suggestion.OfFood -> copy(
            name = suggestion.food.name,
            foodId = suggestion.food.id,
            foodChosen = true,
            choices = choiceOf(suggestion.food.name, foods).forms.map { it.id }.takeIf { suggestion.food.id in it }.orEmpty(),
            category = if (categoryChosen) category else suggestion.food.category,
            categoryBefore = categoryToKeep(),
        )
    }.afterFoodOf(this, foods, areas)

    /**
     * The foods of "Which one is it?" below the name field: the forms that the words fit equally ([choices]), in the
     * order of the table. The list is empty for the name of a product in the inventory, because that product has its
     * food. No food of the list is selected in advance.
     */
    fun forms(products: List<Product>, foods: FoodTable): List<Food> =
        if (product(products) != null) emptyList() else choices.mapNotNull(foods::food)

    /**
     * The form after the person selected one of the forms ([forms]). The food is then the choice of the person
     * ([foodChosen]), as after a suggestion: it gives the estimate, its category if the person did not select one,
     * and its storage area ([withUsualArea]). The name stays as it is, because the name is that of the product, and
     * it fits the food. A second tap on the selected food removes the choice: the form then has no food again, and
     * it gets back the category that it had before the choice ([categoryBefore]), if the person did not select a
     * category. The storage area goes back also ([withUsualArea]).
     */
    fun withChoice(food: Food, foods: FoodTable, areas: List<StorageArea>): AddFoodForm {
        val form = if (foodChosen && foodId == food.id) {
            copy(
                foodId = null,
                foodChosen = false,
                category = if (categoryChosen) category else categoryBefore ?: category,
                categoryBefore = null,
            )
        } else {
            copy(
                foodId = food.id,
                foodChosen = true,
                category = if (categoryChosen) category else food.category,
                categoryBefore = categoryToKeep(),
            )
        }
        return form.afterFoodOf(this, foods, areas)
    }

    private fun afterFoodOf(before: AddFoodForm, foods: FoodTable, areas: List<StorageArea>): AddFoodForm =
        if (foodId == before.foodId) this else withUsualArea(foods, areas)

    /**
     * The form with the storage area for its scan and its food: an area of the storage kind of the storage hint, or
     * of the usual storage kind of the food when the scan has no hint ([areaOfKind]). With no such area, or no kind,
     * it is the start area. When [areaKept] is true, the form does not change.
     */
    fun withUsualArea(foods: FoodTable, areas: List<StorageArea>): AddFoodForm {
        if (areaKept) return this
        val kind = hintKind ?: foodId?.let(foods::food)?.usualKind
        return copy(storageAreaId = kind?.let { areaOfKind(it, startAreaId, areas) } ?: startAreaId)
    }

    /**
     * The storage tips for the form: the storage text of the scan, or of the product in the inventory with this name,
     * and the general advice for the food of the form. It is null when there is nothing to show.
     */
    fun storageAdvice(products: List<Product>, foods: FoodTable): StorageAdvice? =
        StorageAdvices.of(storageText ?: product(products)?.storageText, food(products, foods))

    /**
     * The form after the person selected an expiry date. A date that is not a printed date has no date type. A new
     * printed date keeps the date type: the words on the package give it, and they do not change with the date.
     */
    fun withExpiry(input: ExpiryInput): AddFoodForm = copy(expiry = input, dateType = dateType.takeIf { input is ExpiryInput.Printed })

    /**
     * The form with the date that the person accepted on the date scanner, as its printed date. Label words give the
     * date type. A read with no label words keeps the date type that the person selected.
     */
    fun withScannedDate(scanned: ScannedDate): AddFoodForm =
        copy(expiry = ExpiryInput.Printed(scanned.date), dateType = scanned.dateType ?: dateType)

    /** The form after the person typed in the note field. */
    fun withNote(text: String): AddFoodForm = copy(note = text, noteEdited = true)

    /** The form after the person selected a storage area. A food then does not change it. */
    fun withArea(id: String): AddFoodForm = copy(storageAreaId = id, areaKept = true)

    /**
     * The suggestions for the name. A name that is complete has none: the name of a product, the name or an alias of
     * the food of the form, or a name with a food that the person selected from the forms ([forms]).
     *
     * A food is never in the forms and in the suggestions at the same time: the suggestions do not have a food that
     * is one of the forms. Thus the row of the forms is in the place of the suggestions when the forms are all the
     * foods that the name suggests ("Egg"), and the suggestions show only the other foods when there are more. The
     * foods are compared by their identifier. A product suggestion is not a food, and it stays ([withSuggestion]).
     */
    fun suggestions(products: List<Product>, foods: FoodTable): List<Suggestion> {
        if (product(products) != null) return emptyList()
        val food = foodId?.let(foods::food)
        val complete = food != null &&
            (Names.same(food.name, name) || Names.clean(name).lowercase() in food.aliases || (foodChosen && food.id in choices))
        if (complete) return emptyList()
        return FoodSuggestions.find(name, products, foods).filterNot { it is Suggestion.OfFood && it.food.id in choices }
    }

    /** The estimated date for the food in the storage area, for a batch that is added [today]. */
    fun estimate(products: List<Product>, areas: List<StorageArea>, foods: FoodTable, today: CalendarDate): ExpiryDate? {
        val food = food(products, foods) ?: return null
        val area = areas.firstOrNull { it.id == storageAreaId } ?: return null
        return foods.estimate(food.id, area.kind, today)
    }

    fun nameError(): NameError? = when {
        Names.clean(name).isEmpty() -> NameError.EMPTY
        Names.clean(name).length > Names.MAX_FOOD_LENGTH -> NameError.TOO_LONG
        else -> null
    }

    fun quantityError(): TypedQuantity.Error? = QuantityText.parse(quantity) as? TypedQuantity.Error

    /**
     * The action that saves the form, or null when a field has a problem. The note of a new product is the cleaned
     * text of the note field ([Notes.clean]). For a product in the inventory, a note replaces its note, and an empty
     * note field keeps its note: the add form does not remove a note.
     */
    fun action(products: List<Product>, areas: List<StorageArea>, foods: FoodTable, today: CalendarDate): InventoryAction.AddFood? {
        val typed = QuantityText.parse(quantity) as? TypedQuantity.Value ?: return null
        if (nameError() != null || areas.none { it.id == storageAreaId }) return null
        val existing = product(products)
        return InventoryAction.AddFood(
            productId = existing?.id,
            name = existing?.name ?: Names.clean(name),
            category = existing?.category ?: category,
            unit = if (existing != null) existing.unit else unit,
            foodId = if (existing != null) existing.foodId else foodId,
            quantity = typed.thousandths,
            storageAreaId = storageAreaId,
            expiry = ExpiryChoice.expiry(expiry, estimate(products, areas, foods, today), dateType),
            barcode = barcode,
            note = Notes.clean(note),
            storageText = storageText,
        )
    }

    /**
     * The form for a product that the person had before: the storage area of its newest batch and its usual quantity,
     * when they are known, and the estimated date. A date of an earlier batch is never used.
     *
     * @param locale The locale of the device, for the digits and the decimal sign of the quantity text.
     */
    fun again(values: AgainValues, locale: Locale): AddFoodForm = copy(
        storageAreaId = values.storageAreaId ?: storageAreaId,
        areaKept = areaKept || values.storageAreaId != null,
        quantity = values.quantity?.let { QuantityText.format(it, locale) } ?: quantity,
        expiry = ExpiryInput.Suggested,
        dateType = null,
    )

    /** The empty form for the next food. It keeps the storage area. */
    fun next(): AddFoodForm = AddFoodForm(storageAreaId = storageAreaId)

    companion object {
        const val DEFAULT_QUANTITY = "1"

        /**
         * The expiry date of the form after a scan: the printed date of a GS1 2D barcode, or else the estimated date.
         */
        fun scannedExpiry(scan: Scanned?): ExpiryInput =
            scan?.printedDate?.let(CalendarDate::parse)?.let(ExpiryInput::Printed) ?: ExpiryInput.Suggested

        /**
         * The date type of the form after a scan: the date type of the printed date of a GS1 2D barcode
         * ([DateKind.dateType]), or null with no such date.
         */
        fun scannedDateType(scan: Scanned?): DateType? =
            scan?.printedDateKind?.dateType.takeIf { scannedExpiry(scan) is ExpiryInput.Printed }

        /**
         * The form after a scan, with the values of the scan: its food, or the forms that the person selects from
         * ([choices]). A value that the scan does not have keeps the start value of the form. The quantity of a package needs its unit. Everything stays editable. The expiry date
         * starts as the printed date of the barcode ([scannedExpiry]) with its date type ([scannedDateType]), or as
         * the estimated date.
         *
         * @param locale The locale of the device, for the digits and the decimal sign of the quantity text.
         */
        fun scanned(scan: Scanned, storageAreaId: String, locale: Locale): AddFoodForm {
            val unit = scan.unit?.let(MeasureUnit::fromKey)
            val pack = scan.quantity?.takeIf { unit != null }
            return AddFoodForm(
                name = scan.name,
                foodId = scan.foodId,
                category = scan.category?.let(Category::fromKey) ?: Category.OTHER,
                quantity = pack?.let { QuantityText.format(it, locale) } ?: DEFAULT_QUANTITY,
                unit = if (pack != null) unit else MeasureUnit.PCS,
                storageAreaId = storageAreaId,
                hintKind = scan.storageKind?.let(StorageKind::fromKey),
                expiry = scannedExpiry(scan),
                barcode = scan.barcode,
                storageText = scan.storageText,
                dateType = scannedDateType(scan),
                tags = scan.tags,
                productFound = scan.source == ScanSource.FOUND,
                choices = scan.choices,
            )
        }

        /**
         * The form that adds a batch to a product that the person had before ("Add again"). [startArea] is the storage
         * area when the product has no known storage area.
         */
        fun again(product: Product, values: AgainValues, startArea: String, locale: Locale): AddFoodForm =
            AddFoodForm(
                name = product.name,
                foodId = product.foodId,
                category = product.category,
                unit = product.unit,
                storageAreaId = startArea,
                note = product.note.orEmpty(),
            ).again(values, locale)

        /**
         * The storage area of a new form: the storage area of the last batch that the person added, then the storage
         * area of the tab that was open, and then the Fridge. A storage area that is not there has no effect.
         */
        fun startArea(lastUsedId: String?, openTabId: String?, areas: List<StorageArea>): String =
            listOfNotNull(lastUsedId, openTabId).firstOrNull { id -> areas.any { it.id == id } } ?: StorageArea.fridge.id

        /**
         * The storage area for a food of the usual storage kind [kind]: the start area if it has that kind, then the
         * fixed area of that kind, and then the first area of that kind. It is null when no area has that kind.
         */
        fun areaOfKind(kind: StorageKind, startAreaId: String, areas: List<StorageArea>): String? {
            val ofKind = areas.filter { it.kind == kind }
            return (ofKind.firstOrNull { it.id == startAreaId } ?: ofKind.firstOrNull { it.fixed } ?: ofKind.firstOrNull())?.id
        }
    }
}
