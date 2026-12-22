// Check inventory actions and plan the changes for each action.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.FreezeCheck
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.RejectionReason
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.core.UseFirst
import com.cvke.fridge.lookup.Barcodes
import com.cvke.fridge.reminder.TestReminderResult

sealed interface InventoryAction {
    data class AddFood(
        val productId: String?,
        val name: String,
        val category: Category,
        val unit: MeasureUnit?,
        val foodId: String?,
        val quantity: Long,
        val storageAreaId: String,
        val expiry: ExpiryDate?,
        val barcode: String? = null,
        val note: String? = null,
        val storageText: String? = null,
    ) : InventoryAction {
        internal fun newProduct(id: String, name: String = this.name, barcode: String? = this.barcode) =
            Product(id, name, category, unit, barcode, foodId, note, storageText)

        internal fun newBatch(id: String, product: String, today: CalendarDate) =
            ChangeBody.BatchAdded(Batch(id, product, quantity, storageAreaId, today, expiry))
    }

    data class SaveProduct(val product: Product, val source: Product? = null) : InventoryAction

    data class EditBatch(val edit: ChangeBody.BatchEdited, val source: Batch? = null) : InventoryAction

    data class Take(
        val productId: String,
        val batchIds: List<String>,
        val quantity: Long,
        val outcome: Outcome,
        val openRest: Boolean = false,
    ) : InventoryAction

    data class OpenBatch(val batchId: String) : InventoryAction

    data class FreezeBatch(val batchId: String, val storageAreaId: String) : InventoryAction

    data class ThawBatch(val batchId: String, val storageAreaId: String) : InventoryAction

    data class SplitBatch(val source: Batch, val quantity: Long, val moveTo: StorageArea?) : InventoryAction

    data class ChangeFrozenDate(val batchId: String, val date: CalendarDate) : InventoryAction

    data class DeleteBatches(val productId: String, val batchIds: List<String>) : InventoryAction

    data class DeleteProduct(val productId: String) : InventoryAction

    data class SaveStorageArea(val id: String?, val name: String, val kind: StorageKind) : InventoryAction

    data class DeleteStorageArea(val id: String) : InventoryAction

    data class MoveExpiry(val batchId: String, val date: CalendarDate) : InventoryAction

    data class Undo(val changeIds: List<String>) : InventoryAction
}

sealed interface NoticeMessage {
    data class Added(val name: String) : NoticeMessage

    data class ReceiptAdded(val count: Int, val namesFailed: Boolean = false) : NoticeMessage

    data class Taken(val name: String, val quantity: Long, val unit: MeasureUnit?, val outcome: Outcome) : NoticeMessage

    data class Deleted(val name: String) : NoticeMessage

    data class BatchDeleted(val name: String, val count: Int) : NoticeMessage

    data class Opened(val name: String) : NoticeMessage

    data class Moved(val name: String, val areaName: String) : NoticeMessage

    data class Split(val name: String, val quantity: Long, val unit: MeasureUnit?, val movedTo: String?) : NoticeMessage

    data object FreezeNotPermitted : NoticeMessage

    data object StockChanged : NoticeMessage

    data class ExpiryMoved(val name: String, val date: CalendarDate) : NoticeMessage

    data object SaveFailed : NoticeMessage

    data class Refused(val reason: RejectionReason) : NoticeMessage

    data object RemindersOn : NoticeMessage

    data object RemindersInSettings : NoticeMessage

    data object SettingsNotSaved : NoticeMessage

    data object PhotoRemoved : NoticeMessage

    data object PhotoFailed : NoticeMessage

    data object PhotoNotRemoved : NoticeMessage

    data class TestReminder(val result: TestReminderResult) : NoticeMessage
}

sealed interface Planned {
    data class Changes(val bodies: List<ChangeBody>, val message: NoticeMessage? = null, val undoable: Boolean = false) : Planned

    data class Refused(val reason: RejectionReason) : Planned

    data object FreezeRefused : Planned

    data object StockChanged : Planned
}

