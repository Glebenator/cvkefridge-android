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
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.core.UseFirst
import com.cvke.fridge.lookup.Barcodes
import com.cvke.fridge.reminder.TestReminderResult

/** One thing that the person does to the inventory. [InventoryActions.plan] makes its changes. */
sealed interface InventoryAction {
    /**
     * Adds a batch. With no [productId], it also adds the product.
     *
     * @property quantity In thousandths.
     * @property barcode The barcode of a scan, or null. See [InventoryActions.plan] for the product that gets it.
     * @property storageText The storage text of a scan, or null.
     */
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
    ) : InventoryAction

    /** Replaces the values of a product. */
    data class SaveProduct(val product: Product) : InventoryAction

    /**
     * Replaces the values of a batch. The change replaces all of them (rule 7.2 of the shared specification): the
     * date type is in [expiry], and an [openedDate], a [frozenDate], or a [thawedDate] of null removes that date of the
     * batch. [BatchForm.action] sets the frozen date and the thawed date when the form moves the batch to a freezer or
     * out of a freezer.
     */
    data class EditBatch(
        val batchId: String,
        val quantity: Long,
        val storageAreaId: String,
        val dateAdded: CalendarDate,
        val expiry: ExpiryDate?,
        val openedDate: CalendarDate?,
        val frozenDate: CalendarDate?,
        val thawedDate: CalendarDate?,
    ) : InventoryAction

    /**
     * Records a quantity of a product as used or as thrown away. The quantity comes from the batches with the
     * [batchIds], oldest batch first.
     *
     * @property openRest True when the person also said that the rest is in an opened package. The batch that keeps a
     *   part of its quantity then gets the opened date of today, if it has no opened date (see [TakeSource.restBatch]).
     */
    data class Take(
        val productId: String,
        val batchIds: List<String>,
        val quantity: Long,
        val outcome: Outcome,
        val openRest: Boolean = false,
    ) : InventoryAction

    /** Records a batch as opened today (ADR 0013 in the cvkefridge repository). It changes no other value of the batch. */
    data class OpenBatch(val batchId: String) : InventoryAction

    /**
     * Moves a batch to a freezer today: "Move to freezer" (ADR 0016 in the cvkefridge repository). The batch gets the
     * frozen date of today. The freeze check must permit the move (rule 11 of the shared specification).
     *
     * @property storageAreaId A storage area of the storage kind freezer.
     */
    data class FreezeBatch(val batchId: String, val storageAreaId: String) : InventoryAction

    /**
     * Moves a batch out of a freezer today: "Move to fridge". The batch gets the thawed date of today, and then it is
     * good for 1 day (rule 5.2).
     *
     * @property storageAreaId A storage area that is not of the storage kind freezer.
     */
    data class ThawBatch(val batchId: String, val storageAreaId: String) : InventoryAction

    /**
     * Gives a batch in a freezer the date that the person selected: "Change date". The time of a food in the freezer
     * is an estimate, and the person knows the food. The date is a chosen date, and the batch has no frozen date after
     * the change: a batch in a freezer with no frozen date has its expiry date (rule 5.2 of the shared specification),
     * so the chosen date is the date of the batch.
     */
    data class ChangeFrozenDate(val batchId: String, val date: CalendarDate) : InventoryAction

    /**
     * Deletes batches that were a mistake. When the product has no other batch, active or ended, the product was the
     * mistake, and the action deletes the product.
     */
    data class DeleteBatches(val productId: String, val batchIds: List<String>) : InventoryAction

    /** Deletes a product that was a mistake, with its batches and their history. */
    data class DeleteProduct(val productId: String) : InventoryAction

    /** Adds a storage area, or replaces the name and the storage kind of the storage area with the [id]. */
    data class SaveStorageArea(val id: String?, val name: String, val kind: StorageKind) : InventoryAction

    data class DeleteStorageArea(val id: String) : InventoryAction

    /**
     * Gives a batch a later expiry date, because the food is still good. The date is a chosen date: not from the
     * package and not an estimate. A chosen date has no date type. The batch keeps its opened date. See [LaterExpiry].
     */
    data class MoveExpiry(val batchId: String, val date: CalendarDate) : InventoryAction

    /** Undoes the changes of an earlier action. */
    data class Undo(val changeIds: List<String>) : InventoryAction
}

/** What the app tells the person after an action. The screen makes the text. */
sealed interface NoticeMessage {
    data class Added(val name: String) : NoticeMessage

