// Find the usual amount, storage area and recent products for repeat adds.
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

    fun values(inventory: Inventory, productId: String, forScan: Boolean = false): AgainValues =
        Batches(inventory).values(productId, forScan)

    class Batches(inventory: Inventory) {
        private val areas = inventory.storageAreas.mapTo(HashSet()) { it.id }
        private val byProduct: Map<String, List<Batch>>
        private val taken: Map<String, Long>
        val active: Set<String> = inventory.batches.asSequence().filter { it.isActive }.mapTo(HashSet()) { it.productId }

        init {
            val byId = inventory.batches.associateBy { it.id }
            byProduct = inventory.batchIdsInAddOrder.asReversed().asSequence().mapNotNull(byId::get).groupBy { it.productId }
            taken = inventory.history.asSequence().filter { byId[it.batchId]?.productId == it.productId }
                .groupingBy { it.batchId }.fold(0L) { sum, entry -> sum + entry.quantity }
        }

        fun hasBatches(productId: String): Boolean = productId in byProduct

        fun values(productId: String, forScan: Boolean = false): AgainValues {
            val batches = byProduct[productId] ?: return AgainValues(null, null)
            val newestFirst = if (forScan) batches.take(1) else batches.sortedByDescending { it.dateAdded }
            return AgainValues(
                storageAreaId = newestFirst.first().storageAreaId.takeIf(areas::contains),
                quantity = usualQuantity(newestFirst.map { it.quantity + (taken[it.id] ?: 0L) }),
            )
        }
    }

    fun usualQuantity(newestFirst: List<Long>): Long? {
        val counts = newestFirst.groupingBy { it }.eachCount()
        val most = counts.values.maxOrNull() ?: return null
        return newestFirst.first { counts.getValue(it) == most }
    }

    fun recent(changes: List<Change>, inventory: Inventory): List<RecentFood> {
        val batchProduct = inventory.batches.associate { it.id to it.productId }
        val takenProduct = inventory.history.associate { it.changeId to it.productId }
        val rejected = inventory.rejected.mapTo(HashSet()) { it.changeId }
        val products = inventory.products.associateBy { it.id }
        val last = HashMap<String, Long>()
        for (change in changes) {
            if (change.id in rejected) continue
            val body = change.body
            val productId = if (body is ChangeBody.BatchAdded) batchProduct[body.batch.id] else takenProduct[change.id]
            if (productId != null && products.containsKey(productId)) last[productId] = maxOf(last[productId] ?: change.at, change.at)
        }
        return last.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .take(RECENT_KEPT)
            .map { RecentFood(products.getValue(it.key), it.value) }
    }

    fun shown(recent: List<RecentFood>, hidden: Map<String, Long>, limit: Int = RECENT_COUNT): List<Product> {
        if (limit <= 0) return emptyList()
        return recent.asSequence()
            .filter { food -> hidden[food.product.id]?.let { food.at > it } ?: true }
            .take(limit)
            .map { it.product }
            .toList()
    }

    fun inStock(inventory: Inventory, productId: String): Boolean = inventory.activeBatches.any { it.productId == productId }
}
