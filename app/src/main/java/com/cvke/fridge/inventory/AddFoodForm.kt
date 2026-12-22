// Keep the product, food form, amount and dates for a new batch.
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
import com.cvke.fridge.inventory.FoodSuggestions.Products
import com.cvke.fridge.lookup.FoodChoice
import com.cvke.fridge.lookup.FoodMatch
import com.cvke.fridge.lookup.ScanSource
import com.cvke.fridge.lookup.Scanned
import kotlinx.serialization.Serializable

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
    val choices: List<String> = emptyList(),
    val foodChosen: Boolean = false,
    val lookup: Lookup? = null,
    val pendingName: PendingName? = null,
    val selectedProductId: String? = null,
) {
    @Serializable
    data class Lookup(val tags: List<String>?, val category: Category)

    @Serializable
    data class PendingName(
        val text: String, val previousId: String? = null, val chosen: Boolean = false, val suggestion: Boolean = false,
    )

    internal data class Match(val food: Food?, val chosen: Boolean, val choices: List<String>)

    val keepUnit: Boolean get() = unitSpecified || quantityEdited
    internal val usesSavedNote: Boolean get() = selectedProductId != null && !noteEdited

    fun barcodeConflict(products: Products, existing: Product? = product(products)): Product? {
        val code = barcode ?: return null
        return products.withBarcode(code)?.takeUnless { it == existing }
    }

    fun product(products: Products): Product? {
        val match = if (selectedProductId == null) {
            if (products.ambiguous(name)) return null
            products.named(name) ?: return null
        } else {
            val selected = products[selectedProductId] ?: return null
            if (name != selected.name && !Names.same(name, selected.name)) return null
            selected
        }
        if (foodId != match.foodId) return null
        if (categoryChosen && category != match.category) return null
        if (barcode != null && match.barcode != null && products.withBarcode(barcode) != match) return null
        if (storageText != null && match.storageText != null && storageText != match.storageText) return null
        if (keepUnit && unit != match.unit && convertedQuantity(match.unit) == null) return null
        return match
    }

    private fun convertedQuantity(target: MeasureUnit?): Long? {
        val value = (QuantityText.parse(quantity) as? TypedQuantity.Value)?.thousandths ?: return null
        if (!keepUnit || unit == target) return value
        return when (unit to target) {
            MeasureUnit.G to MeasureUnit.KG, MeasureUnit.ML to MeasureUnit.L -> if (value % 1000L == 0L) value / 1000 else null
            MeasureUnit.KG to MeasureUnit.G, MeasureUnit.L to MeasureUnit.ML -> (value * 1000L).takeIf { it <= MAX_THOUSANDTHS }
            else -> null
        }
    }

    fun separateName(products: Products, foods: FoodTable, existing: Product? = product(products)): String? {
        if (existing != null || selectedProductId != null || products.named(name) == null) return null
        val label = barcode ?: foodId?.let(foods::food)?.subtitle?.take(40)
        return Names.separate(name, label) { products.named(it) != null }
    }

    fun food(foods: FoodTable): Food? = foodId?.let(foods::food)

    internal fun savedChoices(products: Products, foods: FoodTable, limit: Int): List<Product> {
        if (barcode != null || selectedProductId != null || pendingName != null) return emptyList()
        val saved = products.withName(name)
        if (saved.isEmpty()) return emptyList()
        return buildList {
            addAll(saved.take(limit))
            for (id in choices) {
                if (size >= limit) break
                val label = foods.food(id)?.subtitle?.take(40) ?: continue
                val generated = Names.separate(name, label) { false }
                for (product in products.withName(generated)) {
                    if (product.foodId == id && product !in this) add(product)
                    if (size >= limit) break
                }
            }
        }
    }

    internal fun chooseSaved(
        product: Product,
        values: AgainValues,
        foods: FoodTable,
        areas: List<StorageArea>,
        decimal: Char,
    ): AddFoodForm {
        val switching = keepUnit && unit != product.unit
        val converted = if (switching) convertedQuantity(product.unit) else null
        val reset = switching && converted == null
        return copy(
            categoryChosen = categoryChosen && category == product.category,
            quantity = when {
                reset -> DEFAULT_QUANTITY
                converted != null -> QuantityText.format(converted, decimal)
                else -> quantity
            },
            unit = product.unit,
            unitSpecified = unitSpecified && !reset,
            quantityEdited = quantityEdited && !reset,
        ).selecting(Suggestion.OfProduct(product), foods, areas).again(values, decimal)
    }

    private fun choiceOf(text: String, foods: FoodTable, checkActive: () -> Unit): FoodChoice = when {
        foods.foods.isEmpty() -> FoodChoice.None
        lookup == null -> FoodMatch.named(text, foods, checkActive)
        lookup.tags == null -> FoodChoice.None
        else -> FoodMatch.find(text, lookup.tags, foods, checkActive)
    }

    internal fun editingName(text: String): AddFoodForm {
        if (Names.same(text, name)) return copy(name = text)
        val previous = pendingName ?: PendingName(text, foodId, foodChosen)
        return copy(
            name = text,
            selectedProductId = null,
            foodId = null,
            foodChosen = false,
            choices = emptyList(),
            storageAreaId = if (areaKept || hintKind != null) storageAreaId else startAreaId,
            category = if (categoryChosen) category else lookup?.category ?: Category.OTHER,
            note = if (noteEdited) note else "",
            pendingName = if (text.isBlank() || text.length > Names.MAX_FOOD_LENGTH) null else previous.copy(text = text, suggestion = false),
        )
    }

    internal fun resolve(input: PendingName, foods: FoodTable, checkActive: () -> Unit = {}): Match {
        val result = choiceOf(input.text, foods, checkActive)
        val previous = input.previousId?.let(foods::food)
        if (input.suggestion) {
            val choices = if (previous in result.forms) result.forms.map { it.id } else emptyList()
            return Match(previous, previous != null, choices)
        }
        checkActive()
        val chosen = previous?.takeIf { food ->
            input.chosen && (food in result.forms || result.food == food ||
                (result == FoodChoice.None && FoodMatch.keeps(food, input.text, foods, checkActive)))
        }
        val automatic = result.food ?: previous?.takeIf {
            lookup == null && !input.chosen && result == FoodChoice.None && FoodMatch.gives(it, input.text, foods, checkActive)
        }
        return Match(chosen ?: automatic, chosen != null, result.forms.map { it.id })
    }

    internal fun withMatch(match: Match, foods: FoodTable, areas: List<StorageArea>): AddFoodForm =
        copy(
            foodId = match.food?.id,
            foodChosen = match.chosen,
            choices = match.choices,
            category = if (categoryChosen) category else match.food?.category ?: lookup?.category ?: Category.OTHER,
            pendingName = null,
        ).withUsualArea(foods, areas)

    fun withChoice(food: Food, foods: FoodTable, areas: List<StorageArea>): AddFoodForm {
        if (food.id !in choices) return this
        val chosen = food.takeUnless { foodChosen && foodId == it.id }
        return withMatch(Match(chosen, chosen != null, choices), foods, areas)
    }

    internal fun selecting(suggestion: Suggestion, foods: FoodTable, areas: List<StorageArea>): AddFoodForm = when (suggestion) {
        is Suggestion.OfProduct -> copy(
            name = suggestion.product.name,
            selectedProductId = suggestion.product.id.takeIf {
                barcode == null && (!categoryChosen || category == suggestion.product.category) &&
                    (!keepUnit || unit == suggestion.product.unit)
            },
            foodId = suggestion.product.foodId,
            foodChosen = suggestion.product.foodId != null,
            choices = emptyList(),
            pendingName = null,
            category = if (categoryChosen) category else suggestion.product.category,
            unit = if (keepUnit) unit else suggestion.product.unit,
            note = if (noteEdited || barcode != null) note else suggestion.product.note.orEmpty(),
        )
        is Suggestion.OfFood -> {
            val label = suggestion.alias?.replaceFirstChar { it.titlecase() } ?: suggestion.food.name
            copy(
                name = label,
                selectedProductId = null,
                foodId = suggestion.food.id,
                foodChosen = true,
                choices = emptyList(),
                pendingName = PendingName(label, suggestion.food.id, chosen = true, suggestion = true),
                note = if (noteEdited) note else "",
                category = if (categoryChosen) category else suggestion.food.category,
            )
        }
    }.afterFoodOf(this, foods, areas)

    private fun afterFoodOf(before: AddFoodForm, foods: FoodTable, areas: List<StorageArea>): AddFoodForm =
        if (foodId == before.foodId) this else withUsualArea(foods, areas)

    fun withUsualArea(foods: FoodTable, areas: List<StorageArea>): AddFoodForm {
        if (areaKept) return this
        val kind = hintKind ?: foodId?.let(foods::food)?.usualKind
        return copy(storageAreaId = kind?.let { areaOfKind(it, startAreaId, areas) } ?: startAreaId)
    }

    fun storageAdvice(products: Products, foods: FoodTable): StorageAdvice? = storageAdvice(product(products), foods)

    internal fun storageAdvice(existing: Product?, foods: FoodTable): StorageAdvice? =
        StorageAdvices.of(storageText ?: existing?.storageText, food(foods))

    fun withExpiry(input: ExpiryInput): AddFoodForm = copy(expiry = input, dateType = dateType.takeIf { input is ExpiryInput.Printed })

    fun withScannedDate(scanned: ScannedDate): AddFoodForm =
        copy(expiry = ExpiryInput.Printed(scanned.date), dateType = scanned.dateType ?: dateType)

    fun withNote(text: String): AddFoodForm = copy(note = text, noteEdited = true)

    fun withArea(id: String): AddFoodForm = copy(storageAreaId = id, areaKept = true)

    fun suggestions(products: Products, foods: FoodTable, checkActive: () -> Unit = {}): List<Suggestion> {
        if (pendingName != null || (foodChosen && foodId in choices)) return emptyList()
        val existing = product(products)
        if (existing?.foodId != null) return emptyList()
        val food = foodId?.let(foods::food)
        if (food != null && (Names.same(food.name, name) || Names.clean(name).lowercase() in food.aliases)) return emptyList()
        val results = FoodSuggestions.find(name, products, foods, exclude = choices, checkActive = checkActive)
        return if (existing == null) results else results - Suggestion.OfProduct(existing)
    }

    fun estimate(areas: List<StorageArea>, foods: FoodTable, today: CalendarDate): ExpiryDate? {
        val food = food(foods) ?: return null
        val area = areas.firstOrNull { it.id == storageAreaId } ?: return null
        return foods.estimate(food.id, area.kind, today)
    }

    fun nameError(): NameError? = Names.error(name, Names.MAX_FOOD_LENGTH)

    fun quantityError(): TypedQuantity.Error? = QuantityText.parse(quantity) as? TypedQuantity.Error

    fun action(products: Products, areas: List<StorageArea>, foods: FoodTable, today: CalendarDate): InventoryAction.AddFood? {
        if (pendingName != null) return null
        val existing = product(products)
        if (selectedProductId != null && existing == null) return null
        if (nameError() != null || barcodeConflict(products, existing) != null || areas.none { it.id == storageAreaId }) return null
        val targetUnit = if (existing == null) unit else existing.unit
        val amount = convertedQuantity(targetUnit) ?: return null
        return InventoryAction.AddFood(
            productId = existing?.id,
            name = existing?.name ?: separateName(products, foods, existing) ?: Names.clean(name),
            category = existing?.category ?: category,
            unit = targetUnit,
            foodId = if (existing != null) existing.foodId else foodId,
            quantity = amount,
            storageAreaId = storageAreaId,
            expiry = ExpiryChoice.expiry(expiry, estimate(areas, foods, today), dateType),
            barcode = barcode,
            note = if (usesSavedNote) null else cleanNote(note),
            storageText = storageText,
        )
    }

    fun again(values: AgainValues, decimalSeparator: Char): AddFoodForm = copy(
        storageAreaId = if (areaKept) storageAreaId else values.storageAreaId ?: storageAreaId,
        areaKept = areaKept || values.storageAreaId != null,
        quantity = if (keepUnit) quantity else values.quantity?.takeIf { it in 1..MAX_THOUSANDTHS }
            ?.let { QuantityText.format(it, decimalSeparator) } ?: quantity,
    )

    fun next(): AddFoodForm = AddFoodForm(storageAreaId = storageAreaId)

    companion object {
        const val DEFAULT_QUANTITY = "1"
        private const val MAX_THOUSANDTHS = 99_999_999L

        fun scannedExpiry(scan: Scanned?): ExpiryInput =
            scan?.printedDate?.let(CalendarDate::parse)?.let(ExpiryInput::Printed) ?: ExpiryInput.Suggested

        fun scannedDateType(scan: Scanned?): DateType? =
            scan?.printedDateKind?.dateType.takeIf { scannedExpiry(scan) is ExpiryInput.Printed }

        fun scanned(scan: Scanned, storageAreaId: String, decimalSeparator: Char): AddFoodForm {
            val unit = scan.unit?.let(MeasureUnit::fromKey)
            val pack = scan.quantity?.takeIf { unit != null }
            val category = scan.category?.let(Category::fromKey) ?: Category.OTHER
            return AddFoodForm(
                name = scan.name,
                foodId = scan.foodId,
                category = category,
                lookup = if (scan.source == ScanSource.FOUND) Lookup(scan.tags, category) else null,
                choices = scan.choices,
                pendingName = scan.pendingName?.let { PendingName(it) },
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

        fun again(
            product: Product, values: AgainValues, startArea: String, decimalSeparator: Char, scan: Scanned? = null,
        ): AddFoodForm {
            val form = AddFoodForm(
                selectedProductId = product.id,
                name = product.name,
                foodId = product.foodId,
                foodChosen = product.foodId != null,
                category = product.category,
                unit = product.unit,
                storageAreaId = startArea,
                note = product.note.orEmpty(),
            ).again(values, decimalSeparator)
            return if (scan == null) form else form.copy(
                barcode = scan.barcode,
                unitSpecified = true,
                expiry = scannedExpiry(scan),
                dateType = scannedDateType(scan),
            )
        }

        fun startArea(lastUsedId: String?, openTabId: String?, areas: List<StorageArea>): String =
            listOfNotNull(openTabId, lastUsedId).firstOrNull { id -> areas.any { it.id == id } } ?: StorageArea.fridge.id

        fun areaOfKind(kind: StorageKind, startAreaId: String, areas: List<StorageArea>): String? {
            val ofKind = areas.filter { it.kind == kind }
            return (ofKind.firstOrNull { it.id == startAreaId } ?: ofKind.firstOrNull { it.fixed } ?: ofKind.firstOrNull())?.id
        }
    }
}