    /** [quantity] is the quantity that the batches gave, in thousandths. */
    data class Taken(val name: String, val quantity: Long, val unit: MeasureUnit?, val outcome: Outcome) : NoticeMessage

    data class FoodDeleted(val name: String) : NoticeMessage

    /** [count] is the number of batches. */
    data class BatchDeleted(val name: String, val count: Int) : NoticeMessage

    /** A batch of the food got the opened date of today. */
    data class Opened(val name: String) : NoticeMessage

    /** A batch of the food moved to the storage area [areaName]: to a freezer, or out of a freezer. */
    data class Moved(val name: String, val areaName: String) : NoticeMessage

    /** The freeze check does not permit the move of the batch to a freezer. The inventory changed after the screen. */
    data object FreezeNotPermitted : NoticeMessage

    /** A batch of the food got a new expiry date. */
    data class ExpiryMoved(val name: String, val date: CalendarDate) : NoticeMessage

    data class StorageAreaDeleted(val name: String) : NoticeMessage

    /** The change log could not be written. */
    data object SaveFailed : NoticeMessage

    /** The inventory changed, and the action is not possible now. */
    data class Refused(val reason: RejectionReason) : NoticeMessage

    /** The person turned reminders on from the offer on Home. */
    data object RemindersOn : NoticeMessage

    /** Home does not offer reminders again. The switch is in the settings. */
    data object RemindersInSettings : NoticeMessage

    /** The reminder settings could not be written. */
    data object SettingsNotSaved : NoticeMessage

    /** The person removed the photo of a product. */
    data object PhotoRemoved : NoticeMessage

    /** The picture that the person selected could not become a photo. */
    data object PhotoFailed : NoticeMessage

    /** The photo file could not be removed. */
    data object PhotoNotRemoved : NoticeMessage

    /** The result of the test reminder of the debug build. */
    data class TestReminder(val result: TestReminderResult) : NoticeMessage
}

/** The result of [InventoryActions.plan]. */
sealed interface Planned {
    /**
     * The changes of the action, in their order.
     *
     * @property message What to tell the person when the changes are in the log, or null for nothing.
     * @property undoable True when the person can undo the action from the message.
     */
    data class Changes(val bodies: List<ChangeBody>, val message: NoticeMessage? = null, val undoable: Boolean = false) : Planned

    /** The action has nothing to change. */
    data class Refused(val reason: RejectionReason) : Planned

    /** The freeze check does not permit the move to a freezer (rule 11 of the shared specification). */
    data object FreezeRefused : Planned
}

/** Makes the changes of an action. The replay of the core decides if the changes can apply. */
object InventoryActions {
    /**
     * The changes for the [action] on the [inventory].
     *
     * @param today The date in the time zone of the device.
     * @param foods The table of foods. Its opened days give the good-until date for the use-first order of a use.
     * @param newId Makes a random identifier.
     */
    fun plan(action: InventoryAction, inventory: Inventory, today: CalendarDate, foods: FoodTable, newId: () -> String): Planned = when (action) {
        is InventoryAction.AddFood -> addFood(action, inventory, today, newId)
        is InventoryAction.SaveProduct -> Planned.Changes(listOf(ChangeBody.ProductSaved(action.product)))
        is InventoryAction.EditBatch -> Planned.Changes(
            listOf(
                ChangeBody.BatchEdited(
                    batchId = action.batchId,
                    quantity = action.quantity,
                    storageAreaId = action.storageAreaId,
                    dateAdded = action.dateAdded,
                    expiry = action.expiry,
                    openedDate = action.openedDate,
                    frozenDate = action.frozenDate,
                    thawedDate = action.thawedDate,
                ),
            ),
        )
        is InventoryAction.Take -> take(action, inventory, today, foods)
        is InventoryAction.OpenBatch -> openBatch(action, inventory, today)
        is InventoryAction.FreezeBatch -> freezeBatch(action, inventory, today, foods)
        is InventoryAction.ThawBatch -> thawBatch(action, inventory, today)
        is InventoryAction.ChangeFrozenDate -> editExpiry(inventory, action.batchId, action.date, clearFrozenDate = true)
        is InventoryAction.MoveExpiry -> editExpiry(inventory, action.batchId, action.date, clearFrozenDate = false)
        is InventoryAction.DeleteBatches -> deleteBatches(action, inventory)
        is InventoryAction.DeleteProduct -> {
            val name = inventory.product(action.productId)?.name.orEmpty()
            Planned.Changes(listOf(ChangeBody.ProductDeleted(action.productId)), NoticeMessage.FoodDeleted(name), undoable = true)
        }
        is InventoryAction.SaveStorageArea ->
            Planned.Changes(listOf(ChangeBody.StorageAreaSaved(action.id ?: newId(), action.name, action.kind)))
        is InventoryAction.DeleteStorageArea -> {
            val name = inventory.storageAreas.firstOrNull { it.id == action.id }?.name.orEmpty()
            Planned.Changes(
                listOf(ChangeBody.StorageAreaDeleted(action.id)),
                NoticeMessage.StorageAreaDeleted(name),
                undoable = true,
            )
        }
        is InventoryAction.Undo ->
            if (action.changeIds.isEmpty()) {
                Planned.Refused(RejectionReason.UNKNOWN_CHANGE)
            } else {
                Planned.Changes(action.changeIds.map(ChangeBody::ChangeUndone))
            }
    }

