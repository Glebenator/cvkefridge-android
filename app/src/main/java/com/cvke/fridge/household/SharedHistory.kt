// Check split pairs, complete Undo actions and exact quantities before core replay.
package com.cvke.fridge.household

import com.cvke.fridge.backup.checkSize
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.BatchSplits
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val MAX_REPLAY_VISITS = 32_000_000L

internal suspend fun checkHistory(log: List<Change>): Set<String> {
    val changes = HashMap<String, Change>()
    val undo = HashMap<String, Change>()
    val repeated = HashMap<String, Change>()
    val purchases = HashMap<String, Change>()
    for (change in log) {
        requireLog(changes.put(change.id, change) == null, Conflict.ID)
        when (val body = change.body) {
            is ChangeBody.ChangeUndone -> {
                val target = changes[body.changeId] ?: throw LogConflict(Conflict.INVALID)
                requireLog(target.at < change.at && target.body !is ChangeBody.ChangeUndone)
                val first = undo.putIfAbsent(target.id, change)
                if (first != null) {
                    requireLog(first.origin != change.origin && repeated.put(target.id, change) == null)
                }
            }
            is ChangeBody.BatchAdded -> requireLog(purchases.put(body.batch.id, change) == null, Conflict.ID)
            else -> Unit
        }
    }
    val sources = BatchSplits.sources(log)
    val quantities = BatchChecks()
    val splitWrites = SplitWrites(sources, purchases, undo)
    val lastBatchChange = HashMap<String, Long>()
    val lastProductChange = HashMap<String, Long>()
    val productWrites = HashMap<String, Long>()
    for (change in log) {
        currentCoroutineContext().ensureActive()
        when {
            change.id.startsWith(BatchSplits.SOURCE) -> {
                val id = change.id.removePrefix(BatchSplits.SOURCE)
                val source = sources[id] ?: throw LogConflict(Conflict.INVALID)
                val part = purchases.getValue(id)
                val purchase = purchases[source] ?: throw LogConflict(Conflict.INVALID)
                requireLog(source != id && purchase.at < change.at && part.batch.productId == purchase.batch.productId)
                val first = undo[change.id]
                val second = undo[part.id]
                val sourceUndo = undo[purchase.id]
                if (first == null) {
                    requireLog(second == null && sourceUndo == null)
                    quantities.checkSplit(change.body as ChangeBody.BatchEdited, part.batch)
                } else {
                    val otherFirst = repeated[change.id]
                    val otherSecond = repeated[part.id]
                    requireLog((otherFirst == null) == (otherSecond == null))
                    fun checkPair(start: Change) {
                        val end = if (second?.origin == start.origin) second else otherSecond
                        requireLog(end != null && start.at > part.at && end.origin == start.origin && end.at == start.at + 1 &&
                            (sourceUndo == null || end.at < sourceUndo.at))
                    }
                    checkPair(first)
                    if (otherFirst != null) checkPair(otherFirst)
                    quantities.checkCancelledSplit(change, part.batch, purchase.batch, splitWrites)
                }
            }
            change.id.startsWith(BatchSplits.PART) -> {
                val id = change.id.removePrefix(BatchSplits.PART)
                requireLog(id in sources && (change.body as? ChangeBody.BatchAdded)?.batch?.id == id)
            }
        }
        val body = change.body
        val cancelledBy = undo[change.id]
        splitWrites.record(change, cancelledBy)
        if (cancelledBy != null) continue
        when (body) {
            is ChangeBody.ChangeUndone -> {
                val target = changes.getValue(body.changeId)
                val targetBody = target.body
                val batch = targetBody.batchIdOrNull()
                val product = batch?.let { purchases[it]?.batch?.productId } ?: targetBody.productIdOrNull()
                if (target.origin == change.origin && target.id.isSplitId() && batch != null && product != null) {
                    splitWrites.checkUndo(target, batch, product)
                } else {
                    val latest = if (batch == null) lastProductChange[product] else lastBatchChange[batch]
                    requireLog(latest == null || latest < target.at, Conflict.STOCK)
                    val parent = productWrites[product]
                    requireLog(parent == null || parent < target.at, Conflict.STOCK)
                }
            }
            else -> {
                val batch = body.batchIdOrNull()
                if (batch != null) lastBatchChange[batch] = change.at
                val product = batch?.let { purchases[it]?.batch?.productId } ?: body.productIdOrNull()
                if (product != null) lastProductChange[product] = change.at
                if (product != null && batch == null) productWrites[product] = change.at
            }
        }
        quantities.apply(body)
    }
    return undo.keys
}

