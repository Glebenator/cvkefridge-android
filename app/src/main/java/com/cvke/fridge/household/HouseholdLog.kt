// Check the backup limits and combine compatible Android inventory histories.
package com.cvke.fridge.household

import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.backup.BackupTooLarge
import com.cvke.fridge.backup.InvalidBackup
import com.cvke.fridge.backup.checkSize
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ChangeCodec
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.inventory.BatchSplits
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class Conflict { STOCK, BARCODE, ID, INVALID, LIMIT }

internal class LogConflict(
    val reason: Conflict,
    val review: StockReview? = null,
    val different: Boolean = false,
) : IOException()

internal fun requireLog(valid: Boolean, reason: Conflict = Conflict.INVALID) {
    if (!valid) throw LogConflict(reason)
}

internal data class LogSummary(val count: Int, val bytes: Int, val digest: String)

internal class HouseholdLog private constructor(
    val changes: List<Change>,
    val inventory: Inventory,
    val summary: LogSummary,
    private val cancelled: Set<String>,
) {
    suspend fun merge(other: HouseholdLog): HouseholdLog {
        if (summary == other.summary) return this
        val byId = changes.associateByTo(HashMap()) { it.id }
        val common = HashSet<String>()
        for (change in other.changes) {
            val previous = byId.put(change.id, change) ?: continue
            requireLog(previous == change, Conflict.ID)
            common += change.id
        }
        requireLog(byId.size <= BackupLog.MAX_CHANGES, Conflict.LIMIT)
        checkSharedSplits(other, common, byId)
        other.checkSharedSplits(this, common, byId)
        if (common.size == other.changes.size) return this
        if (common.size == changes.size) return other
        val left = ChangesSinceSync(changes, cancelled, common, byId, inventory, other.inventory, other.cancelled)
        val right = ChangesSinceSync(other.changes, other.cancelled, common, byId, other.inventory, inventory, cancelled)
        val overlap = StockOverlap()
        left.collect(right, overlap)
        right.collect(left, overlap)
        requireLog(!overlap.area, Conflict.STOCK)
        val combined = byId.values.sortedWith(order)
        if (overlap.isEmpty) {
            try {
                return check(combined)
            } catch (failure: LogConflict) {
                if (failure.reason != Conflict.BARCODE) throw failure
            }
        }
        val reason = if (overlap.isEmpty) Conflict.BARCODE else Conflict.STOCK
        val review = StockReview.create(this, other, common, combined, overlap)
        throw LogConflict(reason, review)
    }

    private fun checkSharedSplits(other: HouseholdLog, common: Set<String>, byId: Map<String, Change>) {
        if (cancelled.isEmpty()) return
        val batches = HashMap<String, Long>()
        val products = HashMap<String, Long>()
        for (id in cancelled) {
            if (id !in common || id in other.cancelled || !id.startsWith(BatchSplits.SOURCE)) continue
            val source = byId.getValue(id)
            val batch = (source.body as ChangeBody.BatchEdited).batchId
            val part = byId.getValue(BatchSplits.PART + id.removePrefix(BatchSplits.SOURCE))
            val product = (part.body as ChangeBody.BatchAdded).batch.productId
            batches[batch] = minOf(batches[batch] ?: source.at, source.at)
            products[product] = minOf(products[product] ?: source.at, source.at)
        }
        if (batches.isEmpty()) return
        for (id in common) {
            if (id in cancelled || id in other.cancelled) continue
            val change = byId.getValue(id)
            val split = batches[change.body.batchIdOrNull()] ?: products[change.body.productIdOrNull()] ?: continue
            requireLog(change.at < split, Conflict.STOCK)
        }
    }

    companion object {
        val order = compareBy(Change::at, Change::id)

        suspend fun check(log: List<Change>): HouseholdLog = try {
            checkSize(log.size <= BackupLog.MAX_CHANGES)
            val ordered = if ((1 until log.size).all { order.compare(log[it - 1], log[it]) <= 0 }) log else log.sortedWith(order)
            val summary = summarize(ordered)
            val cancelled = checkHistory(ordered)
            val checked = BackupLog.from(ordered)
            HouseholdLog(ordered, checked.inventory, summary, cancelled)
        } catch (_: BackupTooLarge) {
            throw LogConflict(Conflict.LIMIT)
        } catch (invalid: InvalidBackup) {
            throw LogConflict(if (invalid.duplicateBarcode) Conflict.BARCODE else Conflict.INVALID)
        } catch (_: java.nio.charset.CharacterCodingException) {
            throw LogConflict(Conflict.INVALID)
        }

        suspend fun summarize(ordered: List<Change>): LogSummary {
            val hash = MessageDigest.getInstance("SHA-256")
            var size = 0
            for (change in ordered) {
                currentCoroutineContext().ensureActive()
                val line = encode(change)
                size += line.size + 1
                checkSize(size <= BackupLog.MAX_BYTES)
                hash.update(line)
                hash.update(10)
            }
            return LogSummary(ordered.size, size, hash.digest().toHexString())
        }

        fun encode(change: Change): ByteArray {
            val bytes = ChangeCodec.encode(change).encodeToByteArray(throwOnInvalidSequence = true)
            checkSize(bytes.size <= BackupLog.MAX_LINE_BYTES)
            return bytes
        }
    }
}

