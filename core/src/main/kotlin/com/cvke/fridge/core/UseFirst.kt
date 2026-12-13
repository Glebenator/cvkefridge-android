package com.cvke.fridge.core

/** A part of a use: the quantity to take from one batch. */
data class Take(val batchId: String, val quantity: Long)

/**
 * The plan of a use.
 *
 * @property takes The parts, in the use-first order.
 * @property shortfall The quantity that the batches could not give. It is 0 when they had enough.
 */
data class UsePlan(val takes: List<Take>, val shortfall: Long)

/**
 * The use-first order and the plan of a use. Rules 5.3 and 6 of `spec/rules.md`.
 *
 * Each function takes `goodUntil`, which gives the good-until date of a batch (rule 5.2). For the batches of an
 * inventory, use [GoodUntilDates.of]. For a batch with no opened date, the good-until date is the expiry date.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/UseFirst.swift` must give the same results for the same input.
 */
object UseFirst {
    /**
     * The active batches in the use-first order. A batch with a good-until date is first. Then the earlier
     * good-until date, the earlier date added, and the smaller identifier are first. The source of the good-until date
     * has no effect.
     */
    fun order(batches: List<Batch>, goodUntil: (Batch) -> GoodUntil?): List<Batch> {
        val dates = batches.filter { it.isActive }.map { it to goodUntil(it)?.date }
        return dates.sortedWith(
            compareBy<Pair<Batch, CalendarDate?>, CalendarDate?>(nullsLast()) { it.second }
                .thenBy { it.first.dateAdded }
                .thenBy { it.first.id },
        ).map { it.first }
    }

    /**
     * The plan to take [quantity] of a product from its active batches, in the use-first order. A quantity of 0 or
     * less gives an empty plan with a shortfall of 0.
     */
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
