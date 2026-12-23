// Describe the food, actions and stock behind a sharing choice.
package com.cvke.fridge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.household.Replaced
import com.cvke.fridge.household.StockAction
import com.cvke.fridge.household.StockResult
import com.cvke.fridge.household.StockSide
import java.time.Instant
import java.time.ZoneId

private const val PREVIEW_ROWS = 2

@Composable
internal fun StockResult.description(): String = when (replaced) {
    Replaced.ONCE -> stringResource(R.string.review_kept_once, food)
    Replaced.HERE -> stringResource(R.string.review_replaced_here, food)
    Replaced.THERE -> stringResource(R.string.review_replaced_there, food)
    Replaced.BOTH -> stringResource(R.string.review_replaced_both, food)
    Replaced.BARCODE -> stringResource(
        if (keptHere) R.string.review_code_kept_here else R.string.review_code_kept_there,
        food, previous.orEmpty(),
    )
} + if (includesOther) "\n" + stringResource(R.string.review_includes_other) else ""

@Composable
internal fun ResolvedStock(changes: List<StockResult>) {
    var all by remember(changes) { mutableStateOf(false) }
    Text(stringResource(R.string.review_saved), Modifier.testTag("review_saved"))
    if (all) {
        AlertDialog(
            onDismissRequest = { all = false },
            title = { Text(stringResource(R.string.review_changes)) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(changes) { Text(it.description()) }
                }
            },
            confirmButton = { TextButton({ all = false }) { Text(stringResource(R.string.action_close)) } },
        )
    }
    for (change in changes.take(PREVIEW_ROWS)) Text(change.description())
    if (changes.size > PREVIEW_ROWS) {
        TextButton({ all = true }) { Text(stringResource(R.string.review_details)) }
    }
}

@Composable
internal fun StockDescription(side: StockSide, metadata: Boolean, foods: FoodTable?, other: StockSide? = null) {
    for (action in side.actions.takeLast(PREVIEW_ROWS)) ActionDescription(action, side.product?.unit, false)
    More(side.actions.size)
    if (metadata) FoodDescription(side, foods, other)
    if (side.product == null) {
        Text(stringResource(R.string.review_absent))
    } else if (side.batches.isEmpty()) {
        Text(stringResource(R.string.review_no_stock))
    } else {
        for (batch in side.batches.take(PREVIEW_ROWS)) BatchDescription(batch, side)
        More(side.batches.size)
    }
}

@Composable
private fun More(size: Int) {
    if (size > PREVIEW_ROWS) {
        Text(stringResource(R.string.review_more_count, numberFormat()(size - PREVIEW_ROWS)))
    }
}

