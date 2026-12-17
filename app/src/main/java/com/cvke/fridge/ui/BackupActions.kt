package com.cvke.fridge.ui

import android.net.Uri
import com.cvke.fridge.backup.BackupSummary
import com.cvke.fridge.backup.BackupTooLarge
import com.cvke.fridge.backup.LocalBackup
import com.cvke.fridge.backup.PhotoProgress
import com.cvke.fridge.backup.PreparedRestore
import com.cvke.fridge.backup.UnsupportedBackup
import com.cvke.fridge.data.InventoryChanged
import com.cvke.fridge.data.UnreadableChangeLog
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class BackupReview(val createdAt: Long, val phone: BackupSummary, val backup: BackupSummary)

internal enum class BackupWork { SAVE, CHECK, RESTORE }

internal enum class BackupMessage {
    SAVED, RESTORED, PICKER_UNAVAILABLE, SAVE_FAILED, SAVE_CANCELLED, CHECK_FAILED, TOO_LARGE, UNSUPPORTED, CHANGED, RESTORE_FAILED,
}

internal data class PhotoCount(val completed: Int, val total: Int)

internal data class BackupState(
    val review: BackupReview? = null,
    val work: BackupWork? = null,
    val message: BackupMessage? = null,
    val progress: PhotoCount? = null,
)

/** Owned by the activity view model. A rotation keeps the preview. A new process must check the file again. */
internal class BackupActions(
    private val scope: CoroutineScope,
    private val storage: LocalBackup,
    private val replace: suspend (PreparedRestore, PhotoProgress) -> Unit,
    private val onUnreadableLog: () -> Unit,
) {
    private val _state = MutableStateFlow(BackupState())
    val state = _state.asStateFlow()
    private var prepared: PreparedRestore? = null
    private var job: Job? = null

    fun save(uri: Uri?) {
        if (uri == null) return pickerCancelled()
        start(BackupWork.SAVE) { before, progress ->
            storage.save(uri, prepared, progress)
            before.copy(message = BackupMessage.SAVED)
        }
    }

    fun inspect(uri: Uri?) {
        if (uri == null) return pickerCancelled()
        if (prepared != null) return
        start(BackupWork.CHECK) { _, progress ->
            val copy = storage.inspect(uri, progress)
            prepared = copy
            BackupState(review = BackupReview(copy.backup.createdAt, copy.current, copy.backup.summary))
        }
    }

    /** A picker result or a successful safety copy can never take this step. */
    fun confirm() {
        val copy = prepared ?: return
        start(BackupWork.RESTORE) { _, progress ->
            replace(copy, progress)
            prepared = null
            BackupState(message = BackupMessage.RESTORED)
        }
    }

    fun pickerUnavailable() {
        _state.value = _state.value.copy(message = BackupMessage.PICKER_UNAVAILABLE)
    }

    private fun pickerCancelled() {
        // Do not leave an earlier success message on the screen for a file that was never saved.
        _state.value = _state.value.copy(message = null)
    }

    fun cancel() {
        if (_state.value.work != BackupWork.SAVE) return reset()
        job?.cancel()
        // Keep the review open if the person cancelled a safety copy.
        _state.value = BackupState(review = _state.value.review, message = BackupMessage.SAVE_CANCELLED)
    }

    fun reset() {
        if (_state.value.work == BackupWork.RESTORE) return
        job?.cancel()
        discard()
        _state.value = BackupState()
    }

    private fun discard() {
        val copy = prepared ?: return
        prepared = null
        scope.launch { storage.discard(copy) }
    }

    private fun start(work: BackupWork, operation: suspend (BackupState, PhotoProgress) -> BackupState) {
        val before = _state.value
        if (before.work != null) return
        _state.value = before.copy(work = work, message = null)
        job = scope.launch {
            try {
                _state.value = operation(before) { completed, total ->
                    // Report large sets in steps of about five percent. Ignore late reports after cancellation.
                    if (total >= 20 && (completed == total || completed % ((total + 19) / 20) == 0)) {
                        val count = if (completed < total) PhotoCount(completed, total) else null
                        _state.update { if (isActive && it.work == work) it.copy(progress = count) else it }
                    }
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                ensureActive()
                if (failure is UnreadableChangeLog) {
                    discard()
                    _state.value = BackupState()
                    onUnreadableLog()
                    return@launch
                }
                // A document provider can also throw a runtime exception when access goes away.
                if (failure !is IOException && failure !is RuntimeException) throw failure
                val message = when {
                    failure is InventoryChanged -> BackupMessage.CHANGED
                    failure is BackupTooLarge -> BackupMessage.TOO_LARGE
                    failure is UnsupportedBackup -> BackupMessage.UNSUPPORTED
                    work == BackupWork.SAVE -> BackupMessage.SAVE_FAILED
                    work == BackupWork.CHECK -> BackupMessage.CHECK_FAILED
                    else -> BackupMessage.RESTORE_FAILED
                }
                if (work == BackupWork.SAVE && failure !is InventoryChanged) {
                    _state.value = before.copy(message = message)
                } else {
                    discard()
                    _state.value = BackupState(message = message)
                }
            }
        }
    }
}
