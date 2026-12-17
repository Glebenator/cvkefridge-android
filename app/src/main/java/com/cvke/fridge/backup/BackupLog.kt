package com.cvke.fridge.backup

import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ChangeCodec
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.inventory.Names
import com.cvke.fridge.lookup.Barcodes
import java.io.File
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class BackupProduct(val name: String, val quantity: Long, val unit: MeasureUnit?)

/** The totals come from the replay. Products with only history have a quantity of zero. */
internal class BackupSummary(inventory: Inventory, val photos: Int, val changes: Int) {
    val activeBatches = inventory.batches.count { it.isActive }
    val history = inventory.history.size
    val customAreas = inventory.storageAreas.count { !it.fixed }
    val products: List<BackupProduct>

    init {
        val totals = mutableMapOf<String, Long>()
        for (batch in inventory.batches) {
            totals[batch.productId] = Math.addExact(totals[batch.productId] ?: 0L, batch.quantity)
        }
        products = inventory.products.map { BackupProduct(it.name, totals[it.id] ?: 0L, it.unit) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
}

internal class InvalidBackup : IOException()
internal class UnsupportedBackup : IOException()
internal class BackupTooLarge : IOException()

internal fun checkBackup(valid: Boolean) {
    if (!valid) throw InvalidBackup()
}

internal fun checkSize(valid: Boolean) {
    if (!valid) throw BackupTooLarge()
}

/**
 * A file can come from outside the app. Check the Android writer's format and the values that the core
 * does not check. A replay must account for all the records before the app can offer a replacement.
 */
internal class BackupLog private constructor(val changes: List<Change>, val inventory: Inventory) {
    companion object {
        const val MAX_BYTES = 16 * 1024 * 1024
        const val MAX_CHANGES = 50_000
        const val MAX_LINE_BYTES = 512 * 1024

        suspend fun from(changes: List<Change>): BackupLog {
            checkSize(changes.size <= MAX_CHANGES)
            val ids = HashSet<String>()
            for (change in changes) {
                currentCoroutineContext().ensureActive()
                checkId(change.id)
                checkId(change.origin)
                checkBackup(ids.add(change.id))
                // Leave space for the next change even if the clock on this phone is behind.
                checkBackup(change.at in -62135596800000L..253402300799999L)
                checkBody(change.body)
            }
            val inventory = Inventory.replay(changes)
            currentCoroutineContext().ensureActive()
            checkBackup(inventory.rejected.isEmpty())
            val barcodes = inventory.products.mapNotNull { it.barcode?.let(Barcodes::normalize) }
            checkBackup(barcodes.size == barcodes.toSet().size)
            return BackupLog(changes, inventory)
        }

        private fun checkBody(body: ChangeBody) {
            when (body) {
                is ChangeBody.ProductSaved -> with(body.product) {
                    checkId(id)
                    checkBackup(Names.error(name, Names.MAX_FOOD_LENGTH) == null)
                    barcode?.let { checkBackup(Barcodes.normalize(it) != null) }
                    foodId?.let(::checkId)
                }
                is ChangeBody.ProductDeleted -> checkId(body.productId)
                is ChangeBody.StorageAreaSaved -> {
                    checkId(body.id)
                    checkBackup(Names.error(body.name, Names.MAX_AREA_LENGTH) == null)
                }
                is ChangeBody.StorageAreaDeleted -> checkId(body.storageAreaId)
                is ChangeBody.BatchAdded -> with(body.batch) {
                    checkId(id)
                    checkId(productId)
                    checkId(storageAreaId)
                    checkQuantity(quantity)
                }
                is ChangeBody.BatchEdited -> {
                    checkId(body.batchId)
                    checkId(body.storageAreaId)
                    checkQuantity(body.quantity)
                }
                is ChangeBody.BatchFrozen -> { checkId(body.batchId); checkId(body.storageAreaId) }
                is ChangeBody.BatchThawed -> { checkId(body.batchId); checkId(body.storageAreaId) }
                is ChangeBody.BatchOpened -> checkId(body.batchId)
                is ChangeBody.BatchUsed -> { checkId(body.batchId); checkQuantity(body.quantity) }
                is ChangeBody.BatchThrownAway -> { checkId(body.batchId); checkQuantity(body.quantity) }
                is ChangeBody.BatchDeleted -> checkId(body.batchId)
                is ChangeBody.ChangeUndone -> checkId(body.changeId)
            }
        }

        private fun checkQuantity(value: Long) {
            // Totals for all batches and history entries must fit in a Long.
            checkBackup(value in 1..Long.MAX_VALUE / MAX_CHANGES)
        }

        private fun checkId(id: String) {
            checkBackup(id.length in 1..64 && id.all { it in 'a'..'z' || it in '0'..'9' || it == '-' })
        }

        /** Version 1 writes one line per change with the explicit nulls of the Android codec. */
        suspend fun read(file: File): BackupLog {
            checkSize(file.length() <= MAX_BYTES)
            val changes = ArrayList<Change>()
            file.inputStream().use { input ->
                // Read a block at a time. Keep an incomplete line for the next block.
                val bytes = ByteArray(minOf(MAX_LINE_BYTES, file.length().toInt()) + 1)
                var length = 0
                while (true) {
                    checkSize(length < bytes.size)
                    val size = input.read(bytes, length, bytes.size - length)
                    if (size == -1) break
                    checkBackup(size > 0)
                    var start = 0
                    val end = length + size
                    for (i in length until end) {
                        if (bytes[i] != '\n'.code.toByte()) continue
                        currentCoroutineContext().ensureActive()
                        checkSize(changes.size < MAX_CHANGES)
                        val text = bytes.decodeToString(start, i, throwOnInvalidSequence = true)
                        val change = ChangeCodec.decode(text)
                        checkBackup(ChangeCodec.encode(change) == text)
                        changes.add(change)
                        start = i + 1
                    }
                    if (start > 0) bytes.copyInto(bytes, startIndex = start, endIndex = end)
                    length = end - start
                }
                checkBackup(length == 0)
            }
            return from(changes)
        }
    }
}
