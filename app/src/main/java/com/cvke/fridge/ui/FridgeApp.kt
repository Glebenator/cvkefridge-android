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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.cvke.fridge.R
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.inventory.NoticeMessage
import com.cvke.fridge.reminder.TestReminderResult
import com.cvke.fridge.scan.ScanRead
import com.cvke.fridge.ui.theme.Motion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * The app: the back stack of the screens, and the snackbar for the result of an action. The first screen has the
 * tabs. The other screens open above the tabs, with no navigation bar, and the system back gesture closes them with
 * the preview of the screen below. The back stack stays when Android stops the app in the background.
 *
 * The scanner opens the add form above itself. "Save and scan next" closes the form and shows the scanner again.
 * "Save" closes the form and the scanner. "Add by hand" on the scanner opens a form with no scan above the scanner.
 * "Scan date" on a form opens the date scanner above the form. The accepted date goes to the form through the view
 * model, by the token of the form, with the date type that its label words give, and the date scanner closes.
 *
 * A tap on the reminder notification closes the screens above the tabs and shows My Fridge with the expiring and the
 * expired food, also when the app is open.
 *
 * The screens get the state of the view model and call it for each action. No screen keeps a copy of the inventory.
 *
 * @param pickPhoto Opens the photo picker for a product photo. The device tests give a source with no screen.
 * @param takePhoto Opens the camera app for a product photo. The device tests give a camera with no screen.
 * @param scanReads The reads of the scanners that do not come from the camera. The app has none; the device tests give
 *   fixed reads.
 */
