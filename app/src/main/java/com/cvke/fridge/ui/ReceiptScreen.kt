// Review each receipt line and submit all selected purchases together.
package com.cvke.fridge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.inventory.AddReceipt
import com.cvke.fridge.inventory.ExpiryChoice
import com.cvke.fridge.inventory.QuantityText
import com.cvke.fridge.inventory.ReceiptCheck
import com.cvke.fridge.inventory.ReceiptLine
import com.cvke.fridge.inventory.TypedQuantity
import com.cvke.fridge.scan.ScanRead
import com.cvke.fridge.ui.theme.Size
import java.text.DecimalFormatSymbols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

@Composable
internal fun ReceiptScreen(
    viewModel: FridgeViewModel,
    session: ReceiptSession,
    snackbar: SnackbarHostState,
    readsWithoutCamera: Flow<ScanRead>,
    onManageAreas: () -> Unit,
    onScanDate: (String) -> Unit,
    onClose: () -> Unit,
    onAddByHand: () -> Unit,
    onSaved: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val current by session.review.collectAsStateWithLifecycle()
    val submission = rememberFormSubmission(viewModel, onSaved)
    val ready = state as? FridgeUiState.Ready
    val stock = ready?.stock
    if (ready == null || stock == null) {
        SubScreen(stringResource(R.string.receipt_scan), onClose, snackbar, "receipt_scan_screen", close = true) {
            NotReady(state, viewModel::load, it)
        }
        return
    }
    val locale = LocalConfiguration.current.locales[0]
    val separator = remember(locale) { DecimalFormatSymbols.getInstance(locale).decimalSeparator }
    val review = current
    if (review == null) {
        ReceiptCapture(
            ready, session.openAreaId, separator, readsWithoutCamera,
            corrections = { viewModel.receiptNames.value },
            onReview = { if (viewModel.receipt === session) session.update(null, it) },
            onClose = onClose,
            onAddByHand = onAddByHand,
        )
        return
    }

    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var dating by rememberSaveable { mutableStateOf<Int?>(null) }
    var discarding by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    fun active() = viewModel.receipt === session && session.review.value === review &&
        !viewModel.formWrite.value.blocksSave(submission.token)
    fun back() {
        if (!active()) return
        if (editing != null) editing = null else discarding = true
    }
    BackHandler(onBack = ::back)
    val index = editing
    if (index != null) {
        key(index) {
            ReceiptItemEditor(
                viewModel, ready, review.lines.getOrNull(index), session.openAreaId,
                snackbar, onManageAreas, onScanDate, onClose = ::back,
                onApply = { form, separate, rememberName ->
                    if (active() && editing == index) {
                        session.update(review, review.edit(index, form, separate, rememberName))
                        editing = null
                        list.requestScrollToItem(index + 1)
                    }
                },
            )
        }
        return
    }

    dating?.let { row ->
        DateDialog(null, onConfirm = { date ->
            if (active() && dating == row && row in review.lines.indices) session.update(review, review.date(row, date))
            dating = null
        }, onDismiss = { dating = null })
    }
    if (discarding) {
        AlertDialog(
            onDismissRequest = { discarding = false },
            title = { Text(stringResource(R.string.receipt_cancel_title)) },
            text = { Text(stringResource(R.string.receipt_cancel_body)) },
            confirmButton = {
                TextButton({ if (active()) onClose() }, Modifier.testTag("receipt_discard")) {
                    Text(stringResource(R.string.receipt_discard))
                }
            },
            dismissButton = {
                TextButton({ discarding = false }, Modifier.testTag("receipt_keep")) {
                    Text(stringResource(R.string.receipt_keep))
                }
            },
        )
    }

    val count = review.selectedCount
    val enabled = !submission.saving && !discarding && dating == null
    LaunchedEffect(submission.failed) {
        if (submission.failed != null) list.scrollToItem(0)
    }
    SubScreen(stringResource(R.string.receipt_review), ::back, snackbar, "receipt_review", close = true, bottomBar = {
        FormButtons {
            Button(
                onClick = {
                    if (active() && !discarding && editing == null && dating == null && count > 0 && viewModel.state.value === ready) {
                        viewModel.perform(AddReceipt(review, stock.products, ready.inventory.storageAreas, ready.today), submission.token)
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("receipt_save"),
                enabled = enabled && count > 0,
            ) {
                Text(pluralStringResource(R.plurals.receipt_save, count, count))
            }
        }
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = list,
                modifier = Modifier.widthIn(max = Size.contentMax).fillMaxWidth().testTag("receipt_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        submission.failed?.let { SaveFailedNote(it.message) }
                        val size = review.lines.size
                        val undated by produceState(0, review, ready) {
                            value = withContext(Dispatchers.Default) {
                                review.lines.count {
                                    ensureActive()
                                    it.selected && it.expiry(ready) == null
                                }
                            }
                        }
                        val instructions = pluralStringResource(R.plurals.receipt_instructions, size, size)
                        val hint = if (undated == 0) instructions else stringResource(
                            R.string.receipt_summary, instructions, pluralStringResource(R.plurals.receipt_no_dates, undated, undated),
                        )
                        Text(hint, Modifier.testTag("receipt_summary"), style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(
                            onClick = { if (active()) editing = review.lines.size },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("receipt_add"),
                            enabled = enabled,
                        ) { ButtonLabel(R.drawable.ic_add, stringResource(R.string.receipt_add)) }
                    }
                }
                itemsIndexed(review.lines) { at, line ->
                    ReceiptRow(
                        ready, line, at, enabled,
                        onSelect = { if (active()) session.update(review, review.select(at, it)) },
                        onEdit = { if (active()) editing = at },
                        onDate = { if (active()) dating = at },
                    )
                }
            }
        }
    }
}

private fun ReceiptLine.expiry(ready: FridgeUiState.Ready) = ExpiryChoice.expiry(
    form.expiry, form.estimate(ready.inventory.storageAreas, ready.foods, ready.today), form.dateType,
)

@Composable
private fun ReceiptRow(
    ready: FridgeUiState.Ready,
    line: ReceiptLine,
    index: Int,
    enabled: Boolean,
    onSelect: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDate: () -> Unit,
) {
    val form = line.form
    val area = ready.content.areas.firstOrNull { it.id == form.storageAreaId }
    val amount = (QuantityText.parse(form.quantity) as? TypedQuantity.Value)?.thousandths
    val expiry = line.expiry(ready)
    val scheme = MaterialTheme.colorScheme
    val name = line.separateName ?: form.name
    val edit = stringResource(R.string.receipt_edit_label, index + 1, name)
    Surface(shape = MaterialTheme.shapes.large, color = if (line.selected) scheme.surfaceContainer else scheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (!line.needsEdit) {
                val include = stringResource(R.string.receipt_include, index + 1, name)
                Checkbox(
                    checked = line.selected, onCheckedChange = onSelect, enabled = enabled,
                    modifier = Modifier.testTag("receipt_select_$index").semantics { contentDescription = include },
                )
            }
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).testTag("receipt_edit_$index")
                    .clickable(enabled, onClickLabel = edit, role = Role.Button, onClick = onEdit)
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    if (line.suggested) {
                        Text(stringResource(R.string.receipt_suggestion, line.scannedName.orEmpty()), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (area != null) {
                        Text(
                            if (amount == null) area.name else stringResource(R.string.receipt_quantity_area, quantityText(amount, form.unit), area.name),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (expiry != null) {
                        Text(expiryDateLine(expiry), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    } else {
                        val dateLabel = stringResource(R.string.receipt_date_for, name)
                        TextButton(
                            onDate, Modifier.heightIn(min = 48.dp).testTag("receipt_date_$index")
                                .semantics { contentDescription = dateLabel },
                            enabled = enabled, contentPadding = PaddingValues(end = 12.dp),
                        ) { Text(stringResource(R.string.action_add_date)) }
                    }
                    val note = when {
                        area == null -> R.string.error_storage_area
                        line.check == ReceiptCheck.DUPLICATE -> R.string.receipt_duplicate
                        amount == null -> R.string.receipt_set_amount
                        line.separateName != null -> R.string.receipt_separate
                        line.selected -> null
                        line.check == ReceiptCheck.NAME -> R.string.receipt_check_name
                        else -> null
                    }
                    if (note != null) Text(stringResource(note), style = MaterialTheme.typography.bodyMedium, color = scheme.primary)
                }
                Icon(painterResource(R.drawable.ic_edit), null, tint = scheme.primary)
            }
        }
    }
}