    /**
     * A barcode belongs to one product. A new product gets the barcode of the action. A product in the inventory with
     * no barcode gets it also, so that the next scan finds it. The barcode is not saved when another product has it:
     * the scan of that barcode then finds the other product, as before.
     */
    private fun addFood(action: InventoryAction.AddFood, inventory: Inventory, today: CalendarDate, newId: () -> String): Planned {
        val productId = action.productId ?: newId()
        val barcode = action.barcode?.takeIf { code ->
            inventory.products.none { it.id != productId && it.barcode?.let(Barcodes::normalize) == code }
        }
        val existing = action.productId?.let(inventory::product)
        // A product in the inventory gets the barcode when it has none, and the note and the storage text when the
        // action has them.
        val changed = existing?.copy(
            barcode = existing.barcode ?: barcode,
            note = action.note ?: existing.note,
            storageText = action.storageText ?: existing.storageText,
        )
        val saved = when {
            action.productId == null ->
                Product(productId, action.name, action.category, action.unit, barcode, action.foodId, action.note, action.storageText)
            changed != existing -> changed
            else -> null
        }
        val batch = Batch(newId(), productId, action.quantity, action.storageAreaId, today, action.expiry)
        return Planned.Changes(
            bodies = listOfNotNull(saved?.let(ChangeBody::ProductSaved), ChangeBody.BatchAdded(batch)),
            message = NoticeMessage.Added(action.name),
            undoable = true,
        )
    }

    private fun take(action: InventoryAction.Take, inventory: Inventory, today: CalendarDate, foods: FoodTable): Planned {
        val product = inventory.product(action.productId)
            ?: return Planned.Refused(RejectionReason.UNKNOWN_PRODUCT)
        val first = action.batchIds.firstOrNull() ?: return Planned.Refused(RejectionReason.UNKNOWN_BATCH)
        val batches = action.batchIds.distinct().mapNotNull(inventory::batch)
        val plan = UseFirst.plan(batches, action.productId, action.quantity, inventory.goodUntilDates(foods)::of)
        // With an empty plan, the replay gives the reason: the batch is not there, it has ended, or the quantity is 0.
        val takes = plan.takes.map { it.batchId to it.quantity }.ifEmpty { listOf(first to action.quantity) }
        val bodies = takes.map { (batchId, quantity) ->
            when (action.outcome) {
                Outcome.USED -> ChangeBody.BatchUsed(batchId, quantity, today)
                Outcome.THROWN_AWAY -> ChangeBody.BatchThrownAway(batchId, quantity, today)
            }
        }
        val taken = plan.takes.sumOf { it.quantity }
        // The batch that keeps a part of its quantity. The change is after the takes: "Undo" of the action undoes all.
        val opened = if (action.openRest) TakeSource.restBatch(batches, plan)?.let { ChangeBody.BatchOpened(it, today) } else null
        return Planned.Changes(
            bodies + listOfNotNull(opened),
            NoticeMessage.Taken(product.name, taken, product.unit, action.outcome),
            undoable = true,
        )
    }

    /** The change `batchOpened` for today. The replay gives the reason when the batch is not there or has ended. */
    private fun openBatch(action: InventoryAction.OpenBatch, inventory: Inventory, today: CalendarDate): Planned {
        val batch = inventory.batch(action.batchId)
        val name = batch?.productId?.let(inventory::product)?.name.orEmpty()
        return Planned.Changes(listOf(ChangeBody.BatchOpened(action.batchId, today)), NoticeMessage.Opened(name), undoable = true)
    }

