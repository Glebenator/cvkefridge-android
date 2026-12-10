package com.cvke.fridge.inventory

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.UseFirst
import com.cvke.fridge.core.UsePlan

/**
 * What the person wants to record as used or as thrown away: a product, and the batches that can give the quantity.
 * A card of My Fridge gives the batches of the product in one storage area. The screen of a food gives all batches of
 * the product, or one batch.
 */
data class TakeRequest(val productId: String, val batchIds: List<String>, val outcome: Outcome)

/**
 * The batches of a [TakeRequest] as they are in the inventory now.
 *
 * @property firstQuantity The quantity of the batch that is first in the use-first order, in thousandths. A form starts
 *   with it.
 * @property available The sum of the batches, in thousandths. The person cannot take more.
 */
data class TakeSource(val name: String, val unit: MeasureUnit?, val firstQuantity: Long, val available: Long) {
    /**
     * True when the batches have one item left: a quantity of 1 with no unit, or with a unit that counts items. Then
     * there is no quantity to choose. A quantity of 1 kg, 1 l or 1 cup can be divided, so it is not one item.
     */
    val oneLeft: Boolean get() = available == 1_000L && (unit == null || unit in COUNTED_UNITS)

    /** The quantity in the [text], a problem of the text, or [TooMuch]. */
    fun check(text: String): TakeCheck = when (val typed = QuantityText.parse(text)) {
        is TypedQuantity.Error -> TakeCheck.Problem(typed)
        is TypedQuantity.Value -> if (typed.thousandths > available) TakeCheck.TooMuch else TakeCheck.Quantity(typed.thousandths)
    }

    companion object {
        /**
         * The batch that keeps a part of its quantity after the [plan], when it has no opened date. It is null when
         * each batch of the plan ends, and when the batch with the rest has an opened date. A plan takes a part from
         * not more than one batch: the last one.
         *
         * ADR 0013 does not say what an opened date means for a batch with more than one piece. The app thus only
         * offers this, and the person decides.
         */
        fun restBatch(batches: List<Batch>, plan: UsePlan): String? {
            val byId = batches.associateBy { it.id }
            return plan.takes.firstOrNull { take ->
                val batch = byId[take.batchId]
                batch != null && take.quantity < batch.quantity && batch.openedDate == null
            }?.batchId
        }

        private val COUNTED_UNITS = setOf(MeasureUnit.PCS, MeasureUnit.PACK, MeasureUnit.BOTTLE, MeasureUnit.SLICE)

        /**
         * The source for the request, or null when the product or all of the batches are not there. [foods] gives the
         * opened days for the use-first order.
         */
        fun of(inventory: Inventory, request: TakeRequest, foods: FoodTable): TakeSource? {
            val product = inventory.product(request.productId) ?: return null
            val requested = ArrayList<Batch>(request.batchIds.size)
            val seen = if (request.batchIds.size > 1) HashSet<String>(request.batchIds.size * 2) else null
            for (i in request.batchIds.indices) {
                val id = request.batchIds[i]
                if (seen != null && !seen.add(id)) continue
                val batch = inventory.batch(id)
                if (batch != null && batch.productId == product.id) requested.add(batch)
            }
            val batches = UseFirst.order(requested, inventory.goodUntilDates(foods)::of)
            val first = batches.firstOrNull() ?: return null
            var available = 0L
            for (i in batches.indices) available += batches[i].quantity
            return TakeSource(product.name, product.unit, first.quantity, available)
        }
    }
}

/**
 * The action for the request with no dialog for a quantity: when the batches have only one item left (see
 * [TakeSource.oneLeft]), the action takes that item. Null when the person must choose a quantity, or when the batches
 * are not in the inventory.
 */
fun TakeRequest.withoutDialog(inventory: Inventory, foods: FoodTable): InventoryAction.Take? =
    TakeSource.of(inventory, this, foods)?.takeIf { it.oneLeft }?.let { InventoryAction.Take(productId, batchIds, it.available, outcome) }

/**
 * True when a use of [quantity] from the batches of the request leaves a part of a batch that has no opened date
 * ([TakeSource.restBatch]). The dialog then offers to record the rest as opened today. A throw away has no such offer.
 */
fun TakeRequest.leavesUnopenedRest(inventory: Inventory, foods: FoodTable, quantity: Long): Boolean {
    if (outcome != Outcome.USED) return false
    val batches = inventory.batches.filter { it.id in batchIds }
    return TakeSource.restBatch(batches, UseFirst.plan(batches, productId, quantity, inventory.goodUntilDates(foods)::of)) != null
}

/** The result of [TakeSource.check]. */
sealed interface TakeCheck {
    data class Quantity(val thousandths: Long) : TakeCheck

    data class Problem(val error: TypedQuantity.Error) : TakeCheck

    /** The quantity is more than the batches have. */
    data object TooMuch : TakeCheck
}
