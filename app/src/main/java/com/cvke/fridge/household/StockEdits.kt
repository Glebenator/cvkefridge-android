// Append a reproducible decision while keeping both original histories intact.
package com.cvke.fridge.household

import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.inventory.BatchSplits
import com.cvke.fridge.lookup.Barcodes
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class StockEdits(private val common: Set<String>, private val log: List<Change>) {
    private val changes = log.associateBy { it.id }
    private val inactive = log.mapNotNullTo(HashSet()) { (it.body as? ChangeBody.ChangeUndone)?.changeId }
    val owners = buildMap {
        for (change in log) {
            val add = change.body as? ChangeBody.BatchAdded ?: continue
            put(add.batch.id, add.batch.productId)
        }
    }

    fun target(change: Change): Change {
        val undo = change.body as? ChangeBody.ChangeUndone ?: return change
        return changes.getValue(undo.changeId)
    }

    private fun food(body: ChangeBody) = body.productIdOrNull() ?: owners[body.batchIdOrNull()]

    fun describe(actions: List<Change>): List<StockAction> = actions.mapNotNull { change ->
        val source = target(change)
        if (source.id.startsWith(BatchSplits.SOURCE)) null
        else StockAction(source.body, change.at, change !== source, source.id.startsWith(BatchSplits.PART))
    }

    fun changed(source: HouseholdLog): Map<String, List<Change>> {
        val result = mutableMapOf<String, MutableList<Change>>()
        for (change in source.changes) {
            if (change.id in common || change.id in inactive) continue
            val action = target(change)
            if (action !== change && action.id !in common) continue
            val id = food(action.body) ?: continue
            result.getOrPut(id) { mutableListOf() }.add(change)
        }
        return result
    }

    suspend fun resolve(
        review: StockReview,
        answers: Map<String, String>,
        reject: Set<String>,
        used: List<ChangeBody.BatchUsed>,
    ): HouseholdLog {
        val replay = HashSet<String>()
        val rejected = HashSet<String>()
        val affected = Dependencies()
        for (id in reject) {
            val action = changes.getValue(id)
            val original = target(action)
            if (original !== action) replay += original.id else rejected += id
            affected.include(original)
        }
        val cancel = HashSet<String>()
        for (change in log) {
            currentCoroutineContext().ensureActive()
            if (change.body is ChangeBody.ChangeUndone || change.id in inactive) continue
            if (change.id !in rejected && !affected.touches(change)) {
                if (!change.id.startsWith(BatchSplits.SOURCE)) continue
                val part = changes.getValue(BatchSplits.PART + change.id.removePrefix(BatchSplits.SOURCE))
                if (!affected.touches(part)) continue
            }
            requireLog(change.id !in common, Conflict.STOCK)
            cancel += change.id
            affected.include(change)
            if (change.id !in rejected) replay += change.id
        }
        val writer = DecisionWriter(log, review, answers)
        for (change in log.asReversed()) {
            if (change.id !in cancel) continue
            when {
                change.id.startsWith(BatchSplits.PART) -> {
                    val source = BatchSplits.SOURCE + change.id.removePrefix(BatchSplits.PART)
                    requireLog(source in cancel)
                    writer.add(ChangeBody.ChangeUndone(source))
                }
                change.id.startsWith(BatchSplits.SOURCE) -> {
                    requireLog(BatchSplits.PART + change.id.removePrefix(BatchSplits.SOURCE) in cancel)
                    continue
                }
            }
            writer.add(ChangeBody.ChangeUndone(change.id))
        }
        for (change in log) {
            if (change.id !in replay) continue
            when {
                change.id.startsWith(BatchSplits.SOURCE) -> {
                    val part = BatchSplits.PART + change.id.removePrefix(BatchSplits.SOURCE)
                    requireLog(part in replay)
                    writer.split(change.body as ChangeBody.BatchEdited, changes.getValue(part).body as ChangeBody.BatchAdded)
                }
                change.id.startsWith(BatchSplits.PART) ->
                    requireLog(BatchSplits.SOURCE + change.id.removePrefix(BatchSplits.PART) in replay)
                else -> writer.repeatAction(change.body)
            }
        }
        for (body in used) writer.repeatAction(body)
        if (review.codes.isNotEmpty()) {
            checkHistory(writer.changes)
            val inventory = Inventory.replay(writer.changes)
            requireLog(inventory.rejected.isEmpty())
            for (choice in review.codes) {
                val owner = answers[choice.key]
                requireLog(owner == choice.here.id || owner == choice.there.id)
                val other = if (owner == choice.here.id) choice.there.id else choice.here.id
                val kept = owner?.let(inventory::product)?.barcode?.let(Barcodes::normalize)
                requireLog(kept == choice.code, Conflict.STOCK)
                val removed = inventory.product(other) ?: continue
                if (removed.barcode?.let(Barcodes::normalize) == choice.code) {
                    writer.add(ChangeBody.ProductSaved(removed.copy(barcode = null)))
                }
            }
        }
        return HouseholdLog.check(writer.changes)
    }

    private inner class Dependencies {
        private val batches = HashMap<String, Long>()
        private val foods = HashMap<String, Long>()
        private val anyWrite = HashMap<String, Long>()

        fun include(change: Change) {
            val id = food(change.body) ?: throw LogConflict(Conflict.STOCK)
            val batch = change.body.batchIdOrNull()
            anyWrite[id] = minOf(change.at, anyWrite[id] ?: Long.MAX_VALUE)
            if (batch == null) foods[id] = minOf(change.at, foods[id] ?: Long.MAX_VALUE)
            else batches[batch] = minOf(change.at, batches[batch] ?: Long.MAX_VALUE)
            if (change.id.startsWith(BatchSplits.SOURCE)) batches[change.id.removePrefix(BatchSplits.SOURCE)] = change.at
        }

        fun touches(change: Change): Boolean {
            val id = food(change.body) ?: return false
            val batch = change.body.batchIdOrNull()
            if (batch == null) return change.at >= (anyWrite[id] ?: Long.MAX_VALUE)
            return change.at >= minOf(foods[id] ?: Long.MAX_VALUE, batches[batch] ?: Long.MAX_VALUE)
        }
    }
}

