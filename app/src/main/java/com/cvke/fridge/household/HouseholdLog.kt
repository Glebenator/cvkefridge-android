// Check the backup limits and combine compatible Android inventory histories.
package com.cvke.fridge.household

import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.backup.BackupTooLarge
import com.cvke.fridge.backup.InvalidBackup
import com.cvke.fridge.backup.checkSize
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ChangeCodec
import com.cvke.fridge.core.Inventory
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class Conflict { STOCK, BARCODE, ID, INVALID, LIMIT }

internal class LogConflict(val reason: Conflict) : IOException()

internal fun requireLog(valid: Boolean, reason: Conflict = Conflict.INVALID) {
    if (!valid) throw LogConflict(reason)
}

internal data class LogSummary(val count: Int, val bytes: Int, val digest: String)

internal class HouseholdLog private constructor(
    val changes: List<Change>,
    val inventory: Inventory,
    val summary: LogSummary,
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
        if (common.size == other.changes.size) return this
        if (common.size == changes.size) return other
        requireLog(byId.size <= BackupLog.MAX_CHANGES, Conflict.LIMIT)
        val left = ChangesSinceSync(changes, common, byId)
        val right = ChangesSinceSync(other.changes, common, byId)
        requireLog(!left.overlaps(right) && !right.overlaps(left), Conflict.STOCK)
        return check(byId.values.sortedWith(order))
    }

    companion object {
        val order = compareBy(Change::at, Change::id)

        suspend fun check(log: List<Change>): HouseholdLog = try {
            checkSize(log.size <= BackupLog.MAX_CHANGES)
            val ordered = if ((1 until log.size).all { order.compare(log[it - 1], log[it]) <= 0 }) log else log.sortedWith(order)
            val summary = summarize(ordered)
            checkHistory(ordered)
            val checked = BackupLog.from(ordered)
            HouseholdLog(ordered, checked.inventory, summary)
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

private class ChangesSinceSync(log: List<Change>, common: Set<String>, byId: Map<String, Change>) {
    private val products = HashSet<String>()
    private val batchProducts = HashSet<String>()
    private val batches = HashSet<String>()
    private val exclusiveBatches = HashSet<String>()
    private val areas = HashSet<String>()
    private val batchAreas = HashSet<String>()

    init {
        val cancelled = log.mapNotNullTo(HashSet()) { (it.body as? ChangeBody.ChangeUndone)?.changeId }
        for (change in log) {
            if (change.id in common || change.id in cancelled) continue
            val undo = change.body as? ChangeBody.ChangeUndone
            val target = if (undo == null) change else {
                if (undo.changeId !in common) continue
                byId.getValue(undo.changeId)
            }
            when (val body = target.body) {
                is ChangeBody.ProductSaved -> products += body.product.id
                is ChangeBody.ProductDeleted -> products += body.productId
                is ChangeBody.StorageAreaSaved -> areas += body.id
                is ChangeBody.StorageAreaDeleted -> areas += body.storageAreaId
                else -> body.batchIdOrNull()?.let { batch ->
                    batches += batch
                    if (undo != null || body !is ChangeBody.BatchUsed && body !is ChangeBody.BatchThrownAway) {
                        exclusiveBatches += batch
                    }
                }
            }
        }
        for (change in log) {
            val body = change.body
            if (body.batchIdOrNull() !in batches) continue
            when (body) {
                is ChangeBody.BatchAdded -> {
                    batchProducts += body.batch.productId
                    batchAreas += body.batch.storageAreaId
                }
                is ChangeBody.BatchEdited -> batchAreas += body.storageAreaId
                is ChangeBody.BatchFrozen -> batchAreas += body.storageAreaId
                is ChangeBody.BatchThawed -> batchAreas += body.storageAreaId
                else -> Unit
            }
        }
    }

    fun overlaps(other: ChangesSinceSync): Boolean =
        exclusiveBatches.any { it in other.batches } ||
            products.any { it in other.products || it in other.batchProducts } ||
            areas.any { it in other.areas || it in other.batchAreas }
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