@Composable
fun FridgeApp(
    viewModel: FridgeViewModel,
    pickPhoto: ActivityResultContract<Unit, Uri?>,
    takePhoto: ActivityResultContract<Uri, Boolean>,
    scanReads: Flow<ScanRead> = emptyFlow(),
) {
    val showRequest by viewModel.showRequest.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    NoticeSnackbar(viewModel.notice, snackbar, onAction = viewModel::noticeAction, onShown = viewModel::noticeShown)

    val backStack = rememberNavBackStack(Screen.Tabs)
    fun open(screen: Screen) {
        // Two fast taps do not open the same screen two times.
        if (backStack.lastOrNull() != screen) backStack.add(screen)
    }
    fun close(screen: Screen) {
        backStack.remove(screen)
    }
    // A lookup stops when the scanner leaves the back stack, by its close button or by the back gesture. It does not
    // stop when the screen turns.
    val scanning = backStack.any { it is Screen.Scan }
    LaunchedEffect(scanning) { if (!scanning) viewModel.cancelLookup() }
    // A tap on the reminder shows My Fridge. The screens above the tabs close, as with a new start of the app.
    LaunchedEffect(showRequest) {
        if (showRequest != null) while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }
    val forward = screenChange(towardsEnd = true)
    val back = screenChange(towardsEnd = false)
    NavDisplay(
        backStack = backStack,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
        transitionSpec = { forward },
        popTransitionSpec = { back },
        predictivePopTransitionSpec = { back },
        entryProvider = entryProvider<NavKey> {
            entry<Screen.Tabs> {
                val state by viewModel.state.collectAsStateWithLifecycle()
                val photos by viewModel.photos.collectAsStateWithLifecycle()
                val reminders by viewModel.reminderSettings.collectAsStateWithLifecycle()
                TabsScreen(
                    state = state,
                    photos = photos,
                    snackbar = snackbar,
                    onAddFood = { open(Screen.AddFood(openAreaId = it)) },
                    onScan = { open(Screen.Scan(openAreaId = it)) },
                    onOpenFood = { open(Screen.Food(it)) },
                    onAddAgain = { open(Screen.AddFood(productId = it, again = true)) },
                    onManageAreas = { open(Screen.StorageAreas) },
                    onPerform = viewModel::perform,
                    onTryAgain = viewModel::load,
                    reminders = reminders,
                    onTurnOnReminders = { viewModel.setRemindersOn(on = true, fromOffer = true) },
                    onDismissReminderOffer = viewModel::dismissReminderOffer,
                    onPermissionAsked = viewModel::notificationPermissionAsked,
                    showRequest = showRequest,
                    onShowRequestDone = viewModel::showRequestDone,
                    settings = { insets ->
                        val appearance by viewModel.appearance.collectAsStateWithLifecycle()
                        SettingsScreen(
                            settings = reminders,
                            appearance = appearance,
                            onSetRemindersOn = { viewModel.setRemindersOn(it) },
                            onSetTime = viewModel::setReminderTime,
                            onSetLeadDays = viewModel::setReminderLeadDays,
                            onPermissionAsked = viewModel::notificationPermissionAsked,
                            onSendTestReminder = viewModel::sendTestReminder,
                            onSetWallpaperColours = viewModel::setWallpaperColours,
                            insets = insets,
                        )
                    },
                )
            }
            entry<Screen.AddFood> { screen ->
                val state by viewModel.state.collectAsStateWithLifecycle()
                val formWrite by viewModel.formWrite.collectAsStateWithLifecycle()
                val photos by viewModel.photos.collectAsStateWithLifecycle()
                val formPhotos by viewModel.formPhotos.collectAsStateWithLifecycle()
                val recentHidden by viewModel.recentHidden.collectAsStateWithLifecycle()
                val scannedDates by viewModel.scannedDates.collectAsStateWithLifecycle()
                AddFoodScreen(
                    screen = screen,
                    state = state,
                    formWrite = formWrite,
                    snackbar = snackbar,
                    photos = photos,
                    formPhotos = formPhotos,
                    pickPhoto = pickPhoto,
                    takePhoto = takePhoto,
                    newCapture = viewModel::newCameraCapture,
                    onMakePhoto = viewModel::makeFormPhoto,
                    onFormPhotoRead = viewModel::formPhotoRead,
                    onDiscardPhoto = viewModel::discardFormPhoto,
                    onPerform = { action, token, photo -> viewModel.perform(action, token, photo) },
                    onFormWriteRead = viewModel::formWriteRead,
                    recentHidden = recentHidden,
                    onHideRecent = viewModel::hideRecent,
                    onManageAreas = { open(Screen.StorageAreas) },
                    scannedDates = scannedDates,
                    onScanDate = { open(Screen.ScanDate(it)) },
                    onScannedDateRead = viewModel::scannedDateRead,
                    onScan = {
                        // The scanner takes the place of the empty form.
                        close(screen)
                        open(Screen.Scan(screen.openAreaId))
                    },
                    onTryAgain = viewModel::load,
                    onClose = { close(screen) },
                    onSaved = { scanNext ->
                        close(screen)
                        // "Save" also closes the scanner below the form. "Save and scan next" shows it again.
                        if (!scanNext && backStack.lastOrNull() is Screen.Scan) backStack.removeAt(backStack.lastIndex)
                    },
                )
            }
            entry<Screen.Scan> { screen ->
                val lookup by viewModel.lookup.collectAsStateWithLifecycle()
                ScanScreen(
                    lookup = lookup,
                    snackbar = snackbar,
                    onLookUp = viewModel::lookUp,
                    onCancelLookup = viewModel::cancelLookup,
                    onLookupShown = viewModel::lookupShown,
                    onOpenForm = { scanned, productId -> open(Screen.AddFood(productId, screen.openAreaId, scanned)) },
                    onAddByHand = { open(Screen.AddFood(openAreaId = screen.openAreaId)) },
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
                val state by viewModel.state.collectAsStateWithLifecycle()
                val photos by viewModel.photos.collectAsStateWithLifecycle()
                val photoImports by viewModel.photoImports.collectAsStateWithLifecycle()
                FoodDetailScreen(
                    screen = screen,
                    state = state,
                    photo = photos[screen.productId],
                    addingPhoto = screen.productId in photoImports,
                    pickPhoto = pickPhoto,
                    takePhoto = takePhoto,
                    newCapture = viewModel::newCameraCapture,
                    onPhotoPicked = { viewModel.setPhoto(screen.productId, it) },
                    onRemovePhoto = { viewModel.removePhoto(screen.productId) },
                    snackbar = snackbar,
                    onEditProduct = { open(Screen.EditProduct(screen.productId)) },
                    onEditBatch = { open(Screen.EditBatch(it)) },
                    onAddBatch = { open(Screen.AddFood(productId = screen.productId, again = true)) },
                    onPerform = viewModel::perform,
                    onTryAgain = viewModel::load,
                    onBack = { close(screen) },
                )
            }
            entry<Screen.EditProduct> { screen ->
                val state by viewModel.state.collectAsStateWithLifecycle()
                val formWrite by viewModel.formWrite.collectAsStateWithLifecycle()
                EditProductScreen(
                    screen = screen,
                    state = state,
                    formWrite = formWrite,
                    snackbar = snackbar,
                    onPerform = viewModel::perform,
                    onFormWriteRead = viewModel::formWriteRead,
                    onTryAgain = viewModel::load,
                    onClose = { close(screen) },
                )
            }
            entry<Screen.EditBatch> { screen ->
                val state by viewModel.state.collectAsStateWithLifecycle()
                val formWrite by viewModel.formWrite.collectAsStateWithLifecycle()
                val scannedDates by viewModel.scannedDates.collectAsStateWithLifecycle()
                EditBatchScreen(
                    screen = screen,
                    state = state,
                    formWrite = formWrite,
                    snackbar = snackbar,
                    onPerform = viewModel::perform,
                    onFormWriteRead = viewModel::formWriteRead,
                    onManageAreas = { open(Screen.StorageAreas) },
                    scannedDates = scannedDates,
                    onScanDate = { open(Screen.ScanDate(it)) },
                    onScannedDateRead = viewModel::scannedDateRead,
                    onTryAgain = viewModel::load,
                    onClose = { close(screen) },
                )
            }
            entry<Screen.StorageAreas> { screen ->
                val state by viewModel.state.collectAsStateWithLifecycle()
                val formWrite by viewModel.formWrite.collectAsStateWithLifecycle()
                StorageAreasScreen(
                    state = state,
                    formWrite = formWrite,
                    snackbar = snackbar,
                    onPerform = viewModel::perform,
                    onFormWriteRead = viewModel::formWriteRead,
                    onTryAgain = viewModel::load,
                    onBack = { close(screen) },
                )
            }
        },
    )
}

/**
 * The change from one screen to the next: a short slide with a fade, in the motion values of the design system. A
 * screen that opens comes from the end edge. A screen that closes goes back to it.
 */
private fun screenChange(towardsEnd: Boolean): ContentTransform {
    val spec = tween<Float>(Motion.ENTER_MILLIS, easing = Motion.standard)
    val slide = tween<androidx.compose.ui.unit.IntOffset>(Motion.ENTER_MILLIS, easing = Motion.standard)
    return if (towardsEnd) {
        (slideInHorizontally(slide) { it / 8 } + fadeIn(spec)) togetherWith fadeOut(spec)
    } else {
        fadeIn(spec) togetherWith (slideOutHorizontally(slide) { it / 8 } + fadeOut(spec))
    }
}

/**
 * Shows the message of the view model in the [NoticeHost] of the screen. A message for an action that the person can
 * undo has the button "Undo". A message for a failed write has the button "Try again". A new message replaces the one
 * on the screen.
 */
@Composable
private fun NoticeSnackbar(
    notices: StateFlow<Notice?>,
    snackbar: SnackbarHostState,
    onAction: (Notice) -> Unit,
    onShown: (Long) -> Unit,
) {
    val notice = notices.collectAsStateWithLifecycle().value
    val text = notice?.let { noticeText(it.message) }
    val label = when {
        notice?.undo != null || notice?.restorePhoto != null -> stringResource(R.string.action_undo)
        notice?.retry != null -> stringResource(R.string.action_try_again)
        else -> null
    }
    LaunchedEffect(notice?.id) {
        if (notice == null || text == null) return@LaunchedEffect
        val result = snackbar.showSnackbar(NoticeVisuals(text, label, noticeTone(notice.message)))
        if (result == SnackbarResult.ActionPerformed) onAction(notice)
        onShown(notice.id)
    }
}

private fun noticeTone(message: NoticeMessage): NoticeTone = when (message) {
    is NoticeMessage.Added, is NoticeMessage.Taken, is NoticeMessage.ExpiryMoved, is NoticeMessage.Opened, is NoticeMessage.Moved,
    NoticeMessage.RemindersOn -> NoticeTone.DONE
    is NoticeMessage.FoodDeleted, is NoticeMessage.BatchDeleted, is NoticeMessage.StorageAreaDeleted, NoticeMessage.PhotoRemoved ->
        NoticeTone.REMOVED
    NoticeMessage.RemindersInSettings -> NoticeTone.INFO
    NoticeMessage.SaveFailed, is NoticeMessage.Refused, NoticeMessage.FreezeNotPermitted, NoticeMessage.SettingsNotSaved,
    NoticeMessage.PhotoFailed, NoticeMessage.PhotoNotRemoved -> NoticeTone.PROBLEM
    is NoticeMessage.TestReminder -> when (message.result) {
        TestReminderResult.SENT -> NoticeTone.DONE
        TestReminderResult.NOTHING_TO_SEND -> NoticeTone.INFO
        TestReminderResult.NOT_ALLOWED -> NoticeTone.PROBLEM
    }
}

@Composable
private fun noticeText(message: NoticeMessage): String = when (message) {
    is NoticeMessage.Added -> stringResource(R.string.notice_added, message.name)
    is NoticeMessage.Taken -> stringResource(
        if (message.outcome == Outcome.USED) R.string.notice_used else R.string.notice_thrown_away,
        quantityText(message.quantity, message.unit),
        message.name,
    )
    is NoticeMessage.FoodDeleted -> stringResource(R.string.notice_deleted, message.name)
    is NoticeMessage.BatchDeleted -> pluralStringResource(R.plurals.notice_batches_deleted, message.count, message.count, message.name)
    is NoticeMessage.StorageAreaDeleted -> stringResource(R.string.notice_deleted, message.name)
    is NoticeMessage.ExpiryMoved -> stringResource(R.string.notice_expiry_moved, message.name, dateText(message.date))
    is NoticeMessage.Opened -> stringResource(R.string.notice_opened, message.name)
    is NoticeMessage.Moved -> stringResource(R.string.notice_moved, message.name, message.areaName)
    NoticeMessage.FreezeNotPermitted -> stringResource(R.string.notice_freeze_not_permitted)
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
