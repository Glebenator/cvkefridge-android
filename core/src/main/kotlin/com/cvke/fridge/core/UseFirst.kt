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
    private class TimedBatch(val batch: Batch, val date: CalendarDate?)

    private val timedOrder = Comparator<TimedBatch> { a, b ->
        val ae = a.date
        val be = b.date
        val expCmp = when {
            ae == null && be == null -> 0
            ae == null -> 1
            be == null -> -1
            else -> ae.compareTo(be)
        }
        if (expCmp != 0) return@Comparator expCmp
        val addCmp = a.batch.dateAdded.compareTo(b.batch.dateAdded)
        if (addCmp != 0) return@Comparator addCmp
        a.batch.id.compareTo(b.batch.id)
    }

    /**
     * The active batches in the use-first order. A batch with a good-until date is first. Then the earlier
     * good-until date, the earlier date added, and the smaller identifier are first. The source of the good-until date
     * has no effect.
     */
    fun order(batches: List<Batch>, goodUntil: (Batch) -> GoodUntil?): List<Batch> {
        val size = batches.size
        if (size == 0) return emptyList()
        if (size == 1) return if (batches[0].isActive) batches else emptyList()
        val active = ArrayList<TimedBatch>(size)
        for (i in 0 until size) {
            val b = batches[i]
            if (b.isActive) active.add(TimedBatch(b, goodUntil(b)?.date))
        }
        if (active.size == 0) return emptyList()
        if (active.size == 1) return listOf(active[0].batch)
        active.sortWith(timedOrder)
        val result = ArrayList<Batch>(active.size)
        for (i in active.indices) result.add(active[i].batch)
        return result
    }

    /**
     * The plan to take [quantity] of a product from its active batches, in the use-first order. A quantity of 0 or
     * less gives an empty plan with a shortfall of 0.
     */
    fun plan(batches: List<Batch>, productId: String, quantity: Long, goodUntil: (Batch) -> GoodUntil?): UsePlan {
        var left = maxOf(quantity, 0L)
        if (left == 0L) return UsePlan(emptyList(), 0L)
        val matching = ArrayList<TimedBatch>()
        for (i in batches.indices) {
            val b = batches[i]
            if (b.productId == productId && b.isActive) matching.add(TimedBatch(b, goodUntil(b)?.date))
        }
        if (matching.size > 1) matching.sortWith(timedOrder)
        val takes = ArrayList<Take>(matching.size)
        for (i in matching.indices) {
            if (left == 0L) break
            val batch = matching[i].batch
            val taken = minOf(left, batch.quantity)
            takes.add(Take(batch.id, taken))
            left -= taken
        }
        return UsePlan(takes, left)
    }
}
