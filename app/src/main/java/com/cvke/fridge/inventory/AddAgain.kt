// Prepare purchase quantities, storage areas and recent products for the add form.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.Product

data class AgainValues(val storageAreaId: String?, val quantity: Long?)

data class RecentFood(val product: Product, val at: Long)

object AddAgain {
    const val RECENT_COUNT = 5

    private const val RECENT_KEPT = 30
    private val noPurchase = AgainValues(null, null)

    class Batches(inventory: Inventory, splitSources: Map<String, String> = emptyMap()) {
        private class Defaults(val usual: AgainValues, val latest: AgainValues)

        private val byProduct: Map<String, Defaults?>
        val active: Set<String> = inventory.batches.asSequence().filter { it.isActive }.mapTo(HashSet()) { it.productId }

        init {
            val areas = inventory.storageAreas.mapTo(HashSet()) { it.id }
            val byId = inventory.batches.associateBy { it.id }
            val purchases = HashMap<String, MutableList<Batch>>()
            val missing = inventory.history.asSequence().filter { byId[it.batchId]?.productId == it.productId }
                .groupingBy { it.batchId }.foldTo(HashMap(), 0L) { sum, entry -> sum + entry.quantity }
            for (id in inventory.batchIdsInAddOrder.asReversed()) {
                val batch = byId[id] ?: continue
                val batches = purchases.getOrPut(batch.productId) { mutableListOf() }
                val source = splitSources[id]
                if (source == null) {
                    batches.add(batch)
                } else if (byId[source]?.productId == batch.productId) {
                    missing[source] = (missing[source] ?: 0L) + batch.quantity + (missing[id] ?: 0L)
                }
            }
            byProduct = purchases.mapValues { (_, batches) ->
                if (batches.isEmpty()) return@mapValues null
                batches.sortByDescending { it.dateAdded }
                val newest = batches.first()
                val area = newest.storageAreaId.takeIf(areas::contains)
                fun purchased(batch: Batch) = batch.quantity + (missing[batch.id] ?: 0L)
                val latest = AgainValues(area, purchased(newest))
                val usual = if (batches.size <= 2) latest else AgainValues(area, usualQuantity(batches.map(::purchased)))
                Defaults(usual, latest)
            }
        }

        fun hasBatches(productId: String): Boolean = productId in byProduct

        fun values(productId: String, forScan: Boolean = false): AgainValues {
            val defaults = byProduct[productId] ?: return noPurchase
            return if (forScan) defaults.latest else defaults.usual
        }
    }

    fun usualQuantity(newestFirst: List<Long>): Long? {
        val counts = newestFirst.groupingBy { it }.eachCount()
        val most = counts.values.maxOrNull() ?: return null
        return newestFirst.first { counts.getValue(it) == most }
    }

    internal class Recent(val foods: List<RecentFood>, val lastAreaId: String?)

    internal fun lastAreaId(changes: List<Change>, inventory: Inventory, origin: String, splitSources: Map<String, String>): String? =
        recent(changes, inventory, origin, splitSources).lastAreaId

    fun recent(changes: List<Change>, inventory: Inventory, splitSources: Map<String, String> = BatchSplits.sources(changes)): List<RecentFood> =
        recent(changes, inventory, null, splitSources).foods

    internal fun recent(changes: List<Change>, inventory: Inventory, origin: String?, splitSources: Map<String, String>): Recent {
        val batchProduct = inventory.batches.associate { it.id to it.productId }
        val takenProduct = inventory.history.associate { it.changeId to it.productId }
        val rejected = inventory.rejected.mapTo(HashSet()) { it.changeId }
        val order = compareBy(Change::at, Change::id)
        var latest: Change? = null
        val last = HashMap<String, Long>()
        for (change in changes) {
            if (change.id in rejected) continue
            val body = change.body
            val productId = if (body is ChangeBody.BatchAdded) {
                val batch = body.batch
                if (batch.id in splitSources || batchProduct[batch.id] != batch.productId) continue
                if (change.origin == origin && (latest == null || order.compare(change, latest) > 0)) latest = change
                batch.productId
            } else takenProduct[change.id] ?: continue
            last[productId] = maxOf(last[productId] ?: change.at, change.at)
        }
        val areaId = (latest?.body as? ChangeBody.BatchAdded)?.batch?.storageAreaId
        val foods = last.entries.asSequence()
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .mapNotNull { (id, at) -> inventory.product(id)?.let { RecentFood(it, at) } }
            .take(RECENT_KEPT)
            .toList()
        return Recent(foods, areaId?.takeIf { inventory.storageAreas.any { area -> area.id == it } })
    }

    fun shown(recent: List<RecentFood>, hidden: Map<String, Long>, limit: Int = RECENT_COUNT): List<Product> {
        if (limit <= 0) return emptyList()
        return recent.asSequence()
            .filter { food -> hidden[food.product.id]?.let { food.at > it } ?: true }
            .take(limit)
            .map { it.product }
            .toList()
    }
}
