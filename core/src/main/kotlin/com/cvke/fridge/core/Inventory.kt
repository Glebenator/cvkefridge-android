package com.cvke.fridge.core

/**
 * What a use did to a batch.
 *
 * @property key The text of the value in the shared specification.
 */
enum class Outcome(val key: String) {
    USED("used"),
    THROWN_AWAY("thrownAway");

    companion object {
        fun fromKey(key: String): Outcome? = when (key) {
            "used" -> USED
            "thrownAway" -> THROWN_AWAY
            else -> null
        }
    }
}

/** One use or throw away of a batch. [quantity] is the quantity that was taken. */
data class HistoryEntry(
    val changeId: String,
    val batchId: String,
    val productId: String,
    val quantity: Long,
    val outcome: Outcome,
    val date: CalendarDate,
)

/**
 * Why a change cannot apply.
 *
 * @property key The text of the value in the shared specification.
 */
enum class RejectionReason(val key: String) {
    UNKNOWN_PRODUCT("unknownProduct"),
    UNKNOWN_STORAGE_AREA("unknownStorageArea"),
    UNKNOWN_BATCH("unknownBatch"),
    UNKNOWN_CHANGE("unknownChange"),
    FIXED_STORAGE_AREA("fixedStorageArea"),
    STORAGE_AREA_IN_USE("storageAreaInUse"),
    INVALID_QUANTITY("invalidQuantity"),
    DUPLICATE_BATCH("duplicateBatch"),
    BATCH_ENDED("batchEnded"),
    CANNOT_UNDO("cannotUndo");

    companion object {
        fun fromKey(key: String): RejectionReason? = when (key) {
            "unknownProduct" -> UNKNOWN_PRODUCT
            "unknownStorageArea" -> UNKNOWN_STORAGE_AREA
            "unknownBatch" -> UNKNOWN_BATCH
            "unknownChange" -> UNKNOWN_CHANGE
            "fixedStorageArea" -> FIXED_STORAGE_AREA
            "storageAreaInUse" -> STORAGE_AREA_IN_USE
            "invalidQuantity" -> INVALID_QUANTITY
            "duplicateBatch" -> DUPLICATE_BATCH
            "batchEnded" -> BATCH_ENDED
            "cannotUndo" -> CANNOT_UNDO
            else -> null
        }
    }
}

/** A change that could not apply, and the reason. */
data class Rejection(val changeId: String, val reason: RejectionReason)

/**
 * The inventory: the result of the replay of a change log.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/Inventory.swift` must give the same results for the same input.
 *
 * @property products The products, sorted by identifier.
 * @property storageAreas The storage areas, sorted by identifier.
 * @property batches All batches, active and ended, sorted by identifier.
 * @property history The uses and throw aways, in the order of the replay.
 * @property rejected The changes that could not apply, in the order of the replay.
 */
