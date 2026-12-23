// Connect the app screens and show the result of each action.
package com.cvke.fridge.ui

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.cvke.fridge.EntryPoint
import com.cvke.fridge.R
import com.cvke.fridge.backup.BackupPicker
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.inventory.NoticeMessage
import com.cvke.fridge.photo.PreparedPhoto
import com.cvke.fridge.reminder.TestReminderResult
import com.cvke.fridge.scan.ScanRead
import com.cvke.fridge.ui.theme.Motion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@Composable
fun FridgeApp(
    viewModel: FridgeViewModel,
    pickPhoto: ActivityResultContract<Unit, Uri?>,
    takePhoto: ActivityResultContract<Uri, Boolean>,
    backupPicker: BackupPicker,
    scanReads: Flow<ScanRead> = emptyFlow(),
) {
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val entryRequest by viewModel.entryRequest.collectAsStateWithLifecycle()
    val contracts = remember(pickPhoto, takePhoto) { PhotoContracts(pickPhoto, takePhoto) }
    val snackbar = remember { SnackbarHostState() }
    NoticeSnackbar(notice, snackbar, onAction = viewModel::noticeAction, onShown = viewModel::noticeShown)

    val backStack = rememberNavBackStack(Screen.Tabs)
    fun open(screen: Screen) {
        if (backStack.lastOrNull() != screen) backStack.add(screen)
    }
    fun close(screen: Screen) {
        backStack.remove(screen)
    }
    var manualRequests by rememberSaveable { mutableIntStateOf(0) }
    fun addByHand(scanner: Screen, areaId: String?) {
        if (backStack.lastOrNull() != scanner) return
        close(scanner)
        if (backStack.lastOrNull() is Screen.AddFood) {
            manualRequests++
        } else {
            open(Screen.AddFood(openAreaId = areaId, byHand = true))
        }
    }
    val scanning = backStack.any { it is Screen.Scan }
    LaunchedEffect(scanning) { if (!scanning) viewModel.cancelLookup() }
    val inReceipt = Screen.Receipt in backStack
    LaunchedEffect(inReceipt) { if (!inReceipt) viewModel.closeReceipt() }
    val inBackup = Screen.Backup in backStack
    LaunchedEffect(inBackup) { if (!inBackup) viewModel.backup.reset() }
    val protectEdits = backStack.any { it != Screen.Tabs && it != Screen.Household }
    LaunchedEffect(protectEdits) { viewModel.sharing.protectEdits(protectEdits) }
    fun follow(request: FridgeViewModel.EntryRequest) {
        if (Screen.Household in backStack) viewModel.sharing.leaveSetup()
        while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        when (val destination = request.destination) {
            EntryPoint.Add -> open(Screen.AddFood())
            is EntryPoint.Food -> open(Screen.Food(destination.productId, destination.batchId?.let { listOf(it) }))
            EntryPoint.Attention, EntryPoint.Reminder, EntryPoint.Settings -> return
        }
        viewModel.showRequestDone(request)
    }
    val editing = backStack.any { it is Screen.AddFood || it is Screen.EditProduct || it is Screen.EditBatch }
    val request = entryRequest
    if (request != null && editing) {
        val stay = { viewModel.showRequestDone(request) }
        AlertDialog(
            onDismissRequest = stay,
            title = { Text(stringResource(R.string.entry_discard_title)) },
            text = { Text(stringResource(R.string.entry_discard_body)) },
            confirmButton = {
                TextButton({ follow(request) }, Modifier.testTag("entry_discard")) { Text(stringResource(R.string.entry_discard)) }
            },
            dismissButton = {
                TextButton(stay, Modifier.testTag("entry_keep_editing")) { Text(stringResource(R.string.entry_keep_editing)) }
            },
        )
    } else {
        LaunchedEffect(request) { if (request != null) follow(request) }
    }
    val forward = screenChange(towardsEnd = true)
    val back = screenChange(towardsEnd = false)
    NavDisplay(
        backStack = backStack,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        onBack = {
            if (backStack.lastOrNull() == Screen.Household) viewModel.sharing.leaveSetup()
            if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        },
        transitionSpec = { forward },
        popTransitionSpec = { back },
        predictivePopTransitionSpec = { back },
        entryProvider = entryProvider<NavKey> {
            entry<Screen.Tabs> {
                TabsScreen(
                    viewModel = viewModel,
                    entryRequest = request.takeUnless { editing },
                    snackbar = snackbar,
                    onAddFood = ::open,
                    onScan = { open(Screen.Scan(openAreaId = it)) },
                    onScanReceipt = {
                        if (backStack.lastOrNull() == Screen.Tabs) {
                            viewModel.startReceipt(null)
                            open(Screen.Receipt)
                        }
                    },
                    onOpenFood = ::open,
                    onAddDate = { open(Screen.EditBatch(it, addDate = true)) },
                    onManageAreas = { open(Screen.StorageAreas) },
                    onBackup = { open(Screen.Backup) },
                    onHousehold = { open(Screen.Household) },
                )
            }
            entry<Screen.Backup> { screen ->
                BackupScreen(viewModel, backupPicker, onBack = { close(screen) })
            }
            entry<Screen.Household> { screen ->
                val stock by viewModel.state.collectAsStateWithLifecycle()
                HouseholdScreen(
                    viewModel.sharing, snackbar, notice?.stockUndoPending == true,
                    (stock as? FridgeUiState.Ready)?.foods, onBack = { close(screen) },
                )
            }
            entry<Screen.AddFood> { screen ->
                AddFoodScreen(
                    viewModel = viewModel,
                    contracts = contracts,
                    screen = screen,
                    manualRequests = manualRequests,
                    snackbar = snackbar,
                    onManageAreas = { open(Screen.StorageAreas) },
                    onScanDate = { open(Screen.ScanDate(it)) },
                    onScan = { photo -> open(Screen.Scan(screen.openAreaId, photo)) },
                    onScanReceipt = {
                        if (backStack.lastOrNull() == screen) {
                            viewModel.startReceipt(screen.openAreaId)
                            open(Screen.Receipt)
                        }
                    },
                    onClose = { close(screen) },
                    onSaved = { scanNext ->
                        close(screen)
                        val scanner = backStack.lastOrNull() as? Screen.Scan
                        if (scanner != null) {
                            val draft = backStack.getOrNull(backStack.lastIndex - 1) as? Screen.AddFood
                            if (draft != null) {
                                close(draft)
                                scanner.draftPhoto?.let { viewModel.discardFormPhoto(PreparedPhoto(it)) }
                            }
                            if (!scanNext) close(scanner)
                        }
                    },
                )
            }
            entry<Screen.Receipt> { screen ->
                val session = remember { viewModel.receipt }
                if (session == null) {
                    LaunchedEffect(screen) { close(screen) }
                } else ReceiptScreen(
                    viewModel = viewModel,
                    session = session,
                    snackbar = snackbar,
                    readsWithoutCamera = scanReads,
                    onManageAreas = { open(Screen.StorageAreas) },
                    onScanDate = { open(Screen.ScanDate(it)) },
                    onClose = { if (backStack.lastOrNull() == screen) close(screen) },
                    onAddByHand = { addByHand(screen, session.openAreaId) },
                    onSaved = {
                        if (backStack.lastOrNull() == screen) {
                            close(screen)
                            (backStack.lastOrNull() as? Screen.AddFood)?.let(::close)
                        }
                    },
                )
            }
            entry<Screen.Scan> { screen ->
                ScanScreen(
                    viewModel = viewModel,
                    snackbar = snackbar,
                    onOpenForm = { scanned, productId -> open(Screen.AddFood(productId, screen.openAreaId, scanned)) },
                    onAddByHand = { addByHand(screen, screen.openAreaId) },
                    onClose = { close(screen) },
                    readsWithoutCamera = scanReads,
                )
            }
            entry<Screen.ScanDate> { screen ->
                DateScanScreen(
                    onUse = { date ->
                        viewModel.dateScanned(screen.formToken, date)
                        close(screen)
                    },
                    onClose = { close(screen) },
                    readsWithoutCamera = scanReads,
                )
            }
            entry<Screen.Food> { screen ->
                FoodDetailScreen(
                    viewModel = viewModel,
                    contracts = contracts,
                    screen = screen,
                    snackbar = snackbar,
                    onEditProduct = { open(Screen.EditProduct(screen.productId)) },
                    onEditBatch = { open(Screen.EditBatch(it)) },
                    onAddBatch = { open(Screen.AddFood(productId = screen.productId, openAreaId = it)) },
                    onBack = { close(screen) },
                )
            }
            entry<Screen.EditProduct> { screen ->
                EditProductScreen(viewModel, screen, snackbar, onClose = { close(screen) })
            }
            entry<Screen.EditBatch> { screen ->
                EditBatchScreen(
                    viewModel = viewModel,
                    screen = screen,
                    snackbar = snackbar,
                    onManageAreas = { open(Screen.StorageAreas) },
                    onScanDate = { open(Screen.ScanDate(it)) },
                    onClose = { close(screen) },
                )
            }
            entry<Screen.StorageAreas> { screen ->
                StorageAreasScreen(viewModel, snackbar, onBack = { close(screen) })
            }
        },
    )
}

