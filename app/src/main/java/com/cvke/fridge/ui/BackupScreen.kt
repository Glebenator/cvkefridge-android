package com.cvke.fridge.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.backup.BackupPicker
import com.cvke.fridge.ui.theme.BrandSpinner
import com.cvke.fridge.ui.theme.IconTile
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun BackupScreen(viewModel: FridgeViewModel, picker: BackupPicker, onBack: () -> Unit) {
    val inventory by viewModel.state.collectAsStateWithLifecycle()
    val actions = viewModel.backup
    val state by actions.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val create = rememberLauncherForActivityResult(picker.create, actions::save)
    val open = rememberLauncherForActivityResult(picker.open, actions::inspect)
    val review = state.review
    var showProducts by rememberSaveable(review != null) { mutableStateOf(false) }
    if (showProducts && review != null) {
        ReviewProducts(review) { showProducts = false }
        return
    }

    fun launchPicker(launch: () -> Unit) {
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            actions.pickerUnavailable()
        } catch (_: SecurityException) {
            actions.pickerUnavailable()
        }
    }
    fun save() = launchPicker {
        val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss", Locale.ROOT).format(LocalDateTime.now())
        create.launch(resources.getString(R.string.backup_filename, stamp))
    }
    fun choose() = launchPicker {
        open.launch(arrayOf(BackupPicker.ZIP, "application/x-zip-compressed", "application/octet-stream"))
    }
    fun back() {
        if (state.review != null || state.work != null) actions.cancel() else onBack()
    }
    BackHandler(enabled = state.review != null || state.work != null, onBack = ::back)
    val title = if (state.review == null) R.string.backup_title else R.string.backup_review_title
    val navigation = if (state.work == BackupWork.RESTORE) null else ::back
    SubScreen(stringResource(title), navigation, snackbar = null, tag = "backup_screen") { padding ->
        // Start at the top on a new result so that a message is visible at large font sizes.
        key(state.review != null, state.work, state.message) {
            FormColumn(padding) {
                val work = state.work
                when {
                    work != null -> BackupProgress(work, state.progress, actions::cancel)
                    inventory is FridgeUiState.LoadFailed -> {
                        Text(stringResource(R.string.backup_blocked), Modifier.testTag("backup_blocked"))
                        Button(viewModel::load) { Text(stringResource(R.string.action_try_again)) }
                    }
                    inventory !is FridgeUiState.Ready -> LoadingRow()
                    else -> {
                        state.message?.let { BackupStatus(it, review != null) }
                        if (review == null) {
                            BackupOptions(::save, ::choose)
                        } else {
                            ReviewBackup(review, state.message == BackupMessage.SAVED, ::save, actions::confirm, actions::reset) {
                                showProducts = true
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupOptions(onSave: () -> Unit, onChoose: () -> Unit) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BackupHeading(R.drawable.ic_save_backup, R.string.backup_create_title)
            Text(stringResource(R.string.backup_contents), style = MaterialTheme.typography.bodyMedium)
            FilePrivacy()
            Button(onSave, Modifier.backupAction("backup_save")) { Text(stringResource(R.string.backup_save)) }
        }
    }
    SurfaceCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BackupHeading(R.drawable.ic_restore_backup, R.string.backup_restore_title)
            Text(stringResource(R.string.backup_choose_body), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onChoose, Modifier.backupAction("backup_choose")) { Text(stringResource(R.string.backup_choose)) }
        }
    }
    PhoneSettings()
}

@Composable
private fun BackupHeading(@DrawableRes icon: Int, @StringRes title: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconTile(icon, scheme.primaryContainer, scheme.onPrimaryContainer)
        Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun FilePrivacy() {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(painterResource(R.drawable.ic_info), contentDescription = null, tint = color)
        Text(stringResource(R.string.backup_privacy), color = color, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PhoneSettings() {
    Text(
        stringResource(R.string.backup_preferences),
        Modifier.padding(horizontal = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

private fun Modifier.backupAction(tag: String) = fillMaxWidth().heightIn(min = 48.dp).testTag(tag)

@Composable
private fun ReviewBackup(
    review: BackupReview,
    saved: Boolean,
    onSave: () -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onProducts: () -> Unit,
) {
    val hasData = review.phone.changes > 0
    var confirming by rememberSaveable { mutableStateOf(false) }
    val time = Instant.ofEpochMilli(review.createdAt).atZone(ZoneId.systemDefault())
    Text(
        stringResource(R.string.backup_created, dateText(time.toLocalDate()), timeText(time.toLocalTime())),
        Modifier.semantics { heading() }.testTag("backup_preview"),
        style = MaterialTheme.typography.titleMedium,
    )
    Comparison(review, onProducts)
    PhoneSettings()
    if (hasData) {
        Text(stringResource(R.string.backup_replace_warning), style = MaterialTheme.typography.bodyLarge)
        if (!saved) {
            FilePrivacy()
            OutlinedButton(onSave, Modifier.backupAction("backup_safety")) { Text(stringResource(R.string.backup_safety)) }
        }
    }
    Button({ confirming = true }, Modifier.backupAction("backup_restore")) { Text(stringResource(R.string.backup_review_restore)) }
    TextButton(onCancel, Modifier.backupAction("backup_cancel")) { Text(stringResource(R.string.action_cancel)) }

    if (confirming) {
        val warning = when {
            !hasData -> R.string.backup_empty_confirm_body
            review.backup.changes == 0 -> R.string.backup_clear_body
            else -> R.string.backup_confirm_body
        }
        AlertDialog(
            onDismissRequest = { confirming = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.padding(16.dp).widthIn(max = 560.dp).fillMaxWidth(),
            title = { Text(stringResource(if (hasData) R.string.backup_confirm_title else R.string.backup_empty_confirm_title)) },
            text = { Text(stringResource(warning), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton({ confirming = false; onConfirm() }, Modifier.testTag("backup_confirm")) {
                    if (hasData) {
                        Text(stringResource(R.string.backup_confirm), color = MaterialTheme.colorScheme.error)
                    } else {
                        Text(stringResource(R.string.backup_review_restore))
                    }
                }
            },
            dismissButton = {
                TextButton({ confirming = false }, Modifier.testTag("backup_dismiss")) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun Comparison(review: BackupReview, onProducts: () -> Unit) {
    val phone = review.phone
    val backup = review.backup
    SurfaceCard(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
            val stacked = maxWidth / LocalDensity.current.fontScale < 292.dp
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!stacked) {
                    Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spacer(Modifier.weight(1.5f))
                        val style = MaterialTheme.typography.labelLarge
                        Text(stringResource(R.string.backup_this_phone), Modifier.weight(1f), textAlign = TextAlign.End, style = style)
                        Text(stringResource(R.string.backup_file), Modifier.weight(1f), textAlign = TextAlign.End, style = style)
                    }
                    HorizontalDivider()
                }
                CountsRow(R.string.backup_products, phone.products.size, backup.products.size, stacked)
                CountsRow(R.string.backup_batches, phone.activeBatches, backup.activeBatches, stacked)
                CountsRow(R.string.backup_areas, phone.customAreas, backup.customAreas, stacked)
                CountsRow(R.string.backup_history, phone.history, backup.history, stacked)
                CountsRow(R.string.backup_photos, phone.photos, backup.photos, stacked)
                CountsRow(R.string.backup_changes, phone.changes, backup.changes, stacked)
                if (phone.products.isNotEmpty() || backup.products.isNotEmpty()) {
                    TextButton(onProducts, Modifier.backupAction("backup_products")) { Text(stringResource(R.string.backup_view_products)) }
                }
            }
        }
    }
}

@Composable
private fun CountsRow(@StringRes title: Int, current: Int, incoming: Int, stacked: Boolean) {
    val name = stringResource(title)
    val format = numberFormat()
    val phone = format(current)
    val backup = format(incoming)
    val description = stringResource(R.string.backup_compare, name, phone, backup)
    val row = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }
    val type = MaterialTheme.typography
    val accent = MaterialTheme.colorScheme.primary
    if (stacked) {
        Column(row) {
            Text(name, style = type.titleSmall)
            Text(stringResource(R.string.backup_phone_count, phone), style = type.bodyMedium)
            Text(stringResource(R.string.backup_file_count, backup), style = type.bodyMedium, color = accent)
        }
    } else {
        Row(row, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1.5f), style = type.bodyMedium)
            Text(phone, Modifier.weight(1f), textAlign = TextAlign.End, style = type.bodyMedium)
            Text(backup, Modifier.weight(1f), textAlign = TextAlign.End, style = type.titleSmall, color = accent)
        }
    }
}

/** Counts alone cannot distinguish two inventories with the same number of products. */
@Composable
private fun ReviewProducts(review: BackupReview, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var source by rememberSaveable { mutableIntStateOf(R.string.backup_file) }
    val products = (if (source == R.string.backup_file) review.backup else review.phone).products
    SubScreen(stringResource(R.string.backup_products), onBack, snackbar = null, tag = "backup_product_list") { padding ->
        Column(Modifier.padding(padding)) {
            SegmentedChoices(
                options = listOf(R.string.backup_this_phone, R.string.backup_file),
                selected = source,
                optionLabel = { stringResource(it) },
                optionTag = { if (it == R.string.backup_file) "products_backup" else "products_phone" },
                onSelect = { source = it },
                tag = "backup_product_source",
                modifier = Modifier.padding(16.dp),
            )
            key(source) {
                CenteredLazyColumn(PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    if (products.isEmpty()) item { Text(stringResource(R.string.backup_no_products)) }
                    items(products) { product ->
                        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                            Text(product.name, style = MaterialTheme.typography.titleMedium)
                            Text(quantityText(product.quantity, product.unit), style = MaterialTheme.typography.bodyMedium)
                            HorizontalDivider(Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupProgress(work: BackupWork, count: PhotoCount?, onCancel: () -> Unit) {
    val text = when (work) {
        BackupWork.SAVE -> R.string.backup_saving
        BackupWork.CHECK -> R.string.backup_checking
        BackupWork.RESTORE -> R.string.backup_restoring
    }
    Row(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (count == null) BrandSpinner()
        Text(stringResource(text))
    }
    if (count != null) {
        val format = numberFormat()
        LinearProgressIndicator(progress = { count.completed.toFloat() / count.total }, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.backup_photo_progress, format(count.completed), format(count.total)))
    }
    if (work != BackupWork.RESTORE) {
        TextButton(onCancel, Modifier.backupAction("backup_cancel")) { Text(stringResource(R.string.action_cancel)) }
    }
}

@Composable
private fun BackupStatus(message: BackupMessage, reviewing: Boolean) {
    val text = when (message) {
        BackupMessage.SAVED -> if (reviewing) R.string.backup_safety_saved else R.string.backup_saved
        BackupMessage.RESTORED -> R.string.backup_restored
        BackupMessage.PICKER_UNAVAILABLE -> R.string.backup_no_picker
        BackupMessage.SAVE_FAILED -> R.string.backup_save_failed
        BackupMessage.SAVE_CANCELLED -> R.string.backup_save_cancelled
        BackupMessage.CHECK_FAILED -> R.string.backup_invalid
        BackupMessage.TOO_LARGE -> R.string.backup_too_large
        BackupMessage.UNSUPPORTED -> R.string.backup_unsupported
        BackupMessage.CHANGED -> R.string.backup_changed
        BackupMessage.RESTORE_FAILED -> R.string.backup_restore_failed
    }
    val success = message == BackupMessage.SAVED || message == BackupMessage.RESTORED
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().testTag("backup_result").semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.large,
        color = if (success) colors.primaryContainer else colors.errorContainer,
        contentColor = if (success) colors.onPrimaryContainer else colors.onErrorContainer,
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(if (success) R.drawable.ic_check_circle else R.drawable.ic_alert), contentDescription = null)
            Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
