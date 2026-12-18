// Check changes to saved products, batches and storage areas.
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
import com.cvke.fridge.lookup.FoodChoice
import com.cvke.fridge.lookup.FoodMatch
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

@Serializable
data class ProductForm(
    val name: String,
    val category: Category,
    val unit: MeasureUnit?,
    val note: String = "",
    val checked: Boolean = false,
    val categoryChosen: Boolean = false,
) {
    internal data class Match(val name: String, val id: String?, val category: Category?, val error: NameError?)

    private fun foodId(text: String, product: Product, foods: FoodTable, checkActive: () -> Unit): String? {
        if (Names.same(product.name, text)) return product.foodId
        val identified = FoodMatch.named(text, foods, checkActive)
        if (identified != FoodChoice.None) return identified.food?.id
        return product.foodId?.let(foods::food)?.takeIf { FoodMatch.gives(it, text, foods) }?.id
    }

    internal fun resolve(
        product: Product, products: FoodSuggestions.Products, foods: FoodTable, checkActive: () -> Unit = {},
    ): Match {
        checkActive()
        val previous = product.foodId?.let(foods::food)
        val id = foodId(name, product, foods, checkActive)
        val inferred = product.category == (previous?.category ?: Category.OTHER)
        val category = if (inferred) id?.let(foods::food)?.category ?: Category.OTHER else null
        return Match(name, id, category, nameError(product, products))
    }

    internal fun withMatch(match: Match): ProductForm =
        if (name != match.name || categoryChosen || match.category == null) this else copy(category = match.category)

    fun withName(text: String, product: Product, foods: FoodTable): ProductForm =
        copy(name = text).let { it.withMatch(it.resolve(product, FoodSuggestions.Products(emptyList()), foods)) }

    private fun nameError(product: Product, products: FoodSuggestions.Products): NameError? =
        Names.error(name, Names.MAX_FOOD_LENGTH) { cleaned -> products.nameInUse(cleaned, product.id) }

    internal fun nameError(product: Product, products: List<Product>): NameError? =
        nameError(product, FoodSuggestions.Products(products))

    internal fun action(product: Product, products: List<Product>, foods: FoodTable): InventoryAction.SaveProduct? =
        action(product, resolve(product, FoodSuggestions.Products(products), foods))

    internal fun action(product: Product, match: Match): InventoryAction.SaveProduct? {
        if (match.name != name || match.error != null) return null
        return InventoryAction.SaveProduct(
            product.copy(name = Names.clean(name), category = category, unit = unit, foodId = match.id, note = cleanNote(note)),
        )
    }

    companion object {
        fun of(product: Product) = ProductForm(product.name, product.category, product.unit, product.note.orEmpty())
    }
}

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

    fun suggested(batch: Batch, product: Product, areas: List<StorageArea>, foods: FoodTable): ExpiryDate? {
        val kind = areas.firstOrNull { it.id == storageAreaId }?.kind
        val estimate = if (kind == null) null else product.foodId?.let { foods.estimate(it, kind, dateAdded) }
        return ExpiryChoice.suggestionForEdit(batch, storageAreaId, dateAdded, estimate)
    }

    fun withExpiry(input: ExpiryInput): BatchForm = copy(expiry = input, dateType = dateType.takeIf { input is ExpiryInput.Printed })

    fun withScannedDate(scanned: ScannedDate): BatchForm =
        copy(expiry = ExpiryInput.Printed(scanned.date), dateType = scanned.dateType ?: dateType)

    fun openedDays(product: Product, areas: List<StorageArea>, foods: FoodTable): Int? =
        areas.firstOrNull { it.id == storageAreaId }?.let { foods.openedDays(product.foodId, it.kind) }

    fun freezerMove(batch: Batch, areas: List<StorageArea>): FreezerMove? {
        val from = areas.firstOrNull { it.id == batch.storageAreaId }?.kind ?: return null
        val to = areas.firstOrNull { it.id == storageAreaId }?.kind ?: return null
        return when {
            to == StorageKind.FREEZER && from != StorageKind.FREEZER -> FreezerMove.INTO
            from == StorageKind.FREEZER && to != StorageKind.FREEZER -> FreezerMove.OUT
            else -> null
        }
    }

    fun freezeProblem(batch: Batch, product: Product, areas: List<StorageArea>, foods: FoodTable, today: CalendarDate): NoFreezeReason? {
        if (freezerMove(batch, areas) != FreezerMove.INTO) return null
        val from = areas.firstOrNull { it.id == batch.storageAreaId }?.kind ?: return null
        return FreezeCheck.of(product, batch.copy(frozenDate = frozenDate, thawedDate = thawedDate), from, today, foods).reason
    }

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

enum class FreezerMove { INTO, OUT }

@Serializable
data class StorageAreaForm(val id: String?, val name: String, val kind: StorageKind, val checked: Boolean = false) {
    fun nameError(areas: List<StorageArea>, all: String): NameError? =
        Names.error(name, Names.MAX_AREA_LENGTH) { cleaned ->
            Names.same(cleaned, all) || areas.any { it.id != id && Names.same(it.name, cleaned) }
        }

    fun action(areas: List<StorageArea>, all: String): InventoryAction.SaveStorageArea? =
        if (nameError(areas, all) != null) null else InventoryAction.SaveStorageArea(id, Names.clean(name), kind)

    companion object {
        fun of(area: StorageArea?) = StorageAreaForm(area?.id, area?.name.orEmpty(), area?.kind ?: StorageKind.PANTRY)
    }
}
