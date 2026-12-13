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

    /** The start values for a new batch of the product. */
    fun values(inventory: Inventory, productId: String): AgainValues {
        val batches = inventory.batches.filter { it.productId == productId }
        if (batches.isEmpty()) return AgainValues(null, null)
        val taken = inventory.history.filter { it.productId == productId }
            .groupingBy { it.batchId }.fold(0L) { sum, entry -> sum + entry.quantity }
        val newestFirst = batches.sortedWith(newest)
        return AgainValues(
            storageAreaId = newestFirst.first().storageAreaId.takeIf { id -> inventory.storageAreas.any { it.id == id } },
            quantity = usualQuantity(newestFirst.map { it.quantity + (taken[it.id] ?: 0L) }),
        )
    }

    /**
     * The quantity that the most batches had when they were added. With the same number of batches, the quantity of
     * the newer batch wins.
     *
     * @param newestFirst The quantity of each batch when it was added, the newest batch first.
     */
    fun usualQuantity(newestFirst: List<Long>): Long? {
        val counts = newestFirst.groupingBy { it }.eachCount()
        val most = counts.values.maxOrNull() ?: return null
        return newestFirst.first { counts.getValue(it) == most }
    }

    /**
     * The products that the person added, used, or threw away last, the newest first, with a product in the inventory
     * also. A change that was undone or that the core rejected does not count. Not more than 30 products.
     */
    fun recent(changes: List<Change>, inventory: Inventory): List<RecentFood> {
        val batchProduct = inventory.batches.associate { it.id to it.productId }
        val takenProduct = inventory.history.associate { it.changeId to it.productId }
        val rejected = inventory.rejected.mapTo(HashSet()) { it.changeId }
        val products = inventory.products.associateBy { it.id }
        val last = HashMap<String, Long>()
        for (change in changes) {
            if (change.id in rejected) continue
            val body = change.body
            // An add that was undone has no batch in the inventory.
            val productId = if (body is ChangeBody.BatchAdded) batchProduct[body.batch.id] else takenProduct[change.id]
            if (productId != null && products.containsKey(productId)) last[productId] = maxOf(last[productId] ?: change.at, change.at)
        }
        return last.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .take(RECENT_KEPT)
            .map { RecentFood(products.getValue(it.key), it.value) }
    }

    /**
     * The recent foods that the add form shows: not a product that the person removed from the list, unless it was
     * added, used, or thrown away after that. Not more than [limit].
     *
     * @param hidden The instant when the person removed each product from the list, by the identifier of the product.
     */
    fun shown(recent: List<RecentFood>, hidden: Map<String, Long>, limit: Int = RECENT_COUNT): List<Product> {
        if (limit <= 0) return emptyList()
        return recent.asSequence()
            .filter { food -> hidden[food.product.id]?.let { food.at > it } ?: true }
            .take(limit)
            .map { it.product }
            .toList()
    }

    /** True when the product has an active batch. */
    fun inStock(inventory: Inventory, productId: String): Boolean = inventory.activeBatches.any { it.productId == productId }

    /** The newest batch first: the later date added, and then the larger identifier, so that the order is fixed. */
    private val newest: Comparator<Batch> = compareByDescending<Batch> { it.dateAdded }.thenByDescending { it.id }
}
