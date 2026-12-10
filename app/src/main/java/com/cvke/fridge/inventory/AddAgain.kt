package com.cvke.fridge.inventory

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.Product

/**
 * The start values of the add form for a product that the person had before.
 *
 * @property storageAreaId The storage area of the newest batch of the product, or null when the product has no batch
 *   or that storage area is not there now.
 * @property quantity The usual quantity of a batch of the product, in thousandths, or null when it has no batch.
 */
data class AgainValues(val storageAreaId: String?, val quantity: Long?)

/**
 * A product of the list of recent foods.
 *
 * @property at The instant of the last add, use, or throw away of the product, in milliseconds from 1970.
 */
data class RecentFood(val product: Product, val at: Long)

/**
 * "Add again": a new batch of a product that the person had before, with the values of the earlier batches. The core
 * keeps a product when all its batches end, so the new batch goes to the same product, and the app makes no second
 * product. The form does not copy a date of an earlier batch: the date added is today, and the expiry date is the
 * estimated date from today, or no date when the food has no estimate.
 *
 * The shared specification has no rule for this yet. These are the smallest rules that work.
 */
object AddAgain {
    /** The largest number of products in the list of recent foods of the add form. */
    const val RECENT_COUNT = 5

    /** The largest number of products that [recent] gives. The person can hide some of them. */
    private const val RECENT_KEPT = 30

    private val recentOrder = Comparator<RecentFood> { a, b ->
        val atCmp = b.at.compareTo(a.at)
        if (atCmp != 0) atCmp else a.product.id.compareTo(b.product.id)
    }

    /** The start values for a new batch of the product. */
    fun values(inventory: Inventory, productId: String): AgainValues {
        val batches = ArrayList<Batch>()
        val allBatches = inventory.batches
        for (i in allBatches.indices) {
            val batch = allBatches[i]
            if (batch.productId == productId) batches.add(batch)
        }
        if (batches.isEmpty()) return AgainValues(null, null)
        if (batches.size > 1) batches.sortWith(newest)

        val newestAreaId = batches[0].storageAreaId
        val validAreaId = if (inventory.storageAreas.any { it.id == newestAreaId }) newestAreaId else null

        val taken = HashMap<String, Long>(batches.size * 2)
        val history = inventory.history
        for (i in history.indices) {
            val entry = history[i]
            if (entry.productId == productId) {
                taken[entry.batchId] = (taken[entry.batchId] ?: 0L) + entry.quantity
            }
        }
        val addedQuantities = ArrayList<Long>(batches.size)
        for (i in batches.indices) {
            val batch = batches[i]
            addedQuantities.add(batch.quantity + (taken[batch.id] ?: 0L))
        }
        return AgainValues(
            storageAreaId = validAreaId,
            quantity = usualQuantity(addedQuantities),
        )
    }

    /**
     * The quantity that the most batches had when they were added. With the same number of batches, the quantity of
     * the newer batch wins.
     *
     * @param newestFirst The quantity of each batch when it was added, the newest batch first.
     */
    fun usualQuantity(newestFirst: List<Long>): Long? {
        if (newestFirst.isEmpty()) return null
        if (newestFirst.size == 1) return newestFirst[0]
        val counts = HashMap<Long, Int>(newestFirst.size * 2)
        var most = 0
        for (i in newestFirst.indices) {
            val q = newestFirst[i]
            val c = (counts[q] ?: 0) + 1
            counts[q] = c
            if (c > most) most = c
        }
        for (i in newestFirst.indices) {
            val q = newestFirst[i]
            if (counts[q] == most) return q
        }
        return null
    }

    /**
     * The products that the person added, used, or threw away last, the newest first, with a product in the inventory
     * also. A change that was undone or that the core rejected does not count. Not more than 30 products.
     */
    fun recent(changes: List<Change>, inventory: Inventory): List<RecentFood> {
        if (changes.isEmpty() || inventory.products.isEmpty()) return emptyList()
        val products = HashMap<String, Product>(inventory.products.size * 4 / 3 + 1)
        for (i in inventory.products.indices) {
            val p = inventory.products[i]
            products[p.id] = p
        }
        val batchProduct = HashMap<String, String>(inventory.batches.size * 4 / 3 + 1)
        for (i in inventory.batches.indices) {
            val b = inventory.batches[i]
            batchProduct[b.id] = b.productId
        }
        val takenProduct = HashMap<String, String>(inventory.history.size * 4 / 3 + 1)
        for (i in inventory.history.indices) {
            val h = inventory.history[i]
            takenProduct[h.changeId] = h.productId
        }
        val rejected = if (inventory.rejected.isEmpty()) {
            null
        } else {
            HashSet<String>(inventory.rejected.size * 4 / 3 + 1).apply {
                for (i in inventory.rejected.indices) add(inventory.rejected[i].changeId)
            }
        }
        val last = HashMap<String, Long>(products.size * 4 / 3 + 1)
        for (i in changes.indices) {
            val change = changes[i]
            if (rejected != null && change.id in rejected) continue
            val body = change.body
            // An add that was undone has no batch in the inventory.
            val productId = if (body is ChangeBody.BatchAdded) batchProduct[body.batch.id] else takenProduct[change.id]
            if (productId != null && products.containsKey(productId)) {
                val prev = last[productId]
                if (prev == null || change.at > prev) last[productId] = change.at
            }
        }
        if (last.isEmpty()) return emptyList()
        val result = ArrayList<RecentFood>(last.size)
        for ((id, at) in last) {
            result.add(RecentFood(products.getValue(id), at))
        }
        result.sortWith(recentOrder)
        return if (result.size <= RECENT_KEPT) result else result.subList(0, RECENT_KEPT)
    }

