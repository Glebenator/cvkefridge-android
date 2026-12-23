// Keep one active message and accept only the action that it offers.
package com.cvke.fridge.ui

import com.cvke.fridge.core.Change
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.NoticeMessage
import com.cvke.fridge.inventory.Planned
import com.cvke.fridge.photo.RemovedPhoto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class Notice(
    val id: Long,
    val message: NoticeMessage,
    val undo: InventoryAction.Undo? = null,
    val retry: InventoryAction? = null,
    val restorePhoto: RemovedPhoto? = null,
) {
    internal val stockUndoPending get() = undo != null || retry is InventoryAction.Undo

    internal val canRestorePhoto: Boolean
        get() = restorePhoto != null || message is NoticeMessage.Deleted || retry is InventoryAction.Undo
}

internal class Notices(private val onPhotoReleased: () -> Unit = {}) {
    private val current = MutableStateFlow<Notice?>(null)
    val visible = current.asStateFlow()
    private var lastId = 0L

    private inline fun replace(show: () -> Unit) {
        val previous = current.value
        show()
        if (previous?.canRestorePhoto == true && current.value?.canRestorePhoto != true) onPhotoReleased()
    }

    fun post(message: NoticeMessage, retry: InventoryAction? = null, restorePhoto: RemovedPhoto? = null) = replace {
        current.value = Notice(++lastId, message, retry = retry, restorePhoto = restorePhoto)
    }

    fun saved(plan: Planned.Changes, added: List<Change>) = replace {
        val message = plan.message ?: return@replace endStockActions()
        val undo = if (plan.undoable) InventoryAction.Undo(added.map(Change::id)) else null
        current.value = Notice(++lastId, message, undo)
    }

    fun endStockActions() {
        current.update { if (it?.undo != null || it?.retry != null) null else it }
    }

    fun clear() {
        current.value = null
    }

    fun dismiss(id: Long): Boolean {
        val notice = current.value ?: return false
        return notice.id == id && current.compareAndSet(notice, null)
    }

    fun begin(action: InventoryAction, source: Notice?): Boolean {
        if (source == null) return action !is InventoryAction.Undo
        if (source.undo != action && source.retry != action) return false
        return current.compareAndSet(source, null)
    }
}