private fun screenChange(towardsEnd: Boolean): ContentTransform {
    val spec = tween<Float>(Motion.ENTER_MILLIS, easing = Motion.standard)
    val slide = tween<androidx.compose.ui.unit.IntOffset>(Motion.ENTER_MILLIS, easing = Motion.standard)
    return if (towardsEnd) {
        (slideInHorizontally(slide) { it / 8 } + fadeIn(spec)) togetherWith fadeOut(spec)
    } else {
        fadeIn(spec) togetherWith (slideOutHorizontally(slide) { it / 8 } + fadeOut(spec))
    }
}

@Composable
private fun NoticeSnackbar(notice: Notice?, snackbar: SnackbarHostState, onAction: (Notice) -> Unit, onShown: (Long) -> Unit) {
    val text = notice?.let { noticeText(it.message) }
    val label = when {
        notice?.undo != null || notice?.restorePhoto != null -> stringResource(R.string.action_undo)
        notice?.retry != null -> stringResource(R.string.action_try_again)
        else -> null
    }
    LaunchedEffect(notice?.id) {
        if (notice == null || text == null) return@LaunchedEffect
        val result = snackbar.showSnackbar(NoticeVisuals(text, label, noticeTone(notice.message)))
        if (result == SnackbarResult.ActionPerformed) onAction(notice) else onShown(notice.id)
    }
}

