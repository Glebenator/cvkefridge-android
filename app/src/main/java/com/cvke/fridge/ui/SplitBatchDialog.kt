// Select a quantity to open or move and show how much will stay in the batch.
package com.cvke.fridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.BatchForm
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.NoticeMessage
import com.cvke.fridge.inventory.QuantityText
import com.cvke.fridge.inventory.TypedQuantity
import kotlinx.serialization.Serializable

@Serializable
internal data class SplitSource(
    val batchId: String,
    val productId: String,
    val unit: MeasureUnit?,
    val kind: StorageKind,
    val fields: BatchForm,
    val expiryDate: String?,
) {
    companion object {
        fun of(line: BatchLine, product: Product) = SplitSource(
            line.id, product.id, product.unit, line.area.kind, BatchForm.of(line.source, '.'), line.expiry?.date?.text,
        )
    }
}

@Composable
internal fun SplitBatchDialog(
    viewModel: FridgeViewModel,
    product: Product,
    request: SplitSource,
    line: BatchLine?,
    onDismiss: () -> Unit,
) {
    val (token, saving, failed) = rememberFormSubmission(viewModel, onDismiss)
    val current = remember(line, product) { line?.let { SplitSource.of(it, product) } }
    if (line == null || current != request || failed?.message == NoticeMessage.StockChanged || !line.canSplit) {
        if (!saving) {
            AlertDialog(
                onDismissRequest = onDismiss,
                modifier = Modifier.testTag("split_changed"),
                text = { Text(stringResource(R.string.notice_stock_changed)) },
                confirmButton = {
                    TextButton(onDismiss, Modifier.testTag("split_close")) { Text(stringResource(R.string.action_close)) }
                },
            )
        }
        return
    }
    val source = line.source
    val options = remember(line) { line.splitOptions() }
    var text by rememberSaveable(line.id) { mutableStateOf("") }
    var choice by rememberSaveable(line.id) { mutableStateOf(options.singleOrNull()?.key) }
    var checked by rememberSaveable(line.id) { mutableStateOf(false) }
    val selected = options.firstOrNull { it.key == choice }
    val available = quantityText(source.quantity, product.unit)
    val typed = QuantityText.parse(text)
    val amount = (typed as? TypedQuantity.Value)?.thousandths?.takeIf { it < source.quantity }
    val error = when {
        typed is TypedQuantity.Error && checked -> stringResource(typed.message())
        typed is TypedQuantity.Value && amount == null -> stringResource(R.string.split_smaller, available)
        else -> null
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        modifier = Modifier.testTag("split_dialog"),
        title = { Text(stringResource(R.string.split_batch)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.split_available, available, product.name, line.areaName))
                QuantityField(
                    value = text,
                    onChange = { text = it },
                    unit = product.unit?.let { stringResource(unitName(it)) },
                    errorText = error,
                    enabled = !saving,
                )
                if (amount != null) {
                    Text(
                        stringResource(R.string.split_remainder, quantityText(source.quantity - amount, product.unit)),
                        Modifier.testTag("split_remainder"),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                RadioOptionList(
                    options = options,
                    selected = selected,
                    optionLabel = { option ->
                        val area = option.moveTo
                        when {
                            area == null -> stringResource(R.string.action_opened_today)
                            line.area.kind != StorageKind.FREEZER && area.kind == StorageKind.FREEZER ->
                                stringResource(R.string.split_freeze, area.name)
                            else -> stringResource(R.string.split_move, area.name)
                        }
                    },
                    optionTag = { "split_${it.key}" },
                    onSelect = { choice = it.key },
                    enabled = !saving,
                )
                if (checked && selected == null) {
                    Text(
                        stringResource(R.string.split_select_action),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("split_error_action"),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (line.area.kind == StorageKind.FREEZER && selected?.moveTo?.kind?.let { it != StorageKind.FREEZER } == true) {
                    Text(stringResource(R.string.split_thaw), style = MaterialTheme.typography.bodyMedium)
                }
                if (failed != null) SaveFailedNote(failed.message)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val quantity = (QuantityText.parse(text) as? TypedQuantity.Value)?.thousandths
                    val action = options.firstOrNull { it.key == choice }
                    if (quantity != null && quantity < source.quantity && action != null) {
                        viewModel.perform(InventoryAction.SplitBatch(source, quantity, action.moveTo), token)
                    } else {
                        checked = true
                    }
                },
                modifier = Modifier.testTag("split_confirm"),
                enabled = !saving,
            ) { Text(stringResource(R.string.split_confirm)) }
        },
        dismissButton = {
            TextButton(onDismiss, Modifier.testTag("split_cancel"), enabled = !saving) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
