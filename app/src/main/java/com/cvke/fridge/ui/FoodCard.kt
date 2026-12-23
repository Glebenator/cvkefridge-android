// Show a food and its stock details in a list.
package com.cvke.fridge.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.photo.ProductPhoto
import kotlinx.coroutines.launch

enum class CardAction {
    SWIPE_USE,
    SWIPE_THROW_AWAY,

    USE,
    THROW_AWAY,

    DELETE,
}

@Composable
fun FoodCard(
    row: FoodRow,
    photo: ProductPhoto?,
    onOpen: () -> Unit,
    onAddAgain: () -> Unit,
    onAddDate: (String) -> Unit,
    onAction: (CardAction) -> Unit,
    modifier: Modifier = Modifier,
    showArea: Boolean = false,
    enabled: Boolean = true,
    isCurrent: () -> Boolean = { true },
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val swipe = key(isCurrent) { rememberSwipeToDismissBoxState() }
    val latestCheck by rememberUpdatedState(isCurrent)
    fun runIfCurrent(action: () -> Unit): Boolean {
        if (!enabled || !isCurrent()) return false
        action()
        return true
    }
    val open = { runIfCurrent(onOpen) }
    val addAgain = { runIfCurrent(onAddAgain) }
    val usedLabel = stringResource(R.string.action_used)
    val thrownAwayLabel = stringResource(R.string.action_thrown_away)
    val againLabel = stringResource(R.string.action_add_again)
    SwipeToDismissBox(
        state = swipe,
        gesturesEnabled = enabled,
        backgroundContent = {
            when (swipe.dismissDirection) {
                SwipeToDismissBoxValue.StartToEnd ->
                    SwipeBackground(R.drawable.ic_check, usedLabel, scheme.primaryContainer, scheme.onPrimaryContainer, Alignment.CenterStart)
                SwipeToDismissBoxValue.EndToStart ->
                    SwipeBackground(R.drawable.ic_trash, thrownAwayLabel, scheme.tertiaryContainer, scheme.onTertiaryContainer, Alignment.CenterEnd)
                SwipeToDismissBoxValue.Settled -> {}
            }
        },
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val validAtPress = latestCheck
                if (!validAtPress()) down.consume()
                val up = waitForUpOrCancellation(pass = PointerEventPass.Initial)
                if (up != null && !validAtPress()) up.consume()
            }
        },
        onDismiss = { direction ->
            runIfCurrent {
                when (direction) {
                    SwipeToDismissBoxValue.StartToEnd -> onAction(CardAction.SWIPE_USE)
                    SwipeToDismissBoxValue.EndToStart -> onAction(CardAction.SWIPE_THROW_AWAY)
                    SwipeToDismissBoxValue.Settled -> {}
                }
            }
            scope.launch { swipe.snapTo(SwipeToDismissBoxValue.Settled) }
        },
    ) {
        val status = freshnessColor(row.freshness, row.goodUntil)
        val separator = stringResource(R.string.meta_separator)
        val quantity = quantityText(row.quantity, row.unit)
        val expiry = expiryText(row.daysLeft, row.goodUntil, row.batches.first().batch.dateType)
        SurfaceCard(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .semantics {
                        onClick(action = open)
                        customActions = if (!enabled) emptyList() else listOf(
                            CustomAccessibilityAction(usedLabel) { runIfCurrent { onAction(CardAction.USE) } },
                            CustomAccessibilityAction(thrownAwayLabel) { runIfCurrent { onAction(CardAction.THROW_AWAY) } },
                            CustomAccessibilityAction(againLabel, addAgain),
                        )
                    }
                    .clickable(enabled = enabled) { open() }
                    .testTag("food_${row.key}")
                    .padding(start = 12.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val large = LocalDensity.current.fontScale > 1.35f
                ProductTile(photo, row.category, row.name, Modifier.padding(top = 2.dp), size = 48.dp)
                Column(Modifier.weight(1f)) {
                    val metadata = listOfNotNull(quantity, row.areaName.takeIf { showArea }, stringResource(row.category.label()))
                    val amount = metadata.joinToString(" $separator ")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.name, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                                fontWeight = FontWeight.SemiBold, overflow = TextOverflow.Ellipsis)
                            if (!large) Text(amount, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        }
                        IconButton(
                            onClick = { addAgain() },
                            modifier = Modifier.size(48.dp).semantics { onClick(action = addAgain) }.testTag("add_again_${row.key}"),
                            enabled = enabled,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_add),
                                contentDescription = stringResource(R.string.add_again_description, row.name),
                                tint = if (enabled) scheme.primary else LocalContentColor.current,
                            )
                        }
                        CardMenu(row, enabled, isCurrent) { action -> runIfCurrent { onAction(action) } }
                    }
                    if (large) Text(amount, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    if (row.undatedCount == 0) {
                        Text(expiry, color = status, style = MaterialTheme.typography.labelLarge)
                    } else {
                        MissingDates(row, expiry, status, enabled, isCurrent) { id -> runIfCurrent { onAddDate(id) } }
                    }
                    if (row.dateCount > 1) {
                        val words = if (row.openedDateCounted) R.plurals.date_count else R.plurals.expiry_date_count
                        Text(pluralStringResource(words, row.dateCount, row.dateCount))
                    }
                    row.note?.let { note ->
                        val singleLineNote = remember(note) { note.lines().joinToString(" ") }
                        Text(
                            singleLineNote,
                            Modifier.testTag("food_note_${row.key}"),
                            fontStyle = FontStyle.Italic,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MissingDates(
    row: FoodRow,
    expiry: String,
    status: Color,
    enabled: Boolean,
    isCurrent: () -> Boolean,
    onChoose: (String) -> Unit,
) {
    val missing = remember(row) { row.batches.subList(row.batches.size - row.undatedCount, row.batches.size) }
    var choosing by rememberSaveable(row.key) { mutableStateOf(false) }
    val description = stringResource(
        if (row.goodUntil == null) R.string.add_date_for else R.string.add_missing_date_for,
        row.name,
    )
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            expiry,
            Modifier.align(Alignment.CenterVertically).padding(end = 8.dp),
            color = status,
            style = MaterialTheme.typography.labelLarge,
        )
        TextButton(
            onClick = {
                if (isCurrent()) {
                    if (missing.size == 1) onChoose(missing.single().batch.id) else choosing = true
                }
            },
            enabled = enabled,
            contentPadding = PaddingValues(end = 12.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag("food_date_${row.key}"),
        ) {
            Text(
                stringResource(if (row.goodUntil == null) R.string.action_add_date else R.string.add_missing_date),
                Modifier.clearAndSetSemantics { contentDescription = description },
            )
        }
    }
    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            modifier = Modifier.testTag("choose_date_amount"),
            title = { Text(stringResource(R.string.choose_date_amount, row.name)) },
            text = {
                LazyColumn {
                    items(missing.size, key = { missing[it].batch.id }) { index ->
                        val batch = missing[index].batch
                        TextButton(
                            onClick = {
                                choosing = false
                                onChoose(batch.id)
                            },
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("date_for_${batch.id}"),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.date_amount, index + 1, quantityText(batch.quantity, row.unit), row.areaName))
                                Text(stringResource(R.string.batch_date_added, dateText(batch.dateAdded)))
                                batch.openedDate?.let { Text(stringResource(R.string.batch_opened_date, dateText(it))) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({ choosing = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun SwipeBackground(@DrawableRes icon: Int, label: String, container: Color, content: Color, alignment: Alignment) {
    Box(
        Modifier.fillMaxSize().background(container, MaterialTheme.shapes.large).padding(horizontal = 20.dp),
        contentAlignment = alignment,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), contentDescription = null, tint = content)
            Text(label, color = content, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun CardMenu(row: FoodRow, enabled: Boolean, isCurrent: () -> Boolean, onAction: (CardAction) -> Unit) {
    OverflowMenu("food_menu_${row.key}", stringResource(R.string.food_more_actions, row.name), enabled = enabled, isCurrent = isCurrent) {
        TakeMenuItems(onUsed = { onAction(CardAction.USE) }, onThrownAway = { onAction(CardAction.THROW_AWAY) })
        HorizontalDivider()
        MenuItem(stringResource(R.string.action_delete), "menu_delete") { onAction(CardAction.DELETE) }
    }
}

@Composable
internal fun MenuScope.TakeMenuItems(onUsed: () -> Unit, onThrownAway: () -> Unit) {
    MenuItem(stringResource(R.string.action_used), "menu_used", R.drawable.ic_check, onClick = onUsed)
    MenuItem(stringResource(R.string.action_thrown_away), "menu_thrown_away", R.drawable.ic_trash, onClick = onThrownAway)
}

fun CardAction.outcome(): Outcome? = when (this) {
    CardAction.SWIPE_USE, CardAction.USE -> Outcome.USED
    CardAction.SWIPE_THROW_AWAY, CardAction.THROW_AWAY -> Outcome.THROWN_AWAY
    CardAction.DELETE -> null
}
