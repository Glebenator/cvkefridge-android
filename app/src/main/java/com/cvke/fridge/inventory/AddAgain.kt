// Prepare purchase quantities, storage areas and recent products for the add form.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind

data class AgainValues(val storageAreaId: String?, val quantity: Long?)

data class RecentFood(val product: Product, val at: Long)

object AddAgain {
    const val RECENT_COUNT = 5

    private const val RECENT_KEPT = 30
    private val noPurchase = AgainValues(null, null)

    class Batches(
        inventory: Inventory,
        splitSources: Map<String, String> = emptyMap(),
        purchaseAreas: Map<String, String> = emptyMap(),
    ) {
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
                val area = (purchaseAreas[newest.id] ?: newest.storageAreaId).takeIf(areas::contains)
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

    internal class Recent(val foods: List<RecentFood>, val lastAreaId: String?, val purchaseAreas: Map<String, String>)

    private class PurchaseAreas {
        val original = HashMap<String, String>()
        private val moved = HashSet<String>()
        private val freezers = hashSetOf(StorageArea.freezer.id)

        fun record(body: ChangeBody) {
            when (body) {
                is ChangeBody.StorageAreaSaved ->
                    if (body.kind == StorageKind.FREEZER) freezers.add(body.id) else freezers.remove(body.id)
                is ChangeBody.BatchAdded -> {
                    original[body.batch.id] = body.batch.storageAreaId
                    moved.remove(body.batch.id)
                }
                is ChangeBody.BatchFrozen -> moved.add(body.batchId)
                is ChangeBody.BatchThawed -> moved.add(body.batchId)
                is ChangeBody.BatchEdited -> {
                    val id = body.batchId
                    val from = original[id] ?: return
                    val to = body.storageAreaId
                    if (from == to || id in moved) return
                    if ((from in freezers) != (to in freezers)) moved.add(id) else original[id] = to
                }
                else -> Unit
            }
        }
    }

    internal fun lastAreaId(changes: List<Change>, inventory: Inventory, origin: String, splitSources: Map<String, String>): String? =
        recent(changes, inventory, origin, splitSources).lastAreaId

    fun recent(changes: List<Change>, inventory: Inventory, splitSources: Map<String, String> = BatchSplits.sources(changes)): List<RecentFood> =
        recent(changes, inventory, null, splitSources).foods

    internal fun recent(changes: List<Change>, inventory: Inventory, origin: String?, splitSources: Map<String, String>): Recent {
        val batchProduct = inventory.batches.associate { it.id to it.productId }
        val takenProduct = inventory.history.associate { it.changeId to it.productId }
        val skipped = inventory.rejected.mapTo(HashSet()) { it.changeId }
        val order = compareBy(Change::at, Change::id)
        var ordered = true
        for ((index, change) in changes.withIndex()) {
            val undo = change.body as? ChangeBody.ChangeUndone
            if (undo != null && change.id !in skipped) skipped.add(undo.changeId)
            if (index > 0 && order.compare(changes[index - 1], change) > 0) ordered = false
        }
        val areas = PurchaseAreas()
        var latest: Change? = null
        val last = HashMap<String, Long>()
        for (change in if (ordered) changes else changes.sortedWith(order)) {
            if (change.id in skipped) continue
            val body = change.body
            areas.record(body)
            val productId = if (body is ChangeBody.BatchAdded) {
                val batch = body.batch
                if (batch.id in splitSources || batchProduct[batch.id] != batch.productId) continue
                if (change.origin == origin) latest = change
                batch.productId
            } else takenProduct[change.id] ?: continue
            last[productId] = maxOf(last[productId] ?: change.at, change.at)
        }
        val areaId = (latest?.body as? ChangeBody.BatchAdded)?.batch?.let { areas.original[it.id] }
        val foods = last.entries.asSequence()
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .mapNotNull { (id, at) -> inventory.product(id)?.let { RecentFood(it, at) } }
            .take(RECENT_KEPT)
            .toList()
        return Recent(foods, areaId?.takeIf { inventory.storageAreas.any { area -> area.id == it } }, areas.original)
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
