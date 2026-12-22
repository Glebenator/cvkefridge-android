// Prepare one editable form for each purchase and plan one reversible inventory change.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.RejectionReason
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.inventory.FoodSuggestions.Products
import com.cvke.fridge.lookup.FoodLabel
import com.cvke.fridge.lookup.FoodMatch
import com.cvke.fridge.scan.ReceiptItem
import com.cvke.fridge.scan.ReceiptParser
import java.util.TreeMap
import java.util.TreeSet

internal enum class ReceiptCheck { NAME, AMOUNT, DUPLICATE }

internal data class ReceiptLine(
    val form: AddFoodForm,
    val selected: Boolean,
    val check: ReceiptCheck? = null,
    val separateName: String? = null,
    val scannedName: String? = null,
    val rememberName: Boolean = false,
    val suggested: Boolean = false,
) {
    val needsEdit get() = check == ReceiptCheck.DUPLICATE || form.quantity.isBlank()
}

internal class ReceiptReview(val lines: List<ReceiptLine>) {
    val selectedCount = lines.count { it.selected }

    fun select(index: Int, selected: Boolean): ReceiptReview {
        val line = lines[index]
        if (line.needsEdit || line.selected == selected) return this
        return replace(index, line.copy(selected = selected))
    }

    fun edit(index: Int, form: AddFoodForm, separateName: String? = null, rememberName: Boolean = false): ReceiptReview {
        val previous = lines.getOrNull(index)
        val suggested = previous?.suggested == true && Names.same(previous.form.name, form.name)
        return replace(index, ReceiptLine(
            form, selected = true, separateName = separateName, suggested = suggested,
            scannedName = previous?.scannedName, rememberName = rememberName,
        ))
    }

    fun date(index: Int, date: CalendarDate): ReceiptReview {
        val line = lines[index]
        return replace(index, line.copy(form = line.form.withExpiry(ExpiryInput.Printed(date))))
    }

    private fun replace(index: Int, line: ReceiptLine): ReceiptReview {
        val changed = lines.toMutableList()
        if (index == changed.size) changed.add(line) else changed[index] = line
        return ReceiptReview(changed)
    }

    companion object {
        private val measured = setOf(MeasureUnit.G, MeasureUnit.KG, MeasureUnit.L, MeasureUnit.ML, MeasureUnit.CUP)

        fun prepare(
            items: List<ReceiptItem>,
            stock: FoodStock,
            foods: FoodTable,
            areas: List<StorageArea>,
            lastAreaId: String?,
            openAreaId: String?,
            separator: Char,
            corrections: ReceiptCorrections? = null,
            checkActive: () -> Unit = {},
        ): ReceiptReview {
            val start = AddFoodForm.startArea(lastAreaId, openAreaId, areas)
            val products = stock.products
            val matches = HashMap<String, AddFoodForm>()
            val index = if (foods.foods.isEmpty()) null else FoodMatch.index(foods)
            val lines = items.map { item ->
                checkActive()
                val suggestion = corrections?.suggestion(item)?.takeUnless { products.ambiguous(it) || Names.same(it, item.name) }
                val name = suggestion ?: item.name
                val duplicate = products.ambiguous(name)
                val saved = if (duplicate) null else products.named(name)
                val initial = matches.getOrPut(saved?.name ?: item.name) {
                    val entry = if (saved != null) {
                        val previous = stock.batches.values(saved.id, forScan = true).copy(quantity = null)
                        AddFoodForm.again(saved, previous, start, separator).copy(note = "")
                    } else {
                        val form = AddFoodForm(storageAreaId = start).editingName(item.name)
                        val pending = form.pendingName ?: return@getOrPut form
                        form.withMatch(form.resolve(pending, foods, checkActive), foods, areas)
                    }
                    if (openAreaId == start) entry.withArea(start) else entry
                }
                val missingAmount = item.checkQuantity || item.unit == MeasureUnit.PCS && saved?.unit in measured
                val unit = if (item.unit == MeasureUnit.PCS && saved != null) saved.unit else item.unit
                val quantity = if (missingAmount) "" else QuantityText.format(item.quantity, separator)
                val amount = initial.copy(quantity = quantity, unit = unit, unitSpecified = true)
                val incompatible = saved != null && amount.product(products) == null
                val form = if (incompatible) amount.copy(selectedProductId = null) else amount
                val separate = if (incompatible && !missingAmount) form.separateName(products, foods, existing = null) else null
                val check = when {
                    duplicate -> ReceiptCheck.DUPLICATE
                    missingAmount -> ReceiptCheck.AMOUNT
                    item.checkName -> ReceiptCheck.NAME
                    saved == null && form.foodId == null && form.choices.isEmpty() &&
                        index?.termsIn(FoodLabel(item.name).stems.toSet()).isNullOrEmpty() -> ReceiptCheck.NAME
                    else -> null
                }
                ReceiptLine(
                    form, selected = check == null && separate == null && suggestion == null, check = check,
                    separateName = separate, scannedName = item.name, suggested = suggestion != null,
                )
            }
            return ReceiptReview(lines)
        }
    }
}

internal class AddReceipt(
    private val review: ReceiptReview,
    private val products: Products,
    private val areas: List<StorageArea>,
    private val reviewedOn: CalendarDate,
) : InventoryAction {
    val remembersNames = review.lines.any { it.selected && it.rememberName }

    fun corrections(saved: Map<String, String>, bodies: List<ChangeBody>) =
        ReceiptCorrections.update(saved, review.lines, bodies)

    fun plan(inventory: Inventory, foods: FoodTable, today: CalendarDate, newId: () -> String): Planned {
        if (review.selectedCount == 0) return Planned.Refused(RejectionReason.INVALID_QUANTITY)
        if (reviewedOn != today || areas != inventory.storageAreas || !products.matches(inventory.products)) return Planned.StockChanged
        val changes = ArrayList<ChangeBody>()
        val added = TreeMap<String, MutableList<Product>>(String.CASE_INSENSITIVE_ORDER)
        val names = TreeSet(String.CASE_INSENSITIVE_ORDER)
        fun productFor(purchase: InventoryAction.AddFood): String {
            purchase.productId?.let { return it }
            val sameName = added.getOrPut(purchase.name) { ArrayList() }
            val known = sameName.firstOrNull {
                it.foodId == purchase.foodId && it.unit == purchase.unit && it.category == purchase.category
            }
            if (known != null) return known.id
            val name = if (purchase.name !in names) purchase.name else {
                Names.separate(purchase.name, null) { products.named(it) != null || it in names }
            }
            names.add(name)
            val product = purchase.newProduct(newId(), name)
            changes.add(ChangeBody.ProductSaved(product))
            sameName.add(product)
            return product.id
        }
        for (line in review.lines) {
            if (!line.selected) continue
            val form = line.form
            if (line.needsEdit || !ReceiptParser.canSaveName(Names.clean(form.name)) ||
                (form.selectedProductId == null && products.ambiguous(form.name))
            ) return Planned.StockChanged
            val purchase = form.action(products, areas, foods, today) ?: return Planned.StockChanged
            if (line.separateName != null && (purchase.productId != null || purchase.name != line.separateName)) return Planned.StockChanged
            val productId = productFor(purchase)
            changes.add(purchase.newBatch(newId(), productId, today))
        }
        return Planned.Changes(changes, NoticeMessage.ReceiptAdded(review.selectedCount), undoable = true)
    }
}