    /**
     * Incrementally updates [previous] after [added] changes were applied without rejections, deletes, or undos.
     * Returns null when a full [recent] recomputation is needed.
     */
    fun updateRecent(previous: List<RecentFood>, added: List<Change>, inventory: Inventory): List<RecentFood>? {
        if (added.isEmpty()) return previous
        var list: ArrayList<RecentFood>? = null
        fun ensureMutable(): ArrayList<RecentFood> = list ?: ArrayList(previous).also { list = it }

        for (i in added.indices) {
            val change = added[i]
            when (val body = change.body) {
                is ChangeBody.ProductDeleted, is ChangeBody.BatchDeleted, is ChangeBody.ChangeUndone -> return null
                is ChangeBody.ProductSaved -> {
                    val current = list ?: previous
                    val idx = current.indexOfFirst { it.product.id == body.product.id }
                    if (idx >= 0) ensureMutable()[idx] = RecentFood(body.product, current[idx].at)
                }
                is ChangeBody.BatchAdded -> {
                    val product = inventory.product(body.batch.productId) ?: continue
                    upsertRecent(ensureMutable(), product, change.at)
                }
                is ChangeBody.BatchUsed -> {
                    val batch = inventory.batch(body.batchId) ?: continue
                    val product = inventory.product(batch.productId) ?: continue
                    upsertRecent(ensureMutable(), product, change.at)
                }
                is ChangeBody.BatchThrownAway -> {
                    val batch = inventory.batch(body.batchId) ?: continue
                    val product = inventory.product(batch.productId) ?: continue
                    upsertRecent(ensureMutable(), product, change.at)
                }
                is ChangeBody.BatchEdited,
                is ChangeBody.BatchOpened,
                is ChangeBody.BatchFrozen,
                is ChangeBody.BatchThawed,
                is ChangeBody.StorageAreaSaved,
                is ChangeBody.StorageAreaDeleted,
                -> {}
            }
        }
        val updated = list ?: return previous
        if (updated.size > 1) updated.sortWith(recentOrder)
        return if (updated.size <= RECENT_KEPT) updated else updated.subList(0, RECENT_KEPT)
    }

    private fun upsertRecent(list: ArrayList<RecentFood>, product: Product, at: Long) {
        for (i in list.indices) {
            val existing = list[i]
            if (existing.product.id == product.id) {
                list[i] = RecentFood(product, maxOf(existing.at, at))
                return
            }
        }
        list.add(RecentFood(product, at))
    }

    /**
     * The recent foods that the add form shows: not a product that the person removed from the list, unless it was
     * added, used, or thrown away after that. Not more than [limit].
     *
     * @param hidden The instant when the person removed each product from the list, by the identifier of the product.
     */
    fun shown(recent: List<RecentFood>, hidden: Map<String, Long>, limit: Int = RECENT_COUNT): List<Product> {
        if (recent.isEmpty() || limit <= 0) return emptyList()
        val result = ArrayList<Product>(minOf(limit, recent.size))
        for (i in recent.indices) {
            val food = recent[i]
            val hiddenAt = hidden[food.product.id]
            if (hiddenAt == null || food.at > hiddenAt) {
                result.add(food.product)
                if (result.size >= limit) break
            }
        }
        return result
    }

    /** True when the product has an active batch. */
    fun inStock(inventory: Inventory, productId: String): Boolean = inventory.activeBatches.any { it.productId == productId }

    /** The newest batch first: the later date added, and then the larger identifier, so that the order is fixed. */
    private val newest: Comparator<Batch> = Comparator { a, b ->
        val cmp = b.dateAdded.compareTo(a.dateAdded)
        if (cmp != 0) cmp else b.id.compareTo(a.id)
    }
}
