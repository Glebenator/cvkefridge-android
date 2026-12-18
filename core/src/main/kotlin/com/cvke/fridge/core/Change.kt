// Define the changes that form the inventory log.
package com.cvke.fridge.core

data class Change(val id: String, val at: Long, val origin: String, val body: ChangeBody)

sealed interface ChangeBody {
    data class ProductSaved(val product: Product) : ChangeBody

    data class ProductDeleted(val productId: String) : ChangeBody

    data class StorageAreaSaved(val id: String, val name: String, val kind: StorageKind) : ChangeBody

    data class StorageAreaDeleted(val storageAreaId: String) : ChangeBody

    data class BatchAdded(val batch: Batch) : ChangeBody

    data class BatchEdited(
        val batchId: String,
        val quantity: Long,
        val storageAreaId: String,
        val dateAdded: CalendarDate,
        val expiry: ExpiryDate?,
        val openedDate: CalendarDate?,
        val frozenDate: CalendarDate?,
        val thawedDate: CalendarDate?,
    ) : ChangeBody

    data class BatchOpened(val batchId: String, val date: CalendarDate) : ChangeBody

    data class BatchFrozen(val batchId: String, val storageAreaId: String, val date: CalendarDate) : ChangeBody

    data class BatchThawed(val batchId: String, val storageAreaId: String, val date: CalendarDate) : ChangeBody

    data class BatchUsed(val batchId: String, val quantity: Long, val date: CalendarDate) : ChangeBody

    data class BatchThrownAway(val batchId: String, val quantity: Long, val date: CalendarDate) : ChangeBody

    data class BatchDeleted(val batchId: String) : ChangeBody

    data class ChangeUndone(val changeId: String) : ChangeBody
}
