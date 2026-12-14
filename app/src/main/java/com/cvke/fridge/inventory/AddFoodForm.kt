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
import com.cvke.fridge.lookup.Scanned
import com.cvke.fridge.lookup.ScannedFoods
import kotlinx.serialization.Serializable

/**
 * What the person typed and selected in the form that adds food. The form is one value, and each change of a field
 * gives a new value.
 *
 * @property foodId The food of the table of foods that gives the expiry estimate, or null.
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
 */
@Serializable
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
    val unitSpecified: Boolean = false,
    val quantityEdited: Boolean = false,
) {
    val keepUnit: Boolean get() = unitSpecified || quantityEdited

    fun barcodeConflict(products: List<Product>): Product? {
        val code = barcode ?: return null
        return ScannedFoods.productWithBarcode(products, code)?.takeUnless { it == product(products) }
    }

    private fun namedProduct(products: List<Product>): Product? =
        products.firstOrNull { Names.same(it.name, name) }

    fun product(products: List<Product>): Product? {
        val match = namedProduct(products) ?: return null
        if (foodId != null && foodId != match.foodId) return null
        if (categoryChosen && category != match.category) return null
        if (barcode != null && match.barcode != null && ScannedFoods.productWithBarcode(products, barcode) != match) return null
        if (storageText != null && match.storageText != null && storageText != match.storageText) return null
        if (keepUnit && unit != match.unit && convertedQuantity(match.unit) == null) return null
        return match
    }

    private fun convertedQuantity(target: MeasureUnit?): Long? {
        val value = (QuantityText.parse(quantity) as? TypedQuantity.Value)?.thousandths ?: return null
        if (!keepUnit || unit == target) return value
        return when (unit to target) {
            MeasureUnit.G to MeasureUnit.KG, MeasureUnit.ML to MeasureUnit.L -> if (value % 1000L == 0L) value / 1000 else null
            MeasureUnit.KG to MeasureUnit.G, MeasureUnit.L to MeasureUnit.ML -> (value * 1000L).takeIf { it <= 99_999_999L }
            else -> null
        }
    }

    fun separateName(products: List<Product>, foods: FoodTable): String? {
        if (namedProduct(products) == null || product(products) != null) return null
        val label = barcode ?: foodId?.let(foods::food)?.subtitle?.take(40)
        val base = Names.clean(name)
        return generateSequence(1) { it + 1 }.map { index ->
            val suffix = if (label != null && index == 1) " ($label)" else " (${index + 1})"
            Names.truncate(base, Names.MAX_FOOD_LENGTH - suffix.length) + suffix
        }.first { candidate -> products.none { Names.same(it.name, candidate) } }
    }

    /** The food that gives the expiry estimate: the food of the product in the inventory, or the food of the form. */
    fun food(products: List<Product>, foods: FoodTable): Food? = (product(products)?.foodId ?: foodId)?.let(foods::food)

    /**
     * The form after the person typed in the name field. The food of the form stays while the name fits it. A name
     * that only one food of the table has gets that food. A food gives its category, if the person did not select one.
     * A change of the food gives the storage area of the food ([withUsualArea]).
     */
    fun withName(text: String, foods: FoodTable, areas: List<StorageArea>): AddFoodForm {
        if (Names.same(text, name)) return copy(name = text)
        val food = FoodSuggestions.foodForName(text, foods, foodId, name)
        // A note that came from a selected product goes away with its name.
        return copy(
            name = text,
            foodId = food?.id,
            category = if (categoryChosen) category else food?.category ?: Category.OTHER,
            note = if (noteEdited) note else "",
        ).afterFoodOf(this, foods, areas)
    }

    /** The form after the person selected a suggestion. A change of the food gives the storage area of the food. */
    fun withSuggestion(suggestion: Suggestion, foods: FoodTable, areas: List<StorageArea>): AddFoodForm = when (suggestion) {
        is Suggestion.OfProduct -> copy(
            name = suggestion.product.name,
            foodId = suggestion.product.foodId,
            category = if (categoryChosen) category else suggestion.product.category,
            unit = if (keepUnit) unit else suggestion.product.unit,
            note = if (noteEdited || barcode != null) note else suggestion.product.note.orEmpty(),
        )
        is Suggestion.OfFood -> copy(
            name = suggestion.alias?.replaceFirstChar { it.titlecase() } ?: suggestion.food.name,
            note = if (noteEdited) note else "",
            foodId = suggestion.food.id,
            category = if (categoryChosen) category else suggestion.food.category,
        )
    }.afterFoodOf(this, foods, areas)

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
     * The suggestions for the name. A name that is complete has none: the name of a product, or the name or an alias of
     * the food of the form.
     */
    fun suggestions(products: List<Product>, foods: FoodTable): List<Suggestion> {
        if (product(products) != null) return emptyList()
        val food = foodId?.let(foods::food)
        if (food != null && (Names.same(food.name, name) || Names.clean(name).lowercase() in food.aliases)) return emptyList()
        return FoodSuggestions.find(name, products, foods)
    }

    /** The estimated date for the food in the storage area, for a batch that is added [today]. */
    fun estimate(products: List<Product>, areas: List<StorageArea>, foods: FoodTable, today: CalendarDate): ExpiryDate? {
        val food = food(products, foods) ?: return null
        val area = areas.firstOrNull { it.id == storageAreaId } ?: return null
        return foods.estimate(food.id, area.kind, today)
    }

    fun nameError(): NameError? = Names.error(name, Names.MAX_FOOD_LENGTH)

    fun quantityError(): TypedQuantity.Error? = QuantityText.parse(quantity) as? TypedQuantity.Error

    /**
     * The action that saves the form, or null when a field has a problem. The note of a new product is the cleaned
     * text of the note field ([cleanNote]). For a product in the inventory, a note replaces its note, and an empty
     * note field keeps its note: the add form does not remove a note.
     */
    fun action(products: List<Product>, areas: List<StorageArea>, foods: FoodTable, today: CalendarDate): InventoryAction.AddFood? {
        if (nameError() != null || barcodeConflict(products) != null || areas.none { it.id == storageAreaId }) return null
        val existing = product(products)
        val targetUnit = if (existing == null) unit else existing.unit
        val amount = convertedQuantity(targetUnit) ?: return null
        return InventoryAction.AddFood(
            productId = existing?.id,
            name = existing?.name ?: separateName(products, foods) ?: Names.clean(name),
            category = existing?.category ?: category,
            unit = targetUnit,
            foodId = if (existing != null) existing.foodId else foodId,
            quantity = amount,
            storageAreaId = storageAreaId,
            expiry = ExpiryChoice.expiry(expiry, estimate(products, areas, foods, today), dateType),
            barcode = barcode,
            note = cleanNote(note),
            storageText = storageText,
        )
    }

    /**
     * The form for a product that the person had before: the storage area of its newest batch and its usual quantity,
     * when they are known, and the estimated date. A date of an earlier batch is never used.
     *
     * @param decimalSeparator The decimal sign of the locale, for the quantity text.
     */
    fun again(values: AgainValues, decimalSeparator: Char): AddFoodForm = copy(
        storageAreaId = if (areaKept) storageAreaId else values.storageAreaId ?: storageAreaId,
        areaKept = areaKept || values.storageAreaId != null,
        quantity = if (keepUnit) quantity else values.quantity?.let { QuantityText.format(it, decimalSeparator) } ?: quantity,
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
         * The form after a scan, with the values of the scan. A value that the scan does not have keeps the start
         * value of the form. The quantity of a package needs its unit. Everything stays editable. The expiry date
         * starts as the printed date of the barcode ([scannedExpiry]) with its date type ([scannedDateType]), or as
         * the estimated date.
         *
         * @param decimalSeparator The decimal sign of the locale, for the quantity text.
         */
        fun scanned(scan: Scanned, storageAreaId: String, decimalSeparator: Char): AddFoodForm {
            val unit = scan.unit?.let(MeasureUnit::fromKey)
            val pack = scan.quantity?.takeIf { unit != null }
            return AddFoodForm(
                name = scan.name,
                foodId = scan.foodId,
                category = scan.category?.let(Category::fromKey) ?: Category.OTHER,
                quantity = pack?.let { QuantityText.format(it, decimalSeparator) } ?: DEFAULT_QUANTITY,
                unit = if (pack != null) unit else MeasureUnit.PCS,
                unitSpecified = pack != null,
                storageAreaId = storageAreaId,
                hintKind = scan.storageKind?.let(StorageKind::fromKey),
                expiry = scannedExpiry(scan),
                barcode = scan.barcode,
                storageText = scan.storageText,
                dateType = scannedDateType(scan),
            )
        }

        /**
         * The form that adds a batch to a product that the person had before ("Add again"). [startArea] is the storage
         * area when the product has no known storage area.
         */
        fun again(product: Product, values: AgainValues, startArea: String, decimalSeparator: Char): AddFoodForm =
            AddFoodForm(
                name = product.name,
                foodId = product.foodId,
                category = product.category,
                unit = product.unit,
                storageAreaId = startArea,
                note = product.note.orEmpty(),
            ).again(values, decimalSeparator)

        /**
         * The storage area of a new form: the storage area of the open tab, then the area of the last add, and then the Fridge. A storage area that is not there has no effect.
         */
        fun startArea(lastUsedId: String?, openTabId: String?, areas: List<StorageArea>): String =
            listOfNotNull(openTabId, lastUsedId).firstOrNull { id -> areas.any { it.id == id } } ?: StorageArea.fridge.id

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