@Composable
private fun FoodDescription(side: StockSide, foods: FoodTable?, other: StockSide? = null, showNote: Boolean = true) {
    val food = side.product ?: return
    val compare = other?.product
    val label = MaterialTheme.typography.bodyMedium
    if (compare == null || compare.name != food.name) Text(food.name, style = MaterialTheme.typography.titleSmall)
    if (compare == null || compare.category != food.category || compare.unit != food.unit) {
        Text(stringResource(R.string.review_metadata, stringResource(food.category.label()), stringResource(unitName(food.unit))), style = label)
    }
    if (compare?.foodId != food.foodId) {
        val type = food.foodId?.let { foods?.food(it) }
        val name = type?.let { listOfNotNull(it.name, it.subtitle).joinToString(" · ") }
        Text(name ?: stringResource(R.string.review_no_type), style = label)
    }
    if (compare?.barcode != food.barcode) {
        val code = food.barcode
        Text(if (code == null) stringResource(R.string.review_no_barcode) else stringResource(R.string.review_barcode, code), style = label)
    }
    if (other != null && compare?.storageText != food.storageText) {
        Text(food.storageText?.take(512) ?: stringResource(R.string.review_no_storage), maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    if (!showNote || compare?.note == food.note) return
    val note = food.note
    Text(
        if (note == null) stringResource(R.string.review_no_note) else stringResource(R.string.review_note, note.take(512)),
        style = label,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ActionDescription(action: StockAction, unit: MeasureUnit?, full: Boolean) {
    val text = when (val body = action.body) {
        is ChangeBody.BatchOpened -> stringResource(R.string.batch_opened_date, dateText(body.date))
        is ChangeBody.BatchFrozen -> stringResource(R.string.batch_frozen_date, dateText(body.date))
        is ChangeBody.BatchThawed -> stringResource(R.string.batch_thawed_date, dateText(body.date))
        is ChangeBody.BatchUsed -> stringResource(R.string.review_used, quantityText(body.quantity, unit), dateText(body.date))
        is ChangeBody.BatchThrownAway -> stringResource(R.string.review_discarded, quantityText(body.quantity, unit), dateText(body.date))
        is ChangeBody.BatchAdded -> stringResource(
            if (action.split) R.string.review_split else R.string.review_added,
            quantityText(body.batch.quantity, unit),
        )
        is ChangeBody.BatchEdited -> stringResource(R.string.review_edited)
        is ChangeBody.BatchDeleted -> stringResource(R.string.review_removed)
        is ChangeBody.ProductSaved -> stringResource(R.string.review_changed_food, body.product.name)
        is ChangeBody.ProductDeleted -> if (full || action.undo) stringResource(R.string.review_absent) else return
        else -> return
    }
    val style = MaterialTheme.typography.bodyMedium
    Text(if (action.undo) stringResource(R.string.review_undo, text) else text, style = style)
    if (full && action.at != null) {
        val time = Instant.ofEpochMilli(action.at).atZone(ZoneId.systemDefault())
        Text(stringResource(R.string.review_at, dateText(time.toLocalDate()), timeText(time.toLocalTime())), style = style)
    }
}

@Composable
private fun BatchDescription(batch: Batch, side: StockSide, full: Boolean = false) {
    val area = side.areas[batch.storageAreaId] ?: return
    Text(stringResource(R.string.review_batch, quantityText(batch.quantity, side.product?.unit), area))
    val dates = listOfNotNull(
        if (full || side.actions.takeLast(PREVIEW_ROWS).any { it.body is ChangeBody.BatchEdited }) {
            stringResource(R.string.batch_date_added, dateText(batch.dateAdded))
        } else null,
        batch.expiry?.let { expiryDateLine(it) },
        batch.openedDate?.let { stringResource(R.string.batch_opened_date, dateText(it)) },
        batch.frozenDate?.let { stringResource(R.string.batch_frozen_date, dateText(it)) },
        batch.thawedDate?.let { stringResource(R.string.batch_thawed_date, dateText(it)) },
    )
    if (dates.isNotEmpty()) {
        Text(
            dates.joinToString(" " + stringResource(R.string.meta_separator) + " "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun StockDetails(side: StockSide, foods: FoodTable?, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val title = side.product?.name ?: stringResource(R.string.review_absent)
    SubScreen(title, onClose, null, "review_details") { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text(stringResource(R.string.review_changes), Modifier.semantics { heading() }) }
            items(side.actions) { ActionDescription(it, side.product?.unit, true) }
            item { Text(stringResource(R.string.review_stock), Modifier.semantics { heading() }) }
            if (side.batches.isEmpty()) item { Text(stringResource(R.string.review_no_stock)) }
            items(side.batches) { BatchDescription(it, side, full = true) }
            val food = side.product
            if (food != null) {
                item { FoodDescription(side, foods, showNote = false) }
                val note = food.note
                if (!note.isNullOrBlank()) {
                    item { Text(stringResource(R.string.food_note), Modifier.semantics { heading() }) }
                    items((note.length + 511) / 512) { index ->
                        Text(note.substring(index * 512, minOf(index * 512 + 512, note.length)))
                    }
                }
                val storage = food.storageText
                if (!storage.isNullOrBlank()) {
                    items((storage.length + 511) / 512) { index ->
                        Text(storage.substring(index * 512, minOf(index * 512 + 512, storage.length)))
                    }
                }
            }
        }
    }
}