private val Change.batch get() = (body as ChangeBody.BatchAdded).batch

private fun String.isSplitId() = startsWith(BatchSplits.SOURCE) || startsWith(BatchSplits.PART)

private fun Change.isSplitOrUndo() = ((body as? ChangeBody.ChangeUndone)?.changeId ?: id).isSplitId()

private class SplitWrites(sources: Map<String, String>, purchases: Map<String, Change>, undo: Map<String, Change>) {
    private val batches = HashMap<String, Source>()
    private val products = HashMap<String, MutableMap<String, Change>>()
    private val areas = HashMap<String, Area>()
    private val lastFromPhone = HashMap<String, Change>()

    init {
        for ((part, source) in sources) {
            if (BatchSplits.SOURCE + part !in undo) continue
            batches.getOrPut(source) { Source() }
            products.getOrPut(purchases.getValue(part).batch.productId) { HashMap() }
        }
    }

    private class Source {
        val latest = HashMap<String, Change>()
        val writers = HashSet<String>()
        var lastUndo = Long.MIN_VALUE

        fun record(change: Change, undo: Change?) {
            writers += change.origin
            if (undo == null) {
                latest[change.origin] = change
            } else {
                writers += undo.origin
                lastUndo = maxOf(lastUndo, undo.at)
            }
        }
    }

    private class Area {
        val saved = HashMap<StorageKind, Long>()
        val lastWrite = HashMap<String, Long>()
    }

    fun record(change: Change, undo: Change?) {
        if (batches.isEmpty()) return
        val last = lastFromPhone.put(change.origin, change)
        if (last?.at == change.at) requireLog(!change.isSplitOrUndo() && !last.isSplitOrUndo(), Conflict.STOCK)
        val body = change.body
        if (body !is ChangeBody.BatchAdded) batches[body.batchIdOrNull()]?.record(change, undo)
        if (undo != null) return
        products[body.productIdOrNull()]?.set(change.origin, change)
        when (body) {
            is ChangeBody.StorageAreaSaved -> {
                val area = areas.getOrPut(body.id) { Area() }
                area.saved[body.kind] = change.at
                area.lastWrite[change.origin] = change.at
            }
            is ChangeBody.StorageAreaDeleted -> areas[body.storageAreaId]?.lastWrite?.set(change.origin, change.at)
            else -> Unit
        }
    }

    fun kinds(id: String, origin: String): Set<StorageKind> {
        if (id == StorageArea.fridge.id) return setOf(StorageKind.FRIDGE)
        if (id == StorageArea.freezer.id) return setOf(StorageKind.FREEZER)
        val area = areas[id] ?: throw LogConflict(Conflict.INVALID)
        val last = area.lastWrite[origin] ?: Long.MIN_VALUE
        return area.saved.filterValues { it >= last }.keys
    }

    fun sourceBefore(change: Change, source: Batch, active: Batch?): Batch? {
        val edits = batches.getValue(source.id)
        requireLog(edits.latest[change.origin]?.body !is ChangeBody.BatchDeleted &&
            products[source.productId]?.get(change.origin)?.body !is ChangeBody.ProductDeleted, Conflict.STOCK)
        if (edits.lastUndo >= change.at || edits.writers.any { it != change.origin }) return null
        return if (edits.latest.isEmpty()) source else active
    }

    fun checkUndo(target: Change, batch: String, product: String) {
        val latest = batches[batch]?.latest?.get(target.origin)
        val parent = products[product]?.get(target.origin)
        requireLog(latest == null || latest.at < target.at, Conflict.STOCK)
        requireLog(parent == null || parent.at < target.at, Conflict.STOCK)
    }
}

private class BatchChecks {
    private val batches = HashMap<String, Batch>()
    private val units = HashMap<String, MeasureUnit?>()
    private val kinds = hashMapOf(StorageArea.fridge.id to StorageKind.FRIDGE, StorageArea.freezer.id to StorageKind.FREEZER)
    private var applied = 0
    private var replayVisits = 0L

    private fun countScan() {
        replayVisits += applied
        checkSize(replayVisits <= MAX_REPLAY_VISITS)
    }