private class DecisionWriter(log: List<Change>, review: StockReview, answers: Map<String, String>) {
    val changes = ArrayList(log)
    private val batches = HashMap<String, String>()
    private var serial = 0
    private var last = log.last().at
    private val origin: String

    init {
        val inputs = listOf(review.local.summary.digest, review.peer.summary.digest).sorted()
        val text = inputs.joinToString("/") + answers.toSortedMap().entries.joinToString { it.key + "=" + it.value }
        val id = MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).toHexString()
        origin = "review-" + id.take(32)
    }

    private fun nextId() = origin + "-" + ++serial

    fun add(body: ChangeBody, id: String = nextId()) {
        requireLog(changes.size < BackupLog.MAX_CHANGES && last < 253402300799999L, Conflict.LIMIT)
        changes += Change(id, ++last, origin, body)
    }

    fun split(source: ChangeBody.BatchEdited, part: ChangeBody.BatchAdded) {
        val id = nextId()
        batches[part.batch.id] = id
        add(source.copy(batchId = batches[source.batchId] ?: source.batchId), BatchSplits.SOURCE + id)
        add(ChangeBody.BatchAdded(part.batch.copy(id = id)), BatchSplits.PART + id)
    }

    fun repeatAction(body: ChangeBody) {
        val id = body.batchIdOrNull()?.let { batches[it] ?: it }
        val result = when (body) {
            is ChangeBody.BatchAdded -> {
                val batch = body.batch.copy(id = nextId())
                batches[body.batch.id] = batch.id
                ChangeBody.BatchAdded(batch)
            }
            is ChangeBody.BatchEdited -> body.copy(batchId = checkNotNull(id))
            is ChangeBody.BatchOpened -> body.copy(batchId = checkNotNull(id))
            is ChangeBody.BatchFrozen -> body.copy(batchId = checkNotNull(id))
            is ChangeBody.BatchThawed -> body.copy(batchId = checkNotNull(id))
            is ChangeBody.BatchUsed -> body.copy(batchId = checkNotNull(id))
            is ChangeBody.BatchThrownAway -> body.copy(batchId = checkNotNull(id))
            is ChangeBody.BatchDeleted -> body.copy(batchId = checkNotNull(id))
            is ChangeBody.ProductSaved, is ChangeBody.ProductDeleted -> body
            else -> throw LogConflict(Conflict.STOCK)
        }
        add(result)
    }
}
