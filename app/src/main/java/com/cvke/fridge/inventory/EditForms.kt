@file:UseSerializers(CalendarDateSerializer::class)

package com.cvke.fridge.inventory

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.FreezeCheck
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.NoFreezeReason
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * What the person typed and selected in the form that edits a product.
 *
 * @property note The text of the note field. An empty text or only spaces saves no note.
 * @property checked True after the person selected "Save" one time. The form then shows the problem of the name.
 */
@Serializable
data class ProductForm(
    val name: String,
    val category: Category,
    val unit: MeasureUnit?,
    val note: String = "",
    val checked: Boolean = false,
    val categoryChosen: Boolean = false,
) {
    fun withName(text: String, product: Product, foods: FoodTable): ProductForm {
        val previous = product.foodId?.let(foods::food)
        val changed = FoodSuggestions.foodForName(text, foods, product.foodId, product.name)
        val inferred = product.category == (previous?.category ?: Category.OTHER)
        val next = if (!categoryChosen && inferred) changed?.category ?: Category.OTHER else category
        return copy(name = text, category = next)
    }

    /** The problem of the name. Two products cannot have the same name, because the add form finds a product by its name. */
    fun nameError(product: Product, products: List<Product>): NameError? =
        Names.error(name, Names.MAX_FOOD_LENGTH) { cleaned ->
            products.any { it.id != product.id && Names.same(it.name, cleaned) }
        }

    /**
     * The action that saves the form, or null when the name has a problem. The product keeps its food of the table
     * of foods while the new name fits that food. If not, a name that only one food has gets that food.
     */
    fun action(product: Product, products: List<Product>, foods: FoodTable): InventoryAction.SaveProduct? {
        if (nameError(product, products) != null) return null
        val cleaned = Names.clean(name)
        val foodId = FoodSuggestions.foodForName(cleaned, foods, product.foodId, product.name)?.id
        return InventoryAction.SaveProduct(
            product.copy(name = cleaned, category = category, unit = unit, foodId = foodId, note = cleanNote(note)),
        )
    }

    companion object {
        fun of(product: Product) = ProductForm(product.name, product.category, product.unit, product.note.orEmpty())
    }
}

/**
 * What the person typed and selected in the form that edits a batch.
 *
 * @property quantity The text of the quantity field.
 * @property dateType What the package says about the printed date, or null when it is not known. Only a printed date
 *   has a date type (ADR 0014 in the cvkefridge repository), so the form saves it only with [ExpiryInput.Printed].
 * @property openedDate The opened date, or null for a batch that is not opened. The form is the place where the person
 *   corrects or removes it (ADR 0013).
 * @property frozenDate The frozen date of the batch, or null. The person can remove it in the form, and cannot enter
 *   one: [action] sets it when the form moves the batch to a freezer (ADR 0016).
 * @property thawedDate The thawed date of the batch, or null. The person can remove it in the form, and cannot enter
 *   one: [action] sets it when the form moves the batch out of a freezer.
 * @property checked True after the person selected "Save" one time. The form then shows the problem of each field.
 */