data class Inventory(
    val products: List<Product>,
    val storageAreas: List<StorageArea>,
    val batches: List<Batch>,
    val history: List<HistoryEntry>,
    val rejected: List<Rejection>,
) {
    @Volatile
    private var cachedActiveBatches: List<Batch>? = null

    /**
     * Target change identifiers referenced by an earlier `ChangeUndone` that was rejected as `UNKNOWN_CHANGE`.
     * If a later append supplies one of these identifiers, a full [replay] is required so rule 7.3 can resolve it.
     */
    var unresolvedUndoTargets: Set<String> = emptySet()
        private set

    /** The batches with a quantity above 0. */
    val activeBatches: List<Batch>
        get() = cachedActiveBatches ?: java.util.Collections.unmodifiableList(batches.filter { it.isActive }).also {
            cachedActiveBatches = it
        }

    /**
     * Applies [added] changes incrementally on top of this inventory.
     *
     * The caller guarantees that [added] is already sorted in `(at, id)` order, every change in [added] has an instant
     * strictly greater than all changes already replayed into this inventory, every change identifier is new, and no
     * change in [added] is [ChangeBody.ChangeUndone]. Under these conditions, the result equals [replay] of the full
     * combined log.
     */
    fun applyAppended(added: List<Change>): Inventory {
        if (added.isEmpty()) return this
        var nextProducts = products
        var nextAreas = storageAreas
        var nextBatches = batches
        var nextHistory = history
        var nextRejected = rejected
        var nextActive: List<Batch>? = cachedActiveBatches

        var productsMut: ArrayList<Product>? = null
        var areasMut: ArrayList<StorageArea>? = null
        var batchesMut: ArrayList<Batch>? = null
        var activeMut: ArrayList<Batch>? = null
        var historyMut: ArrayList<HistoryEntry>? = null
        var rejectedMut: ArrayList<Rejection>? = null

        fun editProducts(): ArrayList<Product> = productsMut ?: ArrayList(nextProducts).also {
            productsMut = it
            nextProducts = it
        }

        fun editAreas(): ArrayList<StorageArea> = areasMut ?: ArrayList(nextAreas).also {
            areasMut = it
            nextAreas = it
        }

        fun editBatches(): ArrayList<Batch> = batchesMut ?: ArrayList(nextBatches).also {
            batchesMut = it
            nextBatches = it
        }

        fun editActive(): ArrayList<Batch>? {
            val base = nextActive ?: return null
            return activeMut ?: ArrayList(base).also {
                activeMut = it
                nextActive = it
            }
        }

        fun editHistory(): ArrayList<HistoryEntry> = historyMut ?: ArrayList(nextHistory).also {
            historyMut = it
            nextHistory = it
        }

        fun editRejected(): ArrayList<Rejection> = rejectedMut ?: ArrayList(nextRejected).also {
            rejectedMut = it
            nextRejected = it
        }

        for (i in added.indices) {
            val change = added[i]
            val reason: RejectionReason? = when (val body = change.body) {
                is ChangeBody.ProductSaved -> {
                    val list = editProducts()
                    val idx = findProduct(list, body.product.id)
                    if (idx >= 0) list[idx] = body.product else list.add(-idx - 1, body.product)
                    null
                }
                is ChangeBody.ProductDeleted -> {
                    val idx = findProduct(nextProducts, body.productId)
                    if (idx < 0) {
                        RejectionReason.UNKNOWN_PRODUCT
                    } else {
                        editProducts().removeAt(idx)
                        editBatches().removeAll { it.productId == body.productId }
                        editActive()?.removeAll { it.productId == body.productId }
                        editHistory().removeAll { it.productId == body.productId }
                        null
                    }
                }
                is ChangeBody.StorageAreaSaved -> {
                    if (isFixedArea(body.id)) {
                        RejectionReason.FIXED_STORAGE_AREA
                    } else {
                        val area = StorageArea(body.id, body.name, body.kind, fixed = false)
                        val list = editAreas()
                        val idx = findArea(list, body.id)
                        if (idx >= 0) list[idx] = area else list.add(-idx - 1, area)
                        null
                    }
                }
                is ChangeBody.StorageAreaDeleted -> {
                    if (isFixedArea(body.storageAreaId)) {
                        RejectionReason.FIXED_STORAGE_AREA
                    } else {
                        val idx = findArea(nextAreas, body.storageAreaId)
                        val inUse = nextActive?.any { it.storageAreaId == body.storageAreaId }
                            ?: nextBatches.any { it.storageAreaId == body.storageAreaId && it.isActive }
                        if (idx < 0) {
                            RejectionReason.UNKNOWN_STORAGE_AREA
                        } else if (inUse) {
                            RejectionReason.STORAGE_AREA_IN_USE
                        } else {
                            editAreas().removeAt(idx)
                            null
                        }
                    }
                }
                is ChangeBody.BatchAdded -> {
                    val batch = body.batch
                    val bIdx = findBatch(nextBatches, batch.id)
                    when {
                        bIdx >= 0 -> RejectionReason.DUPLICATE_BATCH
                        findProduct(nextProducts, batch.productId) < 0 -> RejectionReason.UNKNOWN_PRODUCT
                        findArea(nextAreas, batch.storageAreaId) < 0 -> RejectionReason.UNKNOWN_STORAGE_AREA
                        batch.quantity <= 0 -> RejectionReason.INVALID_QUANTITY
                        else -> {
                            editBatches().add(-bIdx - 1, batch)
                            editActive()?.let { act ->
                                val aIdx = findBatch(act, batch.id)
                                if (aIdx < 0) act.add(-aIdx - 1, batch) else act[aIdx] = batch
                            }
                            null
                        }
                    }
                }
                is ChangeBody.BatchEdited -> {
                    val bIdx = findBatch(nextBatches, body.batchId)
                    when {
                        bIdx < 0 -> RejectionReason.UNKNOWN_BATCH
                        findArea(nextAreas, body.storageAreaId) < 0 -> RejectionReason.UNKNOWN_STORAGE_AREA
                        body.quantity <= 0 -> RejectionReason.INVALID_QUANTITY
                        else -> {
                            val list = editBatches()
                            val updated = list[bIdx].copy(
                                quantity = body.quantity,
                                storageAreaId = body.storageAreaId,
                                dateAdded = body.dateAdded,
                                expiry = body.expiry,
                                openedDate = body.openedDate,
                                frozenDate = body.frozenDate,
                                thawedDate = body.thawedDate,
                            )
                            list[bIdx] = updated
                            editActive()?.let { act ->
                                val aIdx = findBatch(act, updated.id)
                                if (aIdx >= 0) act[aIdx] = updated else act.add(-aIdx - 1, updated)
                            }
                            null
                        }
                    }
                }
                is ChangeBody.BatchOpened -> {
                    val bIdx = findBatch(nextBatches, body.batchId)
                    when {
                        bIdx < 0 -> RejectionReason.UNKNOWN_BATCH
                        nextBatches[bIdx].quantity == 0L -> RejectionReason.BATCH_ENDED
                        else -> {
                            val list = editBatches()
                            val updated = list[bIdx].copy(openedDate = body.date)
                            list[bIdx] = updated
                            editActive()?.let { act ->
                                val aIdx = findBatch(act, updated.id)
                                if (aIdx >= 0) act[aIdx] = updated
                            }
                            null
                        }
                    }
                }
                is ChangeBody.BatchFrozen -> {
                    val bIdx = findBatch(nextBatches, body.batchId)
                    when {
                        bIdx < 0 -> RejectionReason.UNKNOWN_BATCH
                        nextBatches[bIdx].quantity == 0L -> RejectionReason.BATCH_ENDED
                        findArea(nextAreas, body.storageAreaId) < 0 -> RejectionReason.UNKNOWN_STORAGE_AREA
                        else -> {
                            val list = editBatches()
                            val updated = list[bIdx].copy(
                                storageAreaId = body.storageAreaId,
                                frozenDate = body.date,
                                thawedDate = null,
                            )
                            list[bIdx] = updated
                            editActive()?.let { act ->
                                val aIdx = findBatch(act, updated.id)
                                if (aIdx >= 0) act[aIdx] = updated
                            }
                            null
                        }
                    }
                }
                is ChangeBody.BatchThawed -> {
                    val bIdx = findBatch(nextBatches, body.batchId)
                    when {
                        bIdx < 0 -> RejectionReason.UNKNOWN_BATCH
                        nextBatches[bIdx].quantity == 0L -> RejectionReason.BATCH_ENDED
                        findArea(nextAreas, body.storageAreaId) < 0 -> RejectionReason.UNKNOWN_STORAGE_AREA
                        else -> {
                            val list = editBatches()
                            val updated = list[bIdx].copy(
                                storageAreaId = body.storageAreaId,
                                thawedDate = body.date,
                            )
                            list[bIdx] = updated
                            editActive()?.let { act ->
                                val aIdx = findBatch(act, updated.id)
                                if (aIdx >= 0) act[aIdx] = updated
                            }
                            null
                        }
                    }
                }
                is ChangeBody.BatchUsed -> {
                    val bIdx = findBatch(nextBatches, body.batchId)
                    when {
                        bIdx < 0 -> RejectionReason.UNKNOWN_BATCH
                        body.quantity <= 0 -> RejectionReason.INVALID_QUANTITY
                        nextBatches[bIdx].quantity == 0L -> RejectionReason.BATCH_ENDED
                        else -> {
                            val list = editBatches()
                            val batch = list[bIdx]
                            val taken = minOf(body.quantity, batch.quantity)
                            val updated = batch.copy(quantity = batch.quantity - taken)
                            list[bIdx] = updated
                            editActive()?.let { act ->
                                val aIdx = findBatch(act, updated.id)
                                if (aIdx >= 0) {
                                    if (updated.isActive) act[aIdx] = updated else act.removeAt(aIdx)
                                }
                            }
                            editHistory().add(HistoryEntry(change.id, body.batchId, batch.productId, taken, Outcome.USED, body.date))
                            null
                        }
                    }
                }
                is ChangeBody.BatchThrownAway -> {
                    val bIdx = findBatch(nextBatches, body.batchId)
                    when {
                        bIdx < 0 -> RejectionReason.UNKNOWN_BATCH
                        body.quantity <= 0 -> RejectionReason.INVALID_QUANTITY
                        nextBatches[bIdx].quantity == 0L -> RejectionReason.BATCH_ENDED
                        else -> {
                            val list = editBatches()
                            val batch = list[bIdx]
                            val taken = minOf(body.quantity, batch.quantity)
                            val updated = batch.copy(quantity = batch.quantity - taken)
                            list[bIdx] = updated
                            editActive()?.let { act ->
                                val aIdx = findBatch(act, updated.id)
                                if (aIdx >= 0) {
                                    if (updated.isActive) act[aIdx] = updated else act.removeAt(aIdx)
                                }
                            }
                            editHistory().add(HistoryEntry(change.id, body.batchId, batch.productId, taken, Outcome.THROWN_AWAY, body.date))
                            null
                        }
                    }
                }
                is ChangeBody.BatchDeleted -> {
                    val bIdx = findBatch(nextBatches, body.batchId)
                    if (bIdx < 0) {
                        RejectionReason.UNKNOWN_BATCH
                    } else {
                        editBatches().removeAt(bIdx)
                        editActive()?.let { act ->
                            val aIdx = findBatch(act, body.batchId)
                            if (aIdx >= 0) act.removeAt(aIdx)
                        }
                        editHistory().removeAll { it.batchId == body.batchId }
                        null
                    }
                }
                is ChangeBody.ChangeUndone -> error("ChangeUndone requires a full replay")
            }
            if (reason != null) editRejected().add(Rejection(change.id, reason))
        }

        val finalProducts = if (productsMut != null) java.util.Collections.unmodifiableList(productsMut) else nextProducts
        val finalAreas = if (areasMut != null) java.util.Collections.unmodifiableList(areasMut) else nextAreas
        val finalBatches = if (batchesMut != null) java.util.Collections.unmodifiableList(batchesMut) else nextBatches
        val finalHistory = if (historyMut != null) java.util.Collections.unmodifiableList(historyMut) else nextHistory
        val finalRejected = if (rejectedMut != null) java.util.Collections.unmodifiableList(rejectedMut) else nextRejected
        val finalActive = if (activeMut != null) java.util.Collections.unmodifiableList(activeMut) else nextActive
        return Inventory(finalProducts, finalAreas, finalBatches, finalHistory, finalRejected).also {
            it.cachedActiveBatches = finalActive
            it.unresolvedUndoTargets = unresolvedUndoTargets
        }
    }

    /** Finds a product by identifier in O(log n) using binary search on [products]. */
    fun product(id: String): Product? {
        val idx = findProduct(products, id)
        return if (idx >= 0) products[idx] else null
    }

    /** Finds a batch by identifier in O(log n) using binary search on [batches]. */
    fun batch(id: String): Batch? {
        val idx = findBatch(batches, id)
        return if (idx >= 0) batches[idx] else null
    }

    /**
     * Finds the good-until date of each batch of this inventory, with the opened days and the days for the freezer of
     * [foods] (rule 5.2).
     */
    fun goodUntilDates(foods: FoodTable): GoodUntilDates = GoodUntilDates(foods, products, storageAreas)

    companion object {
        private val changeOrder = Comparator<Change> { a, b ->
            val cmp = a.at.compareTo(b.at)
            if (cmp != 0) cmp else a.id.compareTo(b.id)
        }
        private val productOrder = Comparator<Product> { a, b -> a.id.compareTo(b.id) }
        private val areaOrder = Comparator<StorageArea> { a, b -> a.id.compareTo(b.id) }
        private val batchOrder = Comparator<Batch> { a, b -> a.id.compareTo(b.id) }

        private fun isFixedArea(id: String) = id == StorageArea.fridge.id || id == StorageArea.freezer.id

        private fun findProduct(list: List<Product>, id: String): Int {
            var low = 0
            var high = list.size - 1
            while (low <= high) {
                val mid = (low + high) ushr 1
                val cmp = list[mid].id.compareTo(id)
                when {
                    cmp < 0 -> low = mid + 1
                    cmp > 0 -> high = mid - 1
                    else -> return mid
                }
            }
            return -(low + 1)
        }

        private fun findArea(list: List<StorageArea>, id: String): Int {
            var low = 0
            var high = list.size - 1
            while (low <= high) {
                val mid = (low + high) ushr 1
                val cmp = list[mid].id.compareTo(id)
                when {
                    cmp < 0 -> low = mid + 1
                    cmp > 0 -> high = mid - 1
                    else -> return mid
                }
            }
            return -(low + 1)
        }

        private fun findBatch(list: List<Batch>, id: String): Int {
            var low = 0
            var high = list.size - 1
            while (low <= high) {
                val mid = (low + high) ushr 1
                val cmp = list[mid].id.compareTo(id)
                when {
                    cmp < 0 -> low = mid + 1
                    cmp > 0 -> high = mid - 1
                    else -> return mid
                }
            }
            return -(low + 1)
        }

        /**
         * The inventory that results from the changes (rule 7 of `spec/rules.md`). The changes can be in any order
         * and can contain the same change more than once.
         */
        fun replay(changes: List<Change>): Inventory {
            if (changes.isEmpty()) {
                return Inventory(
                    products = emptyList(),
                    storageAreas = listOf(StorageArea.freezer, StorageArea.fridge),
                    batches = emptyList(),
                    history = emptyList(),
                    rejected = emptyList(),
                )
            }

            // 1. and 2. Check if already sorted and unique in a single linear pass; also detect undos and deletes.
            val n = changes.size
            var sorted = true
            var hasUndo = false
            var hasBatchDelete = false
            var hasProductDelete = false
            var prev = changes[0]
            when (prev.body) {
                is ChangeBody.ChangeUndone -> hasUndo = true
                is ChangeBody.BatchDeleted -> hasBatchDelete = true
                is ChangeBody.ProductDeleted -> hasProductDelete = true
                else -> {}
            }
            for (i in 1 until n) {
                val curr = changes[i]
                when (curr.body) {
                    is ChangeBody.ChangeUndone -> hasUndo = true
                    is ChangeBody.BatchDeleted -> hasBatchDelete = true
                    is ChangeBody.ProductDeleted -> hasProductDelete = true
                    else -> {}
                }
                if (sorted) {
                    val atCmp = prev.at.compareTo(curr.at)
                    if (atCmp > 0 || (atCmp == 0 && prev.id >= curr.id)) sorted = false
                }
                prev = curr
            }

            val ordered: List<Change>
            if (sorted) {
                // Still must deduplicate by id in case the same id appeared at two different instants.
                val seen = HashSet<String>(n * 4 / 3 + 1)
                var hasDuplicate = false
                for (i in 0 until n) {
                    if (!seen.add(changes[i].id)) {
                        hasDuplicate = true
                        break
                    }
                }
                ordered = if (!hasDuplicate) {
                    changes
                } else {
                    val dedupSeen = HashSet<String>(n * 4 / 3 + 1)
                    ArrayList<Change>(n).apply {
                        for (i in 0 until n) {
                            val c = changes[i]
                            if (dedupSeen.add(c.id)) add(c)
                        }
                    }
                }
            } else {
                val copy = ArrayList<Change>(changes)
                copy.sortWith(changeOrder)
                val seen = HashSet<String>(n * 4 / 3 + 1)
                val unique = ArrayList<Change>(n)
                for (i in 0 until n) {
                    val c = copy[i]
                    if (seen.add(c.id)) unique.add(c)
                }
                ordered = unique
            }

            // 3. Find the undone changes only when the log actually contains at least one ChangeUndone.
            var undone: HashSet<String>? = null
            var undoRejections: HashMap<String, RejectionReason>? = null
            var unresolvedTargets: HashSet<String>? = null
            if (hasUndo) {
                val byId = HashMap<String, Change>(ordered.size * 4 / 3 + 1)
                for (i in ordered.indices) {
                    val c = ordered[i]
                    byId[c.id] = c
                }
                val undoneSet = HashSet<String>()
                val undoRej = HashMap<String, RejectionReason>()
                for (i in ordered.indices) {
                    val change = ordered[i]
                    val body = change.body as? ChangeBody.ChangeUndone ?: continue
                    val target = byId[body.changeId]
                    when {
                        target == null -> {
                            undoRej[change.id] = RejectionReason.UNKNOWN_CHANGE
                            (unresolvedTargets ?: HashSet<String>().also { unresolvedTargets = it }).add(body.changeId)
                        }
                        target.body is ChangeBody.ChangeUndone -> undoRej[change.id] = RejectionReason.CANNOT_UNDO
                        else -> undoneSet.add(target.id)
                    }
                }
                if (undoneSet.isNotEmpty()) undone = undoneSet
                if (undoRej.isNotEmpty()) undoRejections = undoRej
            }

            // 4. and 5. Apply the changes.
            val state = State(ordered.size, hasBatchDelete, hasProductDelete)
            for (i in ordered.indices) {
                val change = ordered[i]
                if (undone != null && change.id in undone) continue
                val reason = state.apply(change, undoRejections?.get(change.id))
                if (reason != null) state.rejected.add(Rejection(change.id, reason))
            }

            val sortedProducts = java.util.Collections.unmodifiableList(ArrayList<Product>(state.products.values).apply { sortWith(productOrder) })
            val sortedAreas = java.util.Collections.unmodifiableList(ArrayList<StorageArea>(state.areas.values).apply { sortWith(areaOrder) })
            val sortedBatches = java.util.Collections.unmodifiableList(ArrayList<Batch>(state.batches.values).apply { sortWith(batchOrder) })
            return Inventory(
                products = sortedProducts,
                storageAreas = sortedAreas,
                batches = sortedBatches,
                history = java.util.Collections.unmodifiableList(state.compactedHistory()),
                rejected = java.util.Collections.unmodifiableList(state.rejected),
            ).also {
                if (unresolvedTargets != null) it.unresolvedUndoTargets = java.util.Collections.unmodifiableSet(unresolvedTargets)
            }
        }
    }

    private class State(expectedChanges: Int, trackBatchHistory: Boolean, trackProductHistory: Boolean) {
        val products = HashMap<String, Product>(minOf(expectedChanges / 4 + 16, 4096))
        val areas = HashMap<String, StorageArea>(8).apply {
            put(StorageArea.fridge.id, StorageArea.fridge)
            put(StorageArea.freezer.id, StorageArea.freezer)
        }
        val batches = HashMap<String, Batch>(expectedChanges / 2 + 16)
        private val activeByArea = HashMap<String, Int>(8)
        private val history = ArrayList<HistoryEntry?>(expectedChanges / 2 + 16)
        private val historyByBatch = if (trackBatchHistory) HashMap<String, ArrayList<Int>>(expectedChanges / 2 + 16) else null
        private val historyByProduct = if (trackProductHistory) HashMap<String, ArrayList<Int>>(minOf(expectedChanges / 4 + 16, 4096)) else null
        private var deletedHistoryCount = 0
        val rejected = ArrayList<Rejection>()

        private fun adjustActive(areaId: String, delta: Int) {
            val next = (activeByArea[areaId] ?: 0) + delta
            if (next <= 0) activeByArea.remove(areaId) else activeByArea[areaId] = next
        }

        fun compactedHistory(): List<HistoryEntry> {
            if (deletedHistoryCount == 0) {
                @Suppress("UNCHECKED_CAST")
                return history as List<HistoryEntry>
            }
            val result = ArrayList<HistoryEntry>(history.size - deletedHistoryCount)
            for (i in history.indices) {
                val entry = history[i]
                if (entry != null) result.add(entry)
            }
            return result
        }

        /** Applies one change. The result is the reason when the change cannot apply, or null. */
        fun apply(change: Change, undoRejection: RejectionReason?): RejectionReason? {
            when (val body = change.body) {
                is ChangeBody.ProductSaved -> products[body.product.id] = body.product
                is ChangeBody.ProductDeleted -> {
                    if (products.remove(body.productId) == null) return RejectionReason.UNKNOWN_PRODUCT
                    val iter = batches.values.iterator()
                    while (iter.hasNext()) {
                        val b = iter.next()
                        if (b.productId == body.productId) {
                            if (b.isActive) adjustActive(b.storageAreaId, -1)
                            iter.remove()
                            historyByBatch?.remove(b.id)
                        }
                    }
                    val indices = historyByProduct?.remove(body.productId)
                    if (indices != null) {
                        for (j in indices.indices) {
                            val idx = indices[j]
                            if (history[idx] != null) {
                                history[idx] = null
                                deletedHistoryCount++
                            }
                        }
                    }
                }
                is ChangeBody.StorageAreaSaved -> {
                    if (isFixedArea(body.id)) return RejectionReason.FIXED_STORAGE_AREA
                    areas[body.id] = StorageArea(body.id, body.name, body.kind, fixed = false)
                }
                is ChangeBody.StorageAreaDeleted -> {
                    if (isFixedArea(body.storageAreaId)) return RejectionReason.FIXED_STORAGE_AREA
                    if (body.storageAreaId !in areas) return RejectionReason.UNKNOWN_STORAGE_AREA
                    if ((activeByArea[body.storageAreaId] ?: 0) > 0) return RejectionReason.STORAGE_AREA_IN_USE
                    areas.remove(body.storageAreaId)
                }
                is ChangeBody.BatchAdded -> {
                    val batch = body.batch
                    if (batch.id in batches) return RejectionReason.DUPLICATE_BATCH
                    if (batch.productId !in products) return RejectionReason.UNKNOWN_PRODUCT
                    if (batch.storageAreaId !in areas) return RejectionReason.UNKNOWN_STORAGE_AREA
                    if (batch.quantity <= 0) return RejectionReason.INVALID_QUANTITY
                    batches[batch.id] = batch
                    adjustActive(batch.storageAreaId, 1)
                }
                is ChangeBody.BatchEdited -> {
                    val batch = batches[body.batchId] ?: return RejectionReason.UNKNOWN_BATCH
                    if (body.storageAreaId !in areas) return RejectionReason.UNKNOWN_STORAGE_AREA
                    if (body.quantity <= 0) return RejectionReason.INVALID_QUANTITY
                    if (batch.isActive) {
                        if (batch.storageAreaId != body.storageAreaId) {
                            adjustActive(batch.storageAreaId, -1)
                            adjustActive(body.storageAreaId, 1)
                        }
                    } else {
                        adjustActive(body.storageAreaId, 1)
                    }
                    batches[batch.id] = batch.copy(
                        quantity = body.quantity,
                        storageAreaId = body.storageAreaId,
                        dateAdded = body.dateAdded,
                        expiry = body.expiry,
                        openedDate = body.openedDate,
                        frozenDate = body.frozenDate,
                        thawedDate = body.thawedDate,
                    )
                }
                is ChangeBody.BatchOpened -> {
                    val batch = batches[body.batchId] ?: return RejectionReason.UNKNOWN_BATCH
                    if (batch.quantity == 0L) return RejectionReason.BATCH_ENDED
                    batches[batch.id] = batch.copy(openedDate = body.date)
                }
                is ChangeBody.BatchFrozen -> {
                    val batch = batches[body.batchId] ?: return RejectionReason.UNKNOWN_BATCH
                    moveRejection(batch, body.storageAreaId)?.let { return it }
                    if (batch.storageAreaId != body.storageAreaId) {
                        adjustActive(batch.storageAreaId, -1)
                        adjustActive(body.storageAreaId, 1)
                    }
                    batches[batch.id] = batch.copy(storageAreaId = body.storageAreaId, frozenDate = body.date, thawedDate = null)
                }
                is ChangeBody.BatchThawed -> {
                    val batch = batches[body.batchId] ?: return RejectionReason.UNKNOWN_BATCH
                    moveRejection(batch, body.storageAreaId)?.let { return it }
                    if (batch.storageAreaId != body.storageAreaId) {
                        adjustActive(batch.storageAreaId, -1)
                        adjustActive(body.storageAreaId, 1)
                    }
                    batches[batch.id] = batch.copy(storageAreaId = body.storageAreaId, thawedDate = body.date)
                }
                is ChangeBody.BatchUsed -> return take(change.id, body.batchId, body.quantity, Outcome.USED, body.date)
                is ChangeBody.BatchThrownAway ->
                    return take(change.id, body.batchId, body.quantity, Outcome.THROWN_AWAY, body.date)
                is ChangeBody.BatchDeleted -> {
                    val removed = batches.remove(body.batchId) ?: return RejectionReason.UNKNOWN_BATCH
                    if (removed.isActive) adjustActive(removed.storageAreaId, -1)
                    val indices = historyByBatch?.remove(body.batchId)
                    if (indices != null) {
                        for (j in indices.indices) {
                            val idx = indices[j]
                            if (history[idx] != null) {
                                history[idx] = null
                                deletedHistoryCount++
                            }
                        }
                    }
                }
                is ChangeBody.ChangeUndone -> return undoRejection
            }
            return null
        }

        /**
         * Why a `batchFrozen` or a `batchThawed` change cannot move [batch] to the storage area, or null: the batch
         * has ended, or the storage area is not there. The checks are in this order.
         */
        private fun moveRejection(batch: Batch, storageAreaId: String): RejectionReason? = when {
            batch.quantity == 0L -> RejectionReason.BATCH_ENDED
            storageAreaId !in areas -> RejectionReason.UNKNOWN_STORAGE_AREA
            else -> null
        }

        private fun take(changeId: String, batchId: String, quantity: Long, outcome: Outcome, date: CalendarDate): RejectionReason? {
            val batch = batches[batchId] ?: return RejectionReason.UNKNOWN_BATCH
            if (quantity <= 0) return RejectionReason.INVALID_QUANTITY
            if (batch.quantity == 0L) return RejectionReason.BATCH_ENDED
            val taken = minOf(quantity, batch.quantity)
            val remaining = batch.quantity - taken
            if (remaining == 0L) adjustActive(batch.storageAreaId, -1)
            batches[batchId] = batch.copy(quantity = remaining)
            val idx = history.size
            history.add(HistoryEntry(changeId, batchId, batch.productId, taken, outcome, date))
            historyByBatch?.getOrPut(batchId) { ArrayList(2) }?.add(idx)
            historyByProduct?.getOrPut(batch.productId) { ArrayList(4) }?.add(idx)
            return null
        }
    }
}
