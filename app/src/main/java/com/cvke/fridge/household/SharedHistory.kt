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

internal suspend fun checkHistory(log: List<Change>) {
    val changes = HashMap<String, Change>()
    val undo = HashMap<String, Change>()
    val purchases = HashMap<String, Batch>()
    for (change in log) {
        requireLog(changes.put(change.id, change) == null, Conflict.ID)
        when (val body = change.body) {
            is ChangeBody.ChangeUndone -> {
                val target = changes[body.changeId] ?: throw LogConflict(Conflict.INVALID)
                requireLog(target.at < change.at && target.body !is ChangeBody.ChangeUndone)
                requireLog(undo.put(target.id, change) == null)
            }
            is ChangeBody.BatchAdded -> requireLog(purchases.put(body.batch.id, body.batch) == null, Conflict.ID)
            else -> Unit
        }
    }
    val sources = BatchSplits.sources(log)
    val quantities = BatchChecks()
    val cancelledPurchases = HashMap<String, Batch>()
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
                requireLog(part.productId == purchases[source]?.productId && source != id)
                val first = undo[change.id]
                val second = undo[BatchSplits.PART + id]
                requireLog(first == null && second == null || first != null && second != null &&
                    first.origin == second.origin && second.at == first.at + 1)
                val cancelledSource = if (first != null) cancelledPurchases[source] else null
                quantities.checkSplit(change.body as ChangeBody.BatchEdited, part, cancelledSource)
            }
            change.id.startsWith(BatchSplits.PART) -> {
                val id = change.id.removePrefix(BatchSplits.PART)
                requireLog(id in sources && (change.body as? ChangeBody.BatchAdded)?.batch?.id == id)
            }
        }
        val body = change.body
        if (change.id in undo) {
            if (body is ChangeBody.BatchAdded) cancelledPurchases[body.batch.id] = body.batch
            continue
        }
        when (body) {
            is ChangeBody.ChangeUndone -> {
                val target = changes.getValue(body.changeId)
                val targetBody = target.body
                if (targetBody is ChangeBody.BatchAdded) cancelledPurchases.remove(targetBody.batch.id)
                val batch = targetBody.batchIdOrNull()
                val product = batch?.let { purchases[it]?.productId } ?: targetBody.productIdOrNull()
                val latest = if (batch == null) lastProductChange[product] else lastBatchChange[batch]
                requireLog(latest == null || latest < target.at, Conflict.STOCK)
                val parent = productWrites[product]
                requireLog(parent == null || parent < target.at, Conflict.STOCK)
            }
            else -> {
                val batch = body.batchIdOrNull()
                if (batch != null) lastBatchChange[batch] = change.at
                val product = batch?.let { purchases[it]?.productId } ?: body.productIdOrNull()
                if (product != null) lastProductChange[product] = change.at
                if (product != null && batch == null) productWrites[product] = change.at
            }
        }
        quantities.apply(body)
    }
}

private fun ChangeBody.productIdOrNull() = when (this) {
    is ChangeBody.ProductSaved -> product.id
    is ChangeBody.ProductDeleted -> productId
    else -> null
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

    fun checkSplit(edit: ChangeBody.BatchEdited, part: Batch, cancelledSource: Batch?) {
        val before = batches[edit.batchId] ?: cancelledSource ?: throw LogConflict(Conflict.INVALID)
        requireLog(part.quantity in 1 until before.quantity &&
            before.edited(edit) == before.copy(quantity = before.quantity - part.quantity), Conflict.STOCK)
        val from = kinds[before.storageAreaId] ?: throw LogConflict(Conflict.INVALID)
        val to = kinds[part.storageAreaId] ?: throw LogConflict(Conflict.INVALID)
        val moved = before.copy(id = part.id, quantity = part.quantity, storageAreaId = part.storageAreaId)
        val expected = when {
            before.storageAreaId == part.storageAreaId -> {
                requireLog(before.openedDate == null && part.openedDate != null)
                moved.copy(openedDate = part.openedDate)
            }
            from == to -> moved
            to == StorageKind.FREEZER -> {
                requireLog(part.frozenDate != null)
                moved.copy(frozenDate = part.frozenDate, thawedDate = null)
            }
            from == StorageKind.FREEZER -> {
                requireLog(part.thawedDate != null)
                moved.copy(thawedDate = part.thawedDate)
            }
            before.expiry?.source == ExpirySource.ESTIMATED -> {
                requireLog(part.expiry == null || part.expiry?.source == ExpirySource.ESTIMATED)
                moved.copy(expiry = part.expiry)
            }
            else -> moved
        }
        requireLog(expected == part)
    }
}
