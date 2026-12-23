// Allocate a quantity to use or discard from the selected batches.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.GoodUntilDates
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.UseFirst
import com.cvke.fridge.core.UsePlan
import kotlinx.serialization.Serializable

@Serializable
data class TakeRequest(
    val productId: String,
    val batchIds: List<String>,
    val outcome: Outcome,
    val confirmSingle: Boolean = false,
)

data class TakeSource(val name: String, val unit: MeasureUnit?, val firstQuantity: Long, val available: Long, val hasDate: Boolean) {
    val oneLeft: Boolean get() = available == firstQuantity && available == 1_000L && (unit == null || unit in COUNTED_UNITS)

    fun check(text: String): TakeCheck = when (val typed = QuantityText.parse(text)) {
        is TypedQuantity.Error -> TakeCheck.Problem(typed)
        is TypedQuantity.Value -> if (typed.thousandths > available) TakeCheck.TooMuch else TakeCheck.Quantity(typed.thousandths)
    }

    companion object {
        fun restBatch(batches: List<Batch>, plan: UsePlan): String? {
            val byId = batches.associateBy { it.id }
            return plan.takes.firstOrNull { take ->
                val batch = byId[take.batchId]
                batch != null && take.quantity < batch.quantity && batch.openedDate == null
            }?.batchId
        }

        private val COUNTED_UNITS = setOf(MeasureUnit.PCS, MeasureUnit.PACK, MeasureUnit.BOTTLE, MeasureUnit.SLICE)

        fun of(inventory: Inventory, request: TakeRequest, foods: FoodTable): TakeSource? {
            val product = inventory.product(request.productId) ?: return null
            val requested = request.batchIds.distinct().mapNotNull(inventory::batch).filter { it.productId == product.id }
            val dates = GoodUntilDates(foods, listOf(product), inventory.storageAreas)
            val batches = UseFirst.order(requested, dates::of)
            val first = batches.firstOrNull() ?: return null
            return TakeSource(product.name, product.unit, first.quantity, batches.sumOf { it.quantity }, dates.of(first) != null)
        }
    }
}

fun TakeRequest.withoutDialog(inventory: Inventory, foods: FoodTable): InventoryAction.Take? {
    if (confirmSingle || batchIds.size != 1) return null
    return TakeSource.of(inventory, this, foods)?.takeIf { it.oneLeft }?.let {
        InventoryAction.Take(productId, batchIds, it.available, outcome)
    }
}

fun TakeRequest.leavesUnopenedRest(inventory: Inventory, foods: FoodTable, quantity: Long): Boolean {
    if (outcome != Outcome.USED) return false
    val product = inventory.product(productId) ?: return false
    val batches = batchIds.distinct().mapNotNull(inventory::batch)
    val dates = GoodUntilDates(foods, listOf(product), inventory.storageAreas)
    return TakeSource.restBatch(batches, UseFirst.plan(batches, productId, quantity, dates::of)) != null
}

sealed interface TakeCheck {
    data class Quantity(val thousandths: Long) : TakeCheck

    data class Problem(val error: TypedQuantity.Error) : TakeCheck

    data object TooMuch : TakeCheck
}