    /**
     * The change `batchFrozen` for today. The plan does the freeze check for the batch as it is in the inventory now:
     * the replay does not do it. The replay gives the reason when the batch or the storage area is not there.
     */
    private fun freezeBatch(action: InventoryAction.FreezeBatch, inventory: Inventory, today: CalendarDate, foods: FoodTable): Planned {
        val batch = inventory.batch(action.batchId) ?: return Planned.Refused(RejectionReason.UNKNOWN_BATCH)
        val product = inventory.product(batch.productId) ?: return Planned.Refused(RejectionReason.UNKNOWN_PRODUCT)
        val kind = inventory.storageAreas.firstOrNull { it.id == batch.storageAreaId }?.kind
            ?: return Planned.Refused(RejectionReason.UNKNOWN_STORAGE_AREA)
        val target = inventory.storageAreas.firstOrNull { it.id == action.storageAreaId }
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

    /** The change `batchThawed` for today. The replay gives the reason when the batch or the storage area is not there. */
    private fun thawBatch(action: InventoryAction.ThawBatch, inventory: Inventory, today: CalendarDate): Planned {
        val batch = inventory.batch(action.batchId)
        val name = batch?.productId?.let(inventory::product)?.name.orEmpty()
        val areaName = inventory.storageAreas.firstOrNull { it.id == action.storageAreaId }?.name.orEmpty()
        return Planned.Changes(
            listOf(ChangeBody.BatchThawed(action.batchId, action.storageAreaId, today)),
            NoticeMessage.Moved(name, areaName),
            undoable = true,
        )
    }

    /** Only a change to a freezer date clears the frozen date. Other edits keep it. */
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
        val others = inventory.batches.any { it.productId == action.productId && it.id !in ids }
        return if (others) {
            Planned.Changes(action.batchIds.map(ChangeBody::BatchDeleted), NoticeMessage.BatchDeleted(name, action.batchIds.size), undoable = true)
        } else {
            Planned.Changes(listOf(ChangeBody.ProductDeleted(action.productId)), NoticeMessage.FoodDeleted(name), undoable = true)
        }
    }
}

/** Makes the changes that the phone adds to the change log, and checks them before the write. */
object NewChanges {
    /**
     * The changes for the [bodies], in their order. The replay sorts by the instant, so each change gets an instant
     * that is after all changes in the [log] and after the change before it. The instant is [now], or later when the
     * clock of the phone went back.
     */
    fun stamp(bodies: List<ChangeBody>, log: List<Change>, now: Long, origin: String, newId: () -> String): List<Change> {
        val last = log.maxOfOrNull { it.at }
        return stampAfter(bodies, last, now, origin, newId)
    }

    /** O(bodies.size) version of [stamp] when the largest instant in the log is already known. */
    fun stampAfter(bodies: List<ChangeBody>, lastAt: Long?, now: Long, origin: String, newId: () -> String): List<Change> {
        val first = if (lastAt == null || lastAt < now) now else lastAt + 1
        return bodies.mapIndexed { index, body -> Change(newId(), first + index, origin, body) }
    }

    /**
     * Why the new changes cannot apply: the reason of the first change that the replay rejects in [next] and did not
     * reject in [previous]. It is null when the replay rejects no more changes than before.
     */
    fun rejection(previous: Inventory, next: Inventory): RejectionReason? {
        val before = previous.rejected.mapTo(HashSet()) { it.changeId }
        return next.rejected.firstOrNull { it.changeId !in before }?.reason
    }
}

/**
 * The later expiry date of a batch that is expiring or expired, when the person says that the food is still good.
 *
 * The quick choices add days to the expiry date. An expired batch starts from today, not from its expiry date: one more
 * day for food that expired three days ago means good until tomorrow, not still expired.
 */
object LaterExpiry {
    /** The quick choices, in days: one day and one week. */
    val quickDays = listOf(1, 7)

    /** The expiry date [days] after the expiry date, or after [today] when the expiry date is before today. */
    fun date(expiry: CalendarDate, today: CalendarDate, days: Int): CalendarDate {
        require(days > 0) { "The days must be more than 0" }
        return checkNotNull(maxOf(expiry, today).plusDays(days)) { "The date is out of range" }
    }
}