private fun noticeTone(message: NoticeMessage): NoticeTone = when (message) {
    is NoticeMessage.Added, is NoticeMessage.ReceiptAdded, is NoticeMessage.Taken, is NoticeMessage.ExpiryMoved, is NoticeMessage.Opened, is NoticeMessage.Moved,
    is NoticeMessage.Split, NoticeMessage.RemindersOn -> NoticeTone.DONE
    is NoticeMessage.Deleted, is NoticeMessage.BatchDeleted, NoticeMessage.PhotoRemoved ->
        NoticeTone.REMOVED
    NoticeMessage.RemindersInSettings -> NoticeTone.INFO
    NoticeMessage.SaveFailed, is NoticeMessage.Refused, NoticeMessage.FreezeNotPermitted, NoticeMessage.StockChanged, NoticeMessage.SettingsNotSaved,
    NoticeMessage.PhotoFailed, NoticeMessage.PhotoNotRemoved -> NoticeTone.PROBLEM
    is NoticeMessage.TestReminder -> when (message.result) {
        TestReminderResult.SENT -> NoticeTone.DONE
        TestReminderResult.NOTHING_TO_SEND -> NoticeTone.INFO
        TestReminderResult.NOT_ALLOWED -> NoticeTone.PROBLEM
    }
}

@Composable
internal fun noticeText(message: NoticeMessage): String = when (message) {
    is NoticeMessage.Added -> stringResource(R.string.notice_added, message.name)
    is NoticeMessage.ReceiptAdded -> if (message.namesFailed) stringResource(R.string.receipt_names_failed)
        else pluralStringResource(R.plurals.receipt_added, message.count, message.count)
    is NoticeMessage.Taken -> stringResource(
        if (message.outcome == Outcome.USED) R.string.notice_used else R.string.notice_thrown_away,
        quantityText(message.quantity, message.unit),
        message.name,
    )
    is NoticeMessage.Deleted -> stringResource(R.string.notice_deleted, message.name)
    is NoticeMessage.BatchDeleted -> pluralStringResource(R.plurals.notice_batches_deleted, message.count, message.count, message.name)
    is NoticeMessage.ExpiryMoved -> stringResource(R.string.notice_expiry_moved, message.name, dateText(message.date))
    is NoticeMessage.Opened -> stringResource(R.string.notice_opened, message.name)
    is NoticeMessage.Moved -> stringResource(R.string.notice_moved, message.name, message.areaName)
    is NoticeMessage.Split -> {
        val amount = quantityText(message.quantity, message.unit)
        if (message.movedTo == null) stringResource(R.string.notice_part_opened, amount, message.name)
        else stringResource(R.string.notice_part_moved, amount, message.name, message.movedTo)
    }
    NoticeMessage.FreezeNotPermitted -> stringResource(R.string.notice_freeze_not_permitted)
    NoticeMessage.StockChanged -> stringResource(R.string.notice_stock_changed)
    NoticeMessage.SaveFailed -> stringResource(R.string.save_failed)
    is NoticeMessage.Refused -> stringResource(message.reason.message())
    NoticeMessage.RemindersOn -> stringResource(R.string.reminders_on)
    NoticeMessage.RemindersInSettings -> stringResource(R.string.reminders_in_settings)
    NoticeMessage.SettingsNotSaved -> stringResource(R.string.settings_not_saved)
    NoticeMessage.PhotoRemoved -> stringResource(R.string.notice_photo_removed)
    NoticeMessage.PhotoFailed -> stringResource(R.string.notice_photo_failed)
    NoticeMessage.PhotoNotRemoved -> stringResource(R.string.notice_photo_not_removed)
    is NoticeMessage.TestReminder -> stringResource(
        when (message.result) {
            TestReminderResult.SENT -> R.string.test_reminder_sent
            TestReminderResult.NOTHING_TO_SEND -> R.string.test_reminder_nothing
            TestReminderResult.NOT_ALLOWED -> R.string.test_reminder_not_allowed
        },
    )
}