    fun apply(body: ChangeBody) {
        applied++
        when (body) {
            is ChangeBody.ProductSaved -> with(body.product) {
                if (id in units && units[id] != unit) {
                    countScan()
                    requireLog(batches.values.none { it.productId == id }, Conflict.STOCK)
                }
                units[id] = unit
            }
            is ChangeBody.ProductDeleted -> {
                countScan()
                units.remove(body.productId)
                batches.values.removeAll { it.productId == body.productId }
            }
            is ChangeBody.StorageAreaSaved -> {
                if (body.id in kinds && kinds[body.id] != body.kind) {
                    countScan()
                    requireLog(batches.values.none { it.isActive && it.storageAreaId == body.id }, Conflict.STOCK)
                }
                kinds[body.id] = body.kind
            }
            is ChangeBody.StorageAreaDeleted -> {
                countScan()
                kinds.remove(body.storageAreaId)
            }
            is ChangeBody.BatchAdded -> batches[body.batch.id] = body.batch
            is ChangeBody.BatchDeleted -> {
                countScan()
                batches.remove(body.batchId)
            }
            is ChangeBody.BatchEdited -> update(body.batchId) { edited(body) }
            is ChangeBody.BatchOpened -> update(body.batchId) { copy(openedDate = body.date) }
            is ChangeBody.BatchFrozen -> update(body.batchId) {
                copy(frozenDate = body.date, thawedDate = null, storageAreaId = body.storageAreaId)
            }
            is ChangeBody.BatchThawed -> update(body.batchId) { copy(thawedDate = body.date, storageAreaId = body.storageAreaId) }
            is ChangeBody.BatchUsed -> take(body.batchId, body.quantity)
            is ChangeBody.BatchThrownAway -> take(body.batchId, body.quantity)
            is ChangeBody.ChangeUndone -> Unit
        }
    }

    private inline fun update(id: String, action: Batch.() -> Batch) {
        val previous = batches[id] ?: throw LogConflict(Conflict.INVALID)
        batches[id] = previous.action()
    }

    private fun take(id: String, amount: Long) = update(id) {
        requireLog(amount in 1..quantity, Conflict.STOCK)
        copy(quantity = quantity - amount)
    }

    private fun Batch.edited(edit: ChangeBody.BatchEdited) = copy(
        quantity = edit.quantity, storageAreaId = edit.storageAreaId, dateAdded = edit.dateAdded, expiry = edit.expiry,
        openedDate = edit.openedDate, frozenDate = edit.frozenDate, thawedDate = edit.thawedDate,
    )

    fun checkSplit(edit: ChangeBody.BatchEdited, part: Batch) {
        val before = batches[edit.batchId] ?: throw LogConflict(Conflict.INVALID)
        checkRemainder(before, edit, part)
        val from = kinds[before.storageAreaId] ?: throw LogConflict(Conflict.INVALID)
        val to = kinds[part.storageAreaId] ?: throw LogConflict(Conflict.INVALID)
        requireLog(matchesPart(before, part, from, to))
    }

    fun checkCancelledSplit(change: Change, part: Batch, purchase: Batch, writes: SplitWrites) {
        val edit = change.body as ChangeBody.BatchEdited
        val before = writes.sourceBefore(change, purchase, batches[edit.batchId])
        if (before != null) checkRemainder(before, edit, part)
        val remainder = purchase.edited(edit)
        val from = writes.kinds(remainder.storageAreaId, change.origin)
        val to = writes.kinds(part.storageAreaId, change.origin)
        requireLog(from.any { start -> to.any { end -> matchesPart(remainder, part, start, end) } })
    }

    private fun checkRemainder(before: Batch, edit: ChangeBody.BatchEdited, part: Batch) {
        requireLog(part.quantity in 1 until before.quantity &&
            before.edited(edit) == before.copy(quantity = before.quantity - part.quantity), Conflict.STOCK)
    }

    private fun matchesPart(before: Batch, part: Batch, from: StorageKind, to: StorageKind): Boolean {
        val moved = before.copy(id = part.id, quantity = part.quantity, storageAreaId = part.storageAreaId)
        val expected = when {
            before.storageAreaId == part.storageAreaId -> {
                if (before.openedDate != null || part.openedDate == null) return false
                moved.copy(openedDate = part.openedDate)
            }
            from == to -> moved
            to == StorageKind.FREEZER -> {
                if (part.frozenDate == null) return false
                moved.copy(frozenDate = part.frozenDate, thawedDate = null)
            }
            from == StorageKind.FREEZER -> {
                if (part.thawedDate == null) return false
                moved.copy(thawedDate = part.thawedDate)
            }
            before.expiry?.source == ExpirySource.ESTIMATED -> {
                if (part.expiry != null && part.expiry?.source != ExpirySource.ESTIMATED) return false
                moved.copy(expiry = part.expiry)
            }
            else -> moved
        }
        return expected == part
    }
}