@Serializable
data class BatchForm(
    val quantity: String,
    val storageAreaId: String,
    val dateAdded: CalendarDate,
    val expiry: ExpiryInput,
    val dateType: DateType? = null,
    val openedDate: CalendarDate? = null,
    val frozenDate: CalendarDate? = null,
    val thawedDate: CalendarDate? = null,
    val checked: Boolean = false,
) {
    fun quantityError(): TypedQuantity.Error? = QuantityText.parse(quantity) as? TypedQuantity.Error

    /**
     * The estimated date that the form can use. A change of the storage area or of the date added gives a new
     * estimate (see [ExpiryChoice.suggestionForEdit]).
     */
    fun suggested(batch: Batch, product: Product, areas: List<StorageArea>, foods: FoodTable): ExpiryDate? {
        val kind = areas.firstOrNull { it.id == storageAreaId }?.kind
        val estimate = if (kind == null) null else product.foodId?.let { foods.estimate(it, kind, dateAdded) }
        return ExpiryChoice.suggestionForEdit(batch, storageAreaId, dateAdded, estimate)
    }

    /**
     * The form after the person selected an expiry date. A date that is not a printed date has no date type. A new
     * printed date keeps the date type: the words on the package give it, and they do not change with the date.
     */
    fun withExpiry(input: ExpiryInput): BatchForm = copy(expiry = input, dateType = dateType.takeIf { input is ExpiryInput.Printed })

    /**
     * The form with the date that the person accepted on the date scanner, as its printed date. Label words give the
     * date type. A read with no label words keeps the date type that the form has.
     */
    fun withScannedDate(scanned: ScannedDate): BatchForm =
        copy(expiry = ExpiryInput.Printed(scanned.date), dateType = scanned.dateType ?: dateType)

    /**
     * The opened days of the food of the product for the storage kind of the storage area of the form, or null (rule
     * 5.2 of the shared specification). The form says where the estimate after opening comes from.
     */
    fun openedDays(product: Product, areas: List<StorageArea>, foods: FoodTable): Int? =
        areas.firstOrNull { it.id == storageAreaId }?.let { foods.openedDays(product.foodId, it.kind) }

    /**
     * What the storage area of the form does to the batch: [FreezerMove.INTO] when the form moves the batch from a
     * storage area that is not a freezer to a freezer, [FreezerMove.OUT] for the other direction, and null in each other
     * case, also for a move from one freezer to a different freezer.
     */
    fun freezerMove(batch: Batch, areas: List<StorageArea>): FreezerMove? {
        val from = areas.firstOrNull { it.id == batch.storageAreaId }?.kind ?: return null
        val to = areas.firstOrNull { it.id == storageAreaId }?.kind ?: return null
        return when {
            to == StorageKind.FREEZER && from != StorageKind.FREEZER -> FreezerMove.INTO
            from == StorageKind.FREEZER && to != StorageKind.FREEZER -> FreezerMove.OUT
            else -> null
        }
    }

    /**
     * Why the form cannot move the batch to a freezer, or null: for a move that the freeze check permits (rule 11 of
     * the shared specification), and for a form that does not move the batch to a freezer.
     *
     * The check is for the batch as it is in the inventory, in the storage area that it has there: a new estimate for
     * the freezer must not make an expired batch good. Only the frozen date and the thawed date are those of the form,
     * because the person can remove them there.
     */
    fun freezeProblem(batch: Batch, product: Product, areas: List<StorageArea>, foods: FoodTable, today: CalendarDate): NoFreezeReason? {
        if (freezerMove(batch, areas) != FreezerMove.INTO) return null
        val from = areas.firstOrNull { it.id == batch.storageAreaId }?.kind ?: return null
        return FreezeCheck.of(product, batch.copy(frozenDate = frozenDate, thawedDate = thawedDate), from, today, foods).reason
    }

    /**
     * The action that saves the form, or null when a field has a problem.
     *
     * The change replaces all values of the batch (rule 7.2 of the shared specification). The date type and the opened
     * date are those of the form. Only a printed date gets the date type: an estimated date and a chosen date have
     * none.
     *
     * A form that moves the batch to a freezer gives it the frozen date of [today] and no thawed date, as "Move to
     * freezer" does. A form that moves the batch out of a freezer gives it the thawed date of [today], as "Move to
     * fridge" does. In each other case the two dates are those of the form.
     */
    fun action(batch: Batch, product: Product, areas: List<StorageArea>, foods: FoodTable, today: CalendarDate): InventoryAction.EditBatch? {
        val typed = QuantityText.parse(quantity) as? TypedQuantity.Value ?: return null
        if (areas.none { it.id == storageAreaId }) return null
        if (freezeProblem(batch, product, areas, foods, today) != null) return null
        val move = freezerMove(batch, areas)
        val edit = ChangeBody.BatchEdited(
            batchId = batch.id,
            quantity = typed.thousandths,
            storageAreaId = storageAreaId,
            dateAdded = dateAdded,
            expiry = ExpiryChoice.expiry(expiry, suggested(batch, product, areas, foods), dateType),
            openedDate = openedDate,
            frozenDate = if (move == FreezerMove.INTO) today else frozenDate,
            thawedDate = when (move) {
                FreezerMove.INTO -> null
                FreezerMove.OUT -> today
                null -> thawedDate
            },
        )
        return InventoryAction.EditBatch(edit)
    }

    companion object {
        /** The form that shows the batch as it is. */
        fun of(batch: Batch, decimalSeparator: Char) = BatchForm(
            quantity = QuantityText.format(batch.quantity, decimalSeparator),
            storageAreaId = batch.storageAreaId,
            dateAdded = batch.dateAdded,
            expiry = ExpiryInput.of(batch.expiry),
            dateType = batch.dateType,
            openedDate = batch.openedDate,
            frozenDate = batch.frozenDate,
            thawedDate = batch.thawedDate,
        )
    }
}

/** A move of a batch across the door of a freezer: into a freezer, or out of a freezer. */
enum class FreezerMove { INTO, OUT }

/**
 * What the person typed and selected in the form of a storage area.
 *
 * @property id The storage area that the form edits, or null for a new one.
 * @property checked True after the person selected "Save" one time. The form then shows the problem of the name.
 */
@Serializable
data class StorageAreaForm(val id: String?, val name: String, val kind: StorageKind, val checked: Boolean = false) {
    /** The problem of the name. Two storage areas cannot have the same name, because a tab shows only the name. */
    fun nameError(areas: List<StorageArea>, all: String): NameError? =
        Names.error(name, Names.MAX_AREA_LENGTH) { cleaned ->
            Names.same(cleaned, all) || areas.any { it.id != id && Names.same(it.name, cleaned) }
        }

    /** The action that saves the form, or null when the name has a problem. */
    fun action(areas: List<StorageArea>, all: String): InventoryAction.SaveStorageArea? =
        if (nameError(areas, all) != null) null else InventoryAction.SaveStorageArea(id, Names.clean(name), kind)

    companion object {
        /** The form for a new storage area, or for the [area]. A new storage area starts as a pantry. */
        fun of(area: StorageArea?) = StorageAreaForm(area?.id, area?.name.orEmpty(), area?.kind ?: StorageKind.PANTRY)
    }
}
