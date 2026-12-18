// Divide a batch and link the two changes to the same portion.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.FreezeCheck
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.RejectionReason
import com.cvke.fridge.core.StorageKind

internal object BatchSplits {
    private const val SOURCE = "split-source-"
    private const val PART = "split-part-"

    fun plan(
        action: InventoryAction.SplitBatch,
        inventory: Inventory,
        today: CalendarDate,
        foods: FoodTable,
        newId: () -> String,
    ): Planned {
        val batch = inventory.batch(action.source.id) ?: return Planned.Refused(RejectionReason.UNKNOWN_BATCH)
        if (!batch.isActive) return Planned.Refused(RejectionReason.BATCH_ENDED)
        if (batch != action.source) return Planned.Refused(RejectionReason.UNKNOWN_BATCH)
        if (action.quantity !in 1 until batch.quantity) return Planned.Refused(RejectionReason.INVALID_QUANTITY)
        val product = inventory.product(batch.productId) ?: return Planned.Refused(RejectionReason.UNKNOWN_PRODUCT)
        val from = inventory.storageAreas.firstOrNull { it.id == batch.storageAreaId }
            ?: return Planned.Refused(RejectionReason.UNKNOWN_STORAGE_AREA)
        val target = action.moveTo
        val changed = when {
            target == null -> {
                if (batch.openedDate != null) return Planned.Refused(RejectionReason.UNKNOWN_BATCH)
                batch.copy(openedDate = today)
            }
            target.id == from.id || target !in inventory.storageAreas -> return Planned.Refused(RejectionReason.UNKNOWN_STORAGE_AREA)
            from.kind == target.kind -> batch.copy(storageAreaId = target.id)
            target.kind == StorageKind.FREEZER -> {
                if (!FreezeCheck.of(product, batch, from.kind, today, foods).isPermitted) return Planned.FreezeRefused
                batch.copy(storageAreaId = target.id, frozenDate = today, thawedDate = null)
            }
            from.kind == StorageKind.FREEZER -> batch.copy(storageAreaId = target.id, thawedDate = today)
            else -> {
                val expiry = if (batch.expiry?.source == ExpirySource.ESTIMATED) {
                    product.foodId?.let { foods.estimate(it, target.kind, batch.dateAdded) }
                } else batch.expiry
                batch.copy(storageAreaId = target.id, expiry = expiry)
            }
        }
        val part = changed.copy(id = newId().take(64 - SOURCE.length), quantity = action.quantity)
        if (inventory.batch(part.id) != null) return Planned.Refused(RejectionReason.DUPLICATE_BATCH)
        val remainder = ChangeBody.BatchEdited(
            batch.id, batch.quantity - action.quantity, batch.storageAreaId, batch.dateAdded, batch.expiry,
            batch.openedDate, batch.frozenDate, batch.thawedDate,
        )
        return Planned.Changes(
            listOf(remainder, ChangeBody.BatchAdded(part)),
            NoticeMessage.Split(product.name, part.quantity, product.unit, target?.name),
            undoable = true,
        )
    }

    fun changeIds(bodies: List<ChangeBody>): List<String>? {
        if (bodies.size != 2 || bodies.first() !is ChangeBody.BatchEdited) return null
        val part = (bodies.last() as? ChangeBody.BatchAdded)?.batch ?: return null
        return listOf(SOURCE + part.id, PART + part.id)
    }

    fun sources(changes: List<Change>): Map<String, String> {
        val edits = HashMap<String, Change>()
        for (change in changes) {
            if (change.body is ChangeBody.BatchEdited && change.id.startsWith(SOURCE)) {
                edits[change.id.substring(SOURCE.length)] = change
            }
        }
        if (edits.isEmpty()) return emptyMap()
        return buildMap {
            for (change in changes) {
                val part = (change.body as? ChangeBody.BatchAdded)?.batch ?: continue
                val edit = edits[part.id] ?: continue
                if (change.id == PART + part.id && change.origin == edit.origin && change.at == edit.at + 1) {
                    put(part.id, (edit.body as ChangeBody.BatchEdited).batchId)
                }
            }
        }
    }
}