object InventoryActions {
    fun plan(action: InventoryAction, inventory: Inventory, today: CalendarDate, foods: FoodTable, newId: () -> String): Planned = when (action) {
        is InventoryAction.AddFood -> addFood(action, inventory, today, newId)
        is AddReceipt -> action.plan(inventory, foods, today, newId)
        is InventoryAction.SaveProduct -> {
            if (action.source != null && action.source != inventory.product(action.product.id)) Planned.StockChanged
            else saveProduct(action.product, inventory, foods)
        }
        is InventoryAction.EditBatch -> {
            if (action.source != null && action.source != inventory.batch(action.edit.batchId)) Planned.StockChanged
            else Planned.Changes(listOf(action.edit))
        }
        is InventoryAction.Take -> take(action, inventory, today, foods)
        is InventoryAction.OpenBatch -> Planned.Changes(
            listOf(ChangeBody.BatchOpened(action.batchId, today)),
            NoticeMessage.Opened(inventory.batchName(action.batchId)),
            undoable = true,
        )
        is InventoryAction.FreezeBatch -> freezeBatch(action, inventory, today, foods)
        is InventoryAction.ThawBatch -> Planned.Changes(
            listOf(ChangeBody.BatchThawed(action.batchId, action.storageAreaId, today)),
            NoticeMessage.Moved(inventory.batchName(action.batchId), inventory.area(action.storageAreaId)?.name.orEmpty()),
            undoable = true,
        )
        is InventoryAction.SplitBatch -> BatchSplits.plan(action, inventory, today, foods, newId)
        is InventoryAction.ChangeFrozenDate -> editExpiry(inventory, action.batchId, action.date, clearFrozenDate = true)
        is InventoryAction.MoveExpiry -> editExpiry(inventory, action.batchId, action.date, clearFrozenDate = false)
        is InventoryAction.DeleteBatches -> deleteBatches(action, inventory)
        is InventoryAction.DeleteProduct -> {
            val name = inventory.product(action.productId)?.name.orEmpty()
            Planned.Changes(listOf(ChangeBody.ProductDeleted(action.productId)), NoticeMessage.Deleted(name), undoable = true)
        }
        is InventoryAction.SaveStorageArea -> {
            val area = action.id?.let { inventory.area(it) }
            if (area != null && area.kind != action.kind && inventory.activeBatches.any { it.storageAreaId == area.id }) {
                Planned.Refused(RejectionReason.STORAGE_AREA_IN_USE)
            } else {
                Planned.Changes(listOf(ChangeBody.StorageAreaSaved(action.id ?: newId(), action.name, action.kind)))
            }
        }
        is InventoryAction.DeleteStorageArea -> {
            val name = inventory.area(action.id)?.name.orEmpty()
            Planned.Changes(listOf(ChangeBody.StorageAreaDeleted(action.id)), NoticeMessage.Deleted(name), undoable = true)
        }
        is InventoryAction.Undo ->
            if (action.changeIds.isEmpty()) {
                Planned.Refused(RejectionReason.UNKNOWN_CHANGE)
            } else {
                Planned.Changes(action.changeIds.map(ChangeBody::ChangeUndone))
            }
    }

    private fun saveProduct(product: Product, inventory: Inventory, foods: FoodTable): Planned {
        val previous = inventory.product(product.id) ?: return Planned.Refused(RejectionReason.UNKNOWN_PRODUCT)
        if (product.unit != previous.unit && inventory.batches.any { it.productId == product.id }) {
            return Planned.Refused(RejectionReason.INVALID_QUANTITY)
        }
        val changes = mutableListOf<ChangeBody>(ChangeBody.ProductSaved(product))
        if (previous.foodId != product.foodId) {
            for (batch in inventory.activeBatches) {
                if (batch.productId != product.id || batch.expiry?.source != ExpirySource.ESTIMATED) continue
                val area = inventory.area(batch.storageAreaId) ?: return Planned.Refused(RejectionReason.UNKNOWN_STORAGE_AREA)
                val estimate = product.foodId?.let { foods.estimate(it, area.kind, batch.dateAdded) }
                if (batch.expiry != estimate) {
                    changes += ChangeBody.BatchEdited(
                        batch.id, batch.quantity, area.id, batch.dateAdded, estimate,
                        batch.openedDate, batch.frozenDate, batch.thawedDate,
                    )
                }
            }
        }
        return Planned.Changes(changes)
    }

    private fun addFood(action: InventoryAction.AddFood, inventory: Inventory, today: CalendarDate, newId: () -> String): Planned {
        val productId = action.productId ?: newId()
        val existing = action.productId?.let { inventory.product(it) ?: return Planned.Refused(RejectionReason.UNKNOWN_PRODUCT) }
        if (existing != null && existing.unit != action.unit) return Planned.Refused(RejectionReason.INVALID_QUANTITY)
        if (existing != null && existing.foodId != action.foodId) return Planned.Refused(RejectionReason.UNKNOWN_PRODUCT)
        val barcode = existing?.barcode ?: action.barcode?.takeIf { code ->
            inventory.products.none { it.id != productId && it.barcode?.let(Barcodes::normalize) == code }
        }
        val changed = existing?.copy(
            barcode = barcode,
            note = action.note ?: existing.note,
            storageText = action.storageText ?: existing.storageText,
        )
        val saved = when {
            action.productId == null -> action.newProduct(productId, barcode = barcode)
            changed != existing -> changed
            else -> null
        }
        val batch = action.newBatch(newId(), productId, today)
        return Planned.Changes(
            bodies = listOfNotNull(saved?.let(ChangeBody::ProductSaved), batch),
            message = NoticeMessage.Added(action.name),
            undoable = true,
        )
    }

