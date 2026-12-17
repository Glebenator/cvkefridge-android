package com.cvke.fridge.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.photo.ProductPhoto
import kotlinx.coroutines.launch

/** What the person can do with a food from its row. */
enum class CardAction {
    /** Records all of the oldest batch as used or as thrown away. It is the action of a swipe. */
    USE_OLDEST,
    THROW_AWAY_OLDEST,

    /** Opens the dialog for a quantity. */
    USE,
    THROW_AWAY,

    /** Deletes the batches of the row, for a mistake. */
    DELETE,
}

/**
 * One food on My Fridge, as a flat full-bleed Material list item directly on `surface`: the product photo or neutral
 * category icon, its name (up to 2 lines), its quantity and days left in the freshness colour, quiet metadata
 * (storage area when viewing "All", category, and multi-date count), and optional note. A tap opens the food screen;
 * edge-to-edge swipe records the oldest batch as used or thrown away with undo.
 */
@Composable
fun FoodCard(
    row: FoodRow,
    photo: ProductPhoto?,
    onOpen: () -> Unit,
    onAction: (CardAction) -> Unit,
    modifier: Modifier = Modifier,
    showArea: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val positionalThreshold = SwipeToDismissBoxDefaults.positionalThreshold
    // The swipe state is not saved. After a swipe, the row goes back to its position immediately.
    val swipe = remember(density) {
        SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, positionalThreshold)
    }
    val dismissDirection by remember(swipe) { derivedStateOf { swipe.dismissDirection } }
    val currentOnAction by rememberUpdatedState(onAction)
    val usedLabel = stringResource(R.string.action_used)
    val thrownAwayLabel = stringResource(R.string.action_thrown_away)
    SwipeToDismissBox(
        state = swipe,
        backgroundContent = {
            when (dismissDirection) {
                SwipeToDismissBoxValue.StartToEnd ->
                    SwipeBackground(R.drawable.ic_check, usedLabel, scheme.primaryContainer, scheme.onPrimaryContainer, Alignment.CenterStart)
                SwipeToDismissBoxValue.EndToStart ->
                    SwipeBackground(R.drawable.ic_trash, thrownAwayLabel, scheme.tertiaryContainer, scheme.onTertiaryContainer, Alignment.CenterEnd)
                SwipeToDismissBoxValue.Settled -> {}
            }
        },
        modifier = modifier,
        onDismiss = remember(swipe, scope) {
            { direction ->
                when (direction) {
                    SwipeToDismissBoxValue.StartToEnd -> currentOnAction(CardAction.USE_OLDEST)
                    SwipeToDismissBoxValue.EndToStart -> currentOnAction(CardAction.THROW_AWAY_OLDEST)
                    SwipeToDismissBoxValue.Settled -> {}
                }
                // The row comes back. It leaves the list when the new inventory has no batch for it.
                scope.launch { swipe.snapTo(SwipeToDismissBoxValue.Settled) }
            }
        },
    ) {
        val status = freshnessColor(row.freshness)
        val separator = stringResource(R.string.meta_separator)
        val quantity = quantityText(row.quantity, row.unit)
        val expiry = expiryText(row.daysLeft, row.goodUntil)
        val urgent = row.freshness == Freshness.EXPIRED || row.freshness == Freshness.EXPIRING
        val meta = listOfNotNull(
            if (showArea) row.areaName else null,
            stringResource(row.category.label()),
            if (row.dateCount > 1) {
                val words = if (row.openedDateCounted) R.plurals.date_count else R.plurals.expiry_date_count
                pluralStringResource(words, row.dateCount, row.dateCount)
            } else {
                null
            },
        ).joinToString(" $separator ")

        // The list item is one item for screen readers. The tap, the actions, and the tag are on it.
        ListItem(
            modifier = Modifier
                .clickable(onClick = onOpen)
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(usedLabel) {
                            onAction(CardAction.USE)
                            true
                        },
                        CustomAccessibilityAction(thrownAwayLabel) {
                            onAction(CardAction.THROW_AWAY)
                            true
                        },
                    )
                }
                .testTag("food_${row.key}"),
            headlineContent = {
                Text(
                    row.name,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Column {
                    Text(
                        // "600 g • Expires in 3d": the quantity, a separator, and the days left in the freshness colour.
                        buildAnnotatedString {
                            append("$quantity $separator ")
                            withStyle(SpanStyle(color = status, fontWeight = if (urgent) FontWeight.Medium else FontWeight.Normal)) {
                                append(expiry)
                            }
                        },
                    )
                    Text(
                        meta,
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // The note of the product, on one line. The screen of the food shows all of it.
                    row.note?.let { note ->
                        Text(
                            note.lines().joinToString(" "),
                            Modifier.testTag("food_note_${row.key}"),
                            fontStyle = FontStyle.Italic,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            leadingContent = { ProductTile(photo, row.category, scheme.surfaceContainerHigh, scheme.onSurfaceVariant) },
            trailingContent = { CardMenu(row, onAction) },
            colors = ListItemDefaults.colors(containerColor = scheme.surface),
        )
    }
}

/** What shows behind a row while the person swipes it: the action in words, with its icon, at the side that opens. */
@Composable
private fun SwipeBackground(@DrawableRes icon: Int, label: String, container: Color, content: Color, alignment: Alignment) {
    Box(
        Modifier.fillMaxSize().background(container, RectangleShape).padding(horizontal = 20.dp),
        contentAlignment = alignment,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), contentDescription = null, tint = content)
            Text(label, color = content, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * The menu of a row: "Used" and "Thrown away" open the dialog for a quantity (with one item left, they record it with
 * no dialog), and "Delete" is below a line.
 */
@Composable
private fun CardMenu(row: FoodRow, onAction: (CardAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // Create the menu and its scroll state on the first tap.
    var mounted by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = {
                mounted = true
                open = true
            },
            Modifier.testTag("food_menu_${row.key}"),
        ) {
            Icon(painterResource(R.drawable.ic_more), contentDescription = stringResource(R.string.food_more_actions, row.name))
        }
        if (mounted) {
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                TakeMenuItems(
                    onUsed = {
                        open = false
                        onAction(CardAction.USE)
                    },
                    onThrownAway = {
                        open = false
                        onAction(CardAction.THROW_AWAY)
                    },
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_delete)) },
                    onClick = {
                        open = false
                        onAction(CardAction.DELETE)
                    },
                    modifier = Modifier.testTag("menu_delete"),
                )
            }
        }
    }
}

/** The two menu items that record a quantity as used or as thrown away. Each has its icon. */
@Composable
fun TakeMenuItems(onUsed: () -> Unit, onThrownAway: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.action_used_quantity)) },
        onClick = onUsed,
        modifier = Modifier.testTag("menu_used"),
        leadingIcon = { Icon(painterResource(R.drawable.ic_check), contentDescription = null) },
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.action_thrown_away_quantity)) },
        onClick = onThrownAway,
        modifier = Modifier.testTag("menu_thrown_away"),
        leadingIcon = { Icon(painterResource(R.drawable.ic_trash), contentDescription = null) },
    )
}

/** The outcome that a [CardAction] records, or null for [CardAction.DELETE]. */
fun CardAction.outcome(): Outcome? = when (this) {
    CardAction.USE_OLDEST, CardAction.USE -> Outcome.USED
    CardAction.THROW_AWAY_OLDEST, CardAction.THROW_AWAY -> Outcome.THROWN_AWAY
    CardAction.DELETE -> null
}