private class ChangesSinceSync(
    log: List<Change>,
    cancelled: Set<String>,
    common: Set<String>,
    byId: Map<String, Change>,
    private val inventory: Inventory,
    peer: Inventory,
    peerCancelled: Set<String>,
) {
    private val products = HashSet<String>()
    private val changedIdentity = HashSet<String>()
    private val batchProducts = HashSet<String>()
    private val changedPacks = HashSet<String>()
    private val batches = HashSet<String>()
    private val exclusiveBatches = HashSet<String>()
    private val opened = HashMap<String, CalendarDate>()
    private val taken = HashMap<String, Long>()
    private val areas = HashSet<String>()
    private val batchAreas = HashSet<String>()

    init {
        val newUndoTargets = HashSet<String>()
        for (change in log) {
            if (change.id in common || change.id in cancelled) continue
            val undo = change.body as? ChangeBody.ChangeUndone
            val target = if (undo == null) change else {
                if (undo.changeId !in common || undo.changeId in peerCancelled) continue
                newUndoTargets += undo.changeId
                byId.getValue(undo.changeId)
            }
            when (val body = target.body) {
                is ChangeBody.ProductSaved -> {
                    val saved = body.product
                    products += saved.id
                    val previous = peer.product(saved.id)
                    if (undo != null || previous?.copy(name = saved.name, note = saved.note) != saved) {
                        changedIdentity += saved.id
                    }
                }
                is ChangeBody.ProductDeleted -> {
                    products += body.productId
                    changedIdentity += body.productId
                }
                is ChangeBody.StorageAreaSaved -> areas += body.id
                is ChangeBody.StorageAreaDeleted -> areas += body.storageAreaId
                else -> body.batchIdOrNull()?.let { batch ->
                    batches += batch
                    when {
                        undo != null -> exclusiveBatches += batch
                        body is ChangeBody.BatchUsed -> take(batch, body.quantity)
                        body is ChangeBody.BatchThrownAway -> take(batch, body.quantity)
                        body is ChangeBody.BatchOpened -> {
                            val prior = opened.put(batch, body.date)
                            if (prior != null && prior != body.date) exclusiveBatches += batch
                        }
                        else -> exclusiveBatches += batch
                    }
                }
            }
        }
        for (change in log) {
            if (change.id in cancelled && change.id !in newUndoTargets) continue
            val body = change.body
            if (body.batchIdOrNull() !in batches) continue
            when (body) {
                is ChangeBody.BatchAdded -> {
                    val batch = body.batch
                    batchProducts += batch.productId
                    batchAreas += batch.storageAreaId
                    val purchase = change.id !in common && !change.id.startsWith(BatchSplits.PART)
                    if (batch.id in exclusiveBatches && !purchase) changedPacks += batch.productId
                }
                is ChangeBody.BatchEdited -> batchAreas += body.storageAreaId
                is ChangeBody.BatchFrozen -> batchAreas += body.storageAreaId
                is ChangeBody.BatchThawed -> batchAreas += body.storageAreaId
                else -> Unit
            }
        }
    }

    private fun take(id: String, amount: Long) {
        taken[id] = (taken[id] ?: 0L) + amount
    }

    fun collect(other: ChangesSinceSync, overlap: StockOverlap) {
        if (areas.any { it in other.areas || it in other.batchAreas }) overlap.area = true
        for (id in exclusiveBatches) if (id in other.batches) overlap.batches += id
        for ((id, date) in opened) {
            if (id !in other.batches) continue
            if (other.opened[id]?.let { it != date } == true ||
                (other.inventory.batch(id)?.quantity ?: 0L) <= (taken[id] ?: 0L)
            ) overlap.batches += id
        }
        for ((id, amount) in taken) {
            if (id in other.taken && amount > (other.inventory.batch(id)?.quantity ?: 0L)) overlap.batches += id
        }
        for (id in products) {
            if (id in other.products || id in other.batchProducts && (id in changedIdentity || id in other.changedPacks)) {
                overlap.foods += id
            }
        }
    }
}

internal fun ChangeBody.productIdOrNull(): String? = when (this) {
    is ChangeBody.ProductSaved -> product.id
    is ChangeBody.ProductDeleted -> productId
    else -> null
}

internal fun ChangeBody.batchIdOrNull(): String? = when (this) {
    is ChangeBody.BatchAdded -> batch.id
    is ChangeBody.BatchDeleted -> batchId
    is ChangeBody.BatchEdited -> batchId
    is ChangeBody.BatchFrozen -> batchId
    is ChangeBody.BatchThawed -> batchId
    is ChangeBody.BatchOpened -> batchId
    is ChangeBody.BatchUsed -> batchId
    is ChangeBody.BatchThrownAway -> batchId
    is ChangeBody.ChangeUndone, is ChangeBody.ProductDeleted, is ChangeBody.ProductSaved,
    is ChangeBody.StorageAreaSaved, is ChangeBody.StorageAreaDeleted -> null
}