    private fun take(action: InventoryAction.Take, inventory: Inventory, today: CalendarDate, foods: FoodTable): Planned {
        val product = inventory.product(action.productId)
            ?: return Planned.Refused(RejectionReason.UNKNOWN_PRODUCT)
        val first = action.batchIds.firstOrNull() ?: return Planned.Refused(RejectionReason.UNKNOWN_BATCH)
        val batches = action.batchIds.distinct().map { id ->
            inventory.batch(id)?.takeIf { it.productId == action.productId }
                ?: return Planned.Refused(RejectionReason.UNKNOWN_BATCH)
        }
        val plan = UseFirst.plan(batches, action.productId, action.quantity, inventory.goodUntilDates(foods)::of)
        val takes = plan.takes.map { it.batchId to it.quantity }.ifEmpty { listOf(first to action.quantity) }
        val bodies = takes.map { (batchId, quantity) ->
            when (action.outcome) {
                Outcome.USED -> ChangeBody.BatchUsed(batchId, quantity, today)
                Outcome.THROWN_AWAY -> ChangeBody.BatchThrownAway(batchId, quantity, today)
            }
        }
        val taken = plan.takes.sumOf { it.quantity }
        val opened = if (action.openRest) TakeSource.restBatch(batches, plan)?.let { ChangeBody.BatchOpened(it, today) } else null
        return Planned.Changes(
            bodies + listOfNotNull(opened),
            NoticeMessage.Taken(product.name, taken, product.unit, action.outcome),
            undoable = true,
        )
    }

    private fun Inventory.area(id: String) = storageAreas.firstOrNull { it.id == id }

    private fun Inventory.batchName(id: String) = batch(id)?.productId?.let(::product)?.name.orEmpty()

    private fun freezeBatch(action: InventoryAction.FreezeBatch, inventory: Inventory, today: CalendarDate, foods: FoodTable): Planned {
        val batch = inventory.batch(action.batchId) ?: return Planned.Refused(RejectionReason.UNKNOWN_BATCH)
        val product = inventory.product(batch.productId) ?: return Planned.Refused(RejectionReason.UNKNOWN_PRODUCT)
        val kind = inventory.area(batch.storageAreaId)?.kind
            ?: return Planned.Refused(RejectionReason.UNKNOWN_STORAGE_AREA)
        val target = inventory.area(action.storageAreaId)
            ?: return Planned.Refused(RejectionReason.UNKNOWN_STORAGE_AREA)
        if (target.kind != StorageKind.FREEZER || !FreezeCheck.of(product, batch, kind, today, foods).isPermitted) {
            return Planned.FreezeRefused
        }
        return Planned.Changes(
            listOf(ChangeBody.BatchFrozen(batch.id, target.id, today)),
            NoticeMessage.Moved(product.name, target.name),
            undoable = true,
        )
    }

    private fun editExpiry(inventory: Inventory, batchId: String, date: CalendarDate, clearFrozenDate: Boolean): Planned {
        val batch = inventory.batch(batchId) ?: return Planned.Refused(RejectionReason.UNKNOWN_BATCH)
        val name = inventory.product(batch.productId)?.name.orEmpty()
        val edited = ChangeBody.BatchEdited(
            batchId = batch.id,
            quantity = batch.quantity,
            storageAreaId = batch.storageAreaId,
            dateAdded = batch.dateAdded,
            expiry = ExpiryDate(date, ExpirySource.CHOSEN),
            openedDate = batch.openedDate,
            frozenDate = if (clearFrozenDate) null else batch.frozenDate,
            thawedDate = batch.thawedDate,
        )
        return Planned.Changes(listOf(edited), NoticeMessage.ExpiryMoved(name, date), undoable = true)
    }

    private fun deleteBatches(action: InventoryAction.DeleteBatches, inventory: Inventory): Planned {
        if (action.batchIds.isEmpty()) return Planned.Refused(RejectionReason.UNKNOWN_BATCH)
        val name = inventory.product(action.productId)?.name.orEmpty()
        val ids = action.batchIds.toSet()
        if (ids.any { inventory.batch(it)?.productId != action.productId }) return Planned.Refused(RejectionReason.UNKNOWN_BATCH)
        val others = inventory.batches.any { it.productId == action.productId && it.id !in ids }
        return if (others) {
            Planned.Changes(ids.map(ChangeBody::BatchDeleted), NoticeMessage.BatchDeleted(name, ids.size), undoable = true)
        } else {
            Planned.Changes(listOf(ChangeBody.ProductDeleted(action.productId)), NoticeMessage.Deleted(name), undoable = true)
        }
    }
}

object NewChanges {
    fun stamp(bodies: List<ChangeBody>, log: List<Change>, now: Long, origin: String, newId: () -> String): List<Change> {
        val lastAt = log.maxOfOrNull { it.at }
        val first = if (lastAt == null || lastAt < now) now else lastAt + 1
        val splitIds = BatchSplits.changeIds(bodies)
        return bodies.mapIndexed { index, body -> Change(splitIds?.get(index) ?: newId(), first + index, origin, body) }
    }

    fun rejection(previous: Inventory, next: Inventory): RejectionReason? {
        val before = previous.rejected.mapTo(HashSet()) { it.changeId }
        return next.rejected.firstOrNull { it.changeId !in before }?.reason
    }
}

object LaterExpiry {
    val quickDays = listOf(1, 7)

    fun date(expiry: CalendarDate, today: CalendarDate, days: Int): CalendarDate {
        require(days > 0) { "The days must be more than 0" }
        return checkNotNull(maxOf(expiry, today).plusDays(days)) { "The date is out of range" }
    }
}
