// Select the batches to use first and distribute the requested quantity.
package com.cvke.fridge.core

data class Take(val batchId: String, val quantity: Long)

data class UsePlan(val takes: List<Take>, val shortfall: Long)

object UseFirst {
    fun order(batches: List<Batch>, goodUntil: (Batch) -> GoodUntil?): List<Batch> {
        val dates = batches.filter { it.isActive }.map { it to goodUntil(it)?.date }
        return dates.sortedWith(
            compareBy<Pair<Batch, CalendarDate?>, CalendarDate?>(nullsLast()) { it.second }
                .thenBy { it.first.dateAdded }
                .thenBy { it.first.id },
        ).map { it.first }
    }

    fun plan(batches: List<Batch>, productId: String, quantity: Long, goodUntil: (Batch) -> GoodUntil?): UsePlan {
        if (quantity <= 0) return UsePlan(emptyList(), 0L)
        val takes = mutableListOf<Take>()
        var left = quantity
        for (batch in order(batches.filter { it.productId == productId }, goodUntil)) {
            if (left == 0L) break
            val taken = minOf(left, batch.quantity)
            takes += Take(batch.id, taken)
            left -= taken
        }
        return UsePlan(takes, left)
    }
}
