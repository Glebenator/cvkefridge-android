package com.cvke.fridge.ui

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.cvke.fridge.R
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.history.DayName
import com.cvke.fridge.history.HistoryContent
import com.cvke.fridge.history.HistoryLine
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.LaterExpiry
import com.cvke.fridge.inventory.StorageAdvices
import com.cvke.fridge.inventory.TakeRequest
import com.cvke.fridge.inventory.withoutDialog
import com.cvke.fridge.photo.ProductPhoto
import com.cvke.fridge.ui.theme.BrandSpinner
import com.cvke.fridge.ui.theme.CvkeFridgeTheme
import com.cvke.fridge.ui.theme.IconTile
import com.cvke.fridge.ui.theme.Size

/**
 * The screen of one food: the product, and its batches in the use-first order. Each batch shows its quantity, its
 * days left in the colour of its freshness, its good-until date with its source, its storage area, its date added, and
 * its opened date. The days left of a card on My Fridge are short, so the full date is here
 * (`docs/research/competitor-apps.md` in the cvkefridge repository, section 8.2).
 *
 * A batch that is not opened has "Opened today", which records the opened date with one tap (ADR 0013). A batch that
 * is expiring or expired has "Still good?" only when rule 9 of the shared specification gives the later-date offer
 * (ADR 0014). If not, the card says why in one line. Below the batches, the before-date tips of the expiring batches
 * show with the names of their sources (ADR 0015).
 *
 * A food with no active batch, for example after the person used all of it, says so and has "Add again". "Add again"
 * and "Add a batch" open the add form with the storage area of the newest batch and the usual quantity.
 *
 * "Used" and "Thrown away" are two buttons with space between them, below the product. They take from the oldest
 * batch first. The menu of a batch has the same two actions for that batch, "Edit", and "Delete batch". "Delete food"
 * is only in the menu of the top app bar, because a delete is for a mistake. The person can undo each of these
 * actions from the snackbar. With only one item left, "Used" and "Thrown away" record it with no dialog for a
 * quantity.
 *
 * Below the batches, the history of the food shows what was used and what was thrown away, the newest first, with the
 * totals. It shows the first entries, and "Show all" shows the others.
 *
 * Below the product, the note of the product, or "Add a note" (see [FoodNote]).
 *
 * The product can have a photo. "Take a photo" opens the camera app, and "Choose a photo" opens the photo picker of
 * Android (see [rememberPhotoSources]). The photo is at the top of the screen, with "Change photo" and "Remove photo".
 * "Change photo" has the same two sources. The person can undo a remove. The photo is decorative, because the name of
 * the food is below it.
 *
 * When the product is not in the inventory, for example after a delete, the screen closes.
 *
 * @param photo The photo of the product, or null.
 * @param addingPhoto True while the app makes the photo from the picture that the person selected.
 * @param pickPhoto Opens the photo picker.
 * @param takePhoto Opens the camera app.
 * @param newCapture Makes the address of a new file for a picture of the camera app.
 */
@Composable
fun FoodDetailScreen(
    screen: Screen.Food,
    state: FridgeUiState,
    photo: ProductPhoto?,
    addingPhoto: Boolean,
    pickPhoto: ActivityResultContract<Unit, Uri?>,
    takePhoto: ActivityResultContract<Uri, Boolean>,
    newCapture: suspend () -> Uri,
    onPhotoPicked: (Uri) -> Unit,
    onRemovePhoto: () -> Unit,
    snackbar: SnackbarHostState,
    onEditProduct: () -> Unit,
    onEditBatch: (batchId: String) -> Unit,
    onAddBatch: () -> Unit,
    onPerform: (InventoryAction) -> Unit,
    onTryAgain: () -> Unit,
    onBack: () -> Unit,
) {
    val ready = state as? FridgeUiState.Ready
    val detail = remember(ready?.inventory, ready?.today, ready?.foods, ready?.tips, screen.productId) {
        ready?.let { FoodDetail.of(it.inventory, screen.productId, it.today, it.foods, it.tips) }
    }
    if (ready != null && detail == null) LaunchedEffect(Unit) { onBack() }
    val storageAdvice = remember(detail?.product, ready?.foods) {
        detail?.product?.let { product -> StorageAdvices.of(product.storageText, product.foodId?.let { ready?.foods?.food(it) }) }
    }

    // The history of the product, the newest first. The history of the app is calculated off the main thread.
    val history = remember(ready?.history, screen.productId) {
        ready?.history?.lines?.filter { it.productId == screen.productId }.orEmpty()
    }
    val today = ready?.today
    var allHistory by rememberSaveable { mutableStateOf(false) }

    // The picker and the camera app give their result also after Android stopped the app while they were open.
    val sources = rememberPhotoSources(pickPhoto, takePhoto, newCapture, onPhotoPicked)

    var taking by rememberSaveable(stateSaver = TakeRequestSaver) { mutableStateOf(null) }
    taking?.let { request -> if (ready != null) TakeDialog(request, ready.inventory, ready.foods, onPerform, onDismiss = { taking = null }) }
    // With one item left, there is no quantity to choose, so the dialog does not open.
    fun take(request: TakeRequest) {
        val action = ready?.let { request.withoutDialog(it.inventory, it.foods) }
        if (action != null) onPerform(action) else taking = request
    }

    SubScreen(
        title = stringResource(R.string.food_title),
        onBack = onBack,
        snackbar = snackbar,
        tag = "food_screen",
        actions = {
            if (detail != null) {
                IconButton(onEditProduct, Modifier.testTag("edit_food")) {
                    Icon(painterResource(R.drawable.ic_edit), contentDescription = stringResource(R.string.edit_food))
                }
                FoodMenu(onDelete = { onPerform(InventoryAction.DeleteProduct(screen.productId)) })
            }
        },
    ) { padding ->
        if (detail == null) {
            NotReady(state, onTryAgain, padding)
            return@SubScreen
        }
        val allBatches = detail.batches.map { it.id }
        val hasExpired = detail.batches.any { it.freshness == Freshness.EXPIRED }
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = Size.contentMax).fillMaxSize().testTag("food_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val hasPhoto = photo != null || addingPhoto
                if (hasPhoto) item(key = "photo", contentType = "photo") { FoodPhoto(photo, addingPhoto, sources, onRemove = onRemovePhoto) }
                item(key = "product", contentType = "product") {
                    ProductHeader(detail, showIcon = !hasPhoto)
                }
                if (detail.batches.isNotEmpty()) {
                    item(key = "take", contentType = "take") {
                        TakeButtons(
                            onUsed = { take(TakeRequest(screen.productId, allBatches, Outcome.USED)) },
                            onThrownAway = { take(TakeRequest(screen.productId, allBatches, Outcome.THROWN_AWAY)) },
                            emphasizeThrownAway = detail.batches.first().freshness == Freshness.EXPIRED,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                if (!hasPhoto) {
                    item(key = "photo_actions", contentType = "photo_actions") { PhotoButtons(sources, muted = true) }
                }
                item(key = "note", contentType = "note") {
                    Column {
                        if (detail.product.note != null) EditorialDivider(Modifier.padding(top = 4.dp, bottom = 4.dp))
                        FoodNote(
                            productId = screen.productId,
                            note = detail.product.note,
                            onSave = { onPerform(InventoryAction.SaveProduct(detail.product.copy(note = it))) },
                        )
                    }
                }
                if (detail.batches.isEmpty()) {
                    // The core keeps a product when its batches end. "Add again" adds a batch to it.
                    item(key = "none", contentType = "none") {
                        EmptyState(stringResource(R.string.food_no_batches), "no_batches") {
                            Button(onAddBatch, Modifier.padding(top = 16.dp).testTag("add_again")) {
                                Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                Text(stringResource(R.string.action_add_again))
                            }
                        }
                    }
                } else {
                    item(key = "batches", contentType = "batches") {
                        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            EditorialDivider()
                            EditorialSectionHeader(
                                pluralStringResource(R.plurals.food_batches, detail.batches.size, detail.batches.size),
                                color = if (hasExpired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(detail.batches, key = { it.id }, contentType = { "batch" }) { batch ->
                        BatchCard(
                            batch = batch,
                            detail = detail,
                            // The first batch is the one that a use takes from.
                            useFirst = detail.batches.size > 1 && batch.id == detail.batches.first().id,
                            onEdit = { onEditBatch(batch.id) },
                            onTake = { take(TakeRequest(screen.productId, listOf(batch.id), it)) },
                            onDelete = { onPerform(InventoryAction.DeleteBatches(screen.productId, listOf(batch.id))) },
                            today = today,
                            onMoveExpiry = { onPerform(InventoryAction.MoveExpiry(batch.id, it)) },
                            onOpened = { onPerform(InventoryAction.OpenBatch(batch.id)) },
                            onFreeze = { onPerform(InventoryAction.FreezeBatch(batch.id, it)) },
                            onThaw = { onPerform(InventoryAction.ThawBatch(batch.id, it)) },
                            onChangeFrozenDate = { onPerform(InventoryAction.ChangeFrozenDate(batch.id, it)) },
                        )
                    }
                    item(key = "add", contentType = "add") {
                        OutlinedButton(onAddBatch, Modifier.padding(top = 4.dp).fillMaxWidth().testTag("add_batch")) {
                            Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            Text(stringResource(R.string.food_add_batch))
                        }
                    }
                }
                // The before-date tips are for the batches that are expiring now, so they come before the storage tips.
                if (detail.tips.isNotEmpty()) {
                    item(key = "before_date_tips", contentType = "before_date_tips") {
                        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            EditorialDivider()
                            BeforeDateTipsSection(detail.tips, detail.tipsAttribution)
                        }
                    }
                }
                // The storage tips are below the batches, so that "Used" and "Thrown away" stay near the top.
                storageAdvice?.let { advice ->
                    item(key = "storage_advice", contentType = "storage_advice") {
                        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            EditorialDivider()
                            StorageAdviceCard(advice, contained = false)
                        }
                    }
                }
                if (history.isNotEmpty()) {
                    item(key = "history", contentType = "history") {
                        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            EditorialDivider()
                            FoodHistoryHeader(history)
                        }
                    }
                    val shown = if (allHistory) history else history.take(FOOD_HISTORY_COUNT)
                    itemsIndexed(shown, key = { _, it -> "history_${it.changeId}" }, contentType = { _, _ -> "history_line" }) { index, line ->
                        Column {
                            if (index > 0) EditorialDivider()
                            FoodHistoryLine(line, today)
                        }
                    }
                    if (shown.size < history.size) {
                        item(key = "history_all", contentType = "history_all") {
                            TextButton(onClick = { allHistory = true }, Modifier.testTag("food_history_all")) {
                                Text(pluralStringResource(R.plurals.food_history_show_all, history.size, history.size))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The product: the neutral icon of its category, its name in full, and its category with the sum of its batches. A
 * product with a photo shows the photo above, in the place of the icon.
 */
@Composable
private fun ProductHeader(detail: FoodDetail, showIcon: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val product = detail.product
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("food_header"),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showIcon) IconTile(product.category.icon(), scheme.surfaceContainerHigh, scheme.onSurfaceVariant, size = 52.dp)
        ProductNames(detail)
    }
}

/**
 * The photo of the product, cropped to the width of the screen and not higher than 280 dp or 40% of the window, with
 * "Change photo" and "Remove photo". While the app makes a new photo, the screen says so, and screen readers hear it.
 */
@Composable
private fun FoodPhoto(photo: ProductPhoto?, adding: Boolean, sources: PhotoSources, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // On a phone on its side, the photo leaves space for the name and the batches.
            val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
            val height = min(min(maxWidth * 0.75f, 280.dp), windowHeight * 0.4f)
            Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
                if (photo != null) {
                    ProductPhotoImage(photo, MaterialTheme.shapes.large, scheme.surfaceContainerHigh, Modifier.fillMaxSize().testTag("food_photo"))
                } else {
                    Box(Modifier.fillMaxSize().background(scheme.surfaceContainerHigh, MaterialTheme.shapes.large))
                }
                if (adding) {
                    Surface(shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerHighest) {
                        Row(
                            Modifier
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                                .testTag("photo_adding"),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BrandSpinner()
                            Text(stringResource(R.string.photo_adding), color = scheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
        if (!adding) {
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChangePhotoButton(sources)
                PhotoButton(R.drawable.ic_image_remove, R.string.photo_remove, "photo_remove", onRemove)
            }
        }
    }
}

/** The name of the product in full, and its category with the sum of its batches. */
@Composable
private fun ProductNames(detail: FoodDetail) {
    val scheme = MaterialTheme.colorScheme
    val product = detail.product
    Column {
        Text(
            product.name,
            Modifier.semantics { heading() },
            color = scheme.onSurface,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        )
        val category = stringResource(product.category.label())
        Text(
            if (detail.batches.isEmpty()) {
                category
            } else {
                "$category ${stringResource(R.string.meta_separator)} ${quantityText(detail.total, product.unit)}"
            },
            color = scheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/**
 * The two ends of a batch as two distinct buttons directly below the product header: filled tonal "Used" and outlined
 * "Thrown away". They share the row evenly at normal text scales and stack at large font scales so labels never clip.
 */
@Composable
private fun TakeButtons(
    onUsed: () -> Unit,
    onThrownAway: () -> Unit,
    emphasizeThrownAway: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val stacked = LocalDensity.current.fontScale >= DETAIL_STACKED_FONT_SCALE
    val usedButton = @Composable { buttonModifier: Modifier ->
        FilledTonalButton(onUsed, buttonModifier.testTag("food_used")) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.action_used))
        }
    }
    val thrownAwayButton = @Composable { buttonModifier: Modifier ->
        OutlinedButton(
            onClick = onThrownAway,
            modifier = buttonModifier.testTag("food_thrown_away"),
            border = if (emphasizeThrownAway) BorderStroke(1.dp, scheme.error.copy(alpha = 0.55f)) else ButtonDefaults.outlinedButtonBorder(),
            colors = if (emphasizeThrownAway) ButtonDefaults.outlinedButtonColors(contentColor = scheme.error) else ButtonDefaults.outlinedButtonColors(),
        ) {
            Icon(painterResource(R.drawable.ic_trash), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.action_thrown_away))
        }
    }
    if (stacked) {
        FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            usedButton(Modifier)
            thrownAwayButton(Modifier)
        }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            usedButton(Modifier.weight(1f))
            thrownAwayButton(Modifier.weight(1f))
        }
    }
}

/** The number of entries that the history of a food shows before the person selects "Show all". */
private const val FOOD_HISTORY_COUNT = 5

/** From this font scale, primary take buttons wrap instead of sharing one row. */
private const val DETAIL_STACKED_FONT_SCALE = 1.3f

/**
 * The start of the history of the food: the heading, and for each outcome the quantity and the number of batches, for
 * example "Used: 3 l from 2 batches".
 */
@Composable
private fun FoodHistoryHeader(lines: List<HistoryLine>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val used = remember(lines) { HistoryContent.total(lines, Outcome.USED) }
    val thrownAway = remember(lines) { HistoryContent.total(lines, Outcome.THROWN_AWAY) }
    Column(modifier.fillMaxWidth().testTag("food_history"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        EditorialSectionHeader(stringResource(R.string.food_history))
        if (used.batchCount > 0) {
            Text(
                pluralStringResource(R.plurals.food_history_used, used.batchCount, totalsText(used.quantities), used.batchCount),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (thrownAway.batchCount > 0) {
            Text(
                pluralStringResource(
                    R.plurals.food_history_thrown_away,
                    thrownAway.batchCount,
                    totalsText(thrownAway.quantities),
                    thrownAway.batchCount,
                ),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** One entry of the history of the food: the outcome in words with its icon, the quantity, and the day. */
@Composable
private fun FoodHistoryLine(line: HistoryLine, today: CalendarDate?, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val outcome = stringResource(if (line.outcome == Outcome.USED) R.string.action_used else R.string.action_thrown_away)
    val name = today?.let { HistoryContent.dayName(line.date, it) } ?: DayName.DATE
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 6.dp)
            .semantics(mergeDescendants = true) {}
            .testTag("food_history_${line.changeId}"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(line.outcome.icon()), contentDescription = null, Modifier.size(20.dp), tint = outcomeColor(line.outcome))
        Column {
            Text(
                "$outcome ${stringResource(R.string.meta_separator)} ${quantityText(line.quantity, line.unit)}",
                color = scheme.onSurface,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            )
            Text(
                if (name == DayName.DATE) dateText(line.date) else dayText(line.date, name),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** The menu of the top app bar. It has the delete of the food, which is for a mistake. */
@Composable
private fun FoodMenu(onDelete: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    // Create the menu and its scroll state on the first tap.
    var menuMounted by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = {
                menuMounted = true
                open = true
            },
            Modifier.testTag("food_menu"),
        ) {
            Icon(painterResource(R.drawable.ic_more), contentDescription = stringResource(R.string.more_actions))
        }
        if (menuMounted) {
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.food_delete), color = scheme.error) },
                    onClick = {
                        open = false
                        onDelete()
                    },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_trash), contentDescription = null, tint = scheme.error) },
                    modifier = Modifier.testTag("menu_delete_food"),
                )
            }
        }
    }
}

/**
 * One batch: its quantity, its days left, its good-until date with the source, its storage area, its date added, and
 * its opened date. The menu at the end of the card has the actions for this batch.
 *
 * A printed date says its date type when the batch has one: "Printed date, use by: 18 Nov 2026". A good-until date
 * that comes from the opened date is an estimate, and the card says so: "Estimated date after opening". The expiry
 * date of the batch then stays on the card, below that date, so that the person sees why the date moved.
 *
 * A batch with no opened date has "Opened today". It records the opened date with one tap, and the message has
 * "Undo". The edit form corrects or removes the date.
 *
 * A batch that the freeze check permits has "Move to freezer" (rule 11 of the shared specification, ADR 0016 in the
 * cvkefridge repository). It gives the batch the frozen date of today, and the date of the batch then comes from the
 * time in the freezer. A batch in a freezer has "Move to fridge". It gives the batch the thawed date of today, and the
 * batch is then good for 1 day. Each move has "Undo" in its message. With more than one freezer or fridge, the button
 * opens a menu with them.
 *
 * The time of a food in the freezer is an estimate. A batch with a date from its frozen date has "Change date", which
 * opens the date picker. The date that the person selects is "Your date", and the message has "Undo". When the table
 * of foods has no time in the freezer for the food, the card says that the estimate is a general one.
 *
 * A batch that is expiring or expired has "Still good?" with "+1 day", "+1 week", and "Other date", when rule 9 of the
 * shared specification gives the later-date offer. The new date comes from [LaterExpiry], and the message has "Undo".
 * With no offer, the card says why in one line. Below that line, an expired batch has "Thrown away", and a batch with a
 * date from its opened date has "Edit batch".
 *
 * @param today The date of today, or null before the inventory is read.
 * @param onMoveExpiry Gives the batch the new expiry date.
 * @param onOpened Records the batch as opened today.
 * @param onFreeze Moves the batch to the freezer with this identifier.
 * @param onThaw Moves the batch out of the freezer, to the fridge with this identifier.
 * @param onChangeFrozenDate Gives the batch in the freezer the date that the person selected.
 */
@Composable
private fun BatchCard(
    batch: BatchLine,
    detail: FoodDetail,
    useFirst: Boolean,
    onEdit: () -> Unit,
    onTake: (Outcome) -> Unit,
    onDelete: () -> Unit,
    today: CalendarDate?,
    onMoveExpiry: (CalendarDate) -> Unit,
    onOpened: () -> Unit,
    onFreeze: (String) -> Unit,
    onThaw: (String) -> Unit,
    onChangeFrozenDate: (CalendarDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val status = CvkeFridgeTheme.status
    val expired = batch.freshness == Freshness.EXPIRED
    val separator = stringResource(R.string.meta_separator)
    var open by remember { mutableStateOf(false) }
    // Create the menu and its scroll state on the first tap.
    var menuMounted by remember { mutableStateOf(false) }
    var pickingFrozenDate by rememberSaveable { mutableStateOf(false) }
    if (pickingFrozenDate) {
        DateDialog(
            initial = batch.goodUntil?.date,
            onConfirm = {
                pickingFrozenDate = false
                onChangeFrozenDate(it)
            },
            onDismiss = { pickingFrozenDate = false },
        )
    }
    Surface(
        modifier.fillMaxWidth().testTag("batch_${batch.id}"),
        shape = MaterialTheme.shapes.large,
        color = if (expired) status.expiredSurface else scheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (expired) scheme.error.copy(alpha = 0.25f) else scheme.outlineVariant.copy(alpha = 0.55f),
        ),
    ) {
        val expiry = batch.expiry
        val goodUntil = batch.goodUntil
        Column {
            Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    // Tier 1: Quantity, storage area, and Use first pill.
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            quantityText(batch.quantity, detail.product.unit),
                            color = scheme.onSurface,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            "$separator ${batch.areaName}",
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (useFirst) {
                            Surface(shape = CircleShape, color = scheme.primary.copy(alpha = 0.12f)) {
                                Text(
                                    stringResource(R.string.food_use_first),
                                    Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    color = scheme.primary,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }
                    // Tier 2: Freshness status line.
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (expired) {
                            Icon(painterResource(R.drawable.ic_alert_outline), contentDescription = null, Modifier.size(15.dp), tint = scheme.error)
                        }
                        Text(
                            expiryText(batch.daysLeft, batch.goodUntil),
                            color = freshnessColor(batch.freshness),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                    // Tier 3: Quiet date details.
                    if (goodUntil != null) {
                        Text(
                            // The good-until date is the expiry date, or a date from the opened date, the frozen date, or
                            // the thawed date (rule 5.2).
                            if (expiry != null && goodUntil.source == GoodUntilSource.of(expiry.source)) {
                                expiryDateLine(expiry)
                            } else {
                                goodUntilDateLine(goodUntil)
                            },
                            Modifier.testTag("batch_good_until_${batch.id}"),
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    batch.expiryBelowGoodUntil?.let { below ->
                        Text(
                            expiryDateLine(below),
                            Modifier.testTag("batch_expiry_${batch.id}"),
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text(
                        stringResource(R.string.batch_date_added, dateText(batch.dateAdded)),
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    batch.openedDate?.let { opened ->
                        Text(
                            stringResource(R.string.batch_opened_date, dateText(opened)),
                            Modifier.testTag("batch_opened_${batch.id}"),
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (batch.openedWithNoEstimate) {
                        Text(
                            stringResource(R.string.batch_opened_no_estimate),
                            Modifier.testTag("batch_opened_no_estimate_${batch.id}"),
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    batch.frozenDate?.let { frozen ->
                        Text(
                            stringResource(R.string.batch_frozen_date, dateText(frozen)),
                            Modifier.testTag("batch_frozen_${batch.id}"),
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    batch.thawedDate?.let { thawed ->
                        Text(
                            stringResource(R.string.batch_thawed_date, dateText(thawed)),
                            Modifier.testTag("batch_thawed_${batch.id}"),
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (batch.frozenWithDefaultDays) {
                        Text(
                            stringResource(R.string.batch_frozen_default_estimate),
                            Modifier.testTag("batch_frozen_default_estimate_${batch.id}"),
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Box {
                    IconButton(
                        onClick = {
                            menuMounted = true
                            open = true
                        },
                        Modifier.testTag("batch_menu_${batch.id}"),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_more),
                            contentDescription = stringResource(R.string.batch_more_actions),
                            tint = scheme.onSurfaceVariant,
                        )
                    }
                    if (menuMounted) {
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.edit_batch)) },
                                onClick = {
                                    open = false
                                    onEdit()
                                },
                                modifier = Modifier.testTag("menu_edit_batch"),
                                leadingIcon = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
                            )
                            TakeMenuItems(
                                onUsed = {
                                    open = false
                                    onTake(Outcome.USED)
                                },
                                onThrownAway = {
                                    open = false
                                    onTake(Outcome.THROWN_AWAY)
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.batch_delete), color = scheme.error) },
                                onClick = {
                                    open = false
                                    onDelete()
                                },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_trash), contentDescription = null, tint = scheme.error) },
                                modifier = Modifier.testTag("menu_delete_batch"),
                            )
                        }
                    }
                }
            }
            val hasLifecycleChips = batch.openedDate == null || batch.freezeTargets.isNotEmpty() || batch.thawTargets.isNotEmpty() || batch.canChangeFrozenDate
            val reason = batch.noOfferReason?.message()
            val hasOfferSection = (batch.offer.isOffered && expiry != null && today != null) || reason != null
            if (hasLifecycleChips) {
                FlowRow(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = if (hasOfferSection) 4.dp else 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (batch.openedDate == null) {
                        val description = stringResource(R.string.action_opened_today_description)
                        AssistChip(
                            onClick = onOpened,
                            label = { Text(stringResource(R.string.action_opened_today)) },
                            modifier = Modifier.semantics { contentDescription = description }.testTag("batch_open_${batch.id}"),
                        )
                    }
                    MoveChip(
                        label = stringResource(R.string.action_move_to_freezer),
                        description = stringResource(R.string.action_move_to_freezer_description),
                        targets = batch.freezeTargets,
                        onMove = onFreeze,
                        tag = "batch_freeze_${batch.id}",
                    )
                    MoveChip(
                        label = stringResource(R.string.action_move_to_fridge),
                        description = stringResource(R.string.action_move_to_fridge_description),
                        targets = batch.thawTargets,
                        onMove = onThaw,
                        tag = "batch_thaw_${batch.id}",
                    )
                    if (batch.canChangeFrozenDate) {
                        val description = stringResource(R.string.action_change_frozen_date_description)
                        AssistChip(
                            onClick = { pickingFrozenDate = true },
                            label = { Text(stringResource(R.string.action_change_frozen_date)) },
                            leadingIcon = {
                                Icon(painterResource(R.drawable.ic_calendar), contentDescription = null, Modifier.size(AssistChipDefaults.IconSize))
                            },
                            modifier = Modifier.semantics { contentDescription = description }.testTag("batch_change_date_${batch.id}"),
                        )
                    }
                }
            }
            if (hasLifecycleChips && hasOfferSection) {
                EditorialDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            val below = Modifier.padding(start = 16.dp, end = 16.dp, top = if (hasLifecycleChips) 4.dp else 0.dp, bottom = 12.dp)
            if (batch.offer.isOffered && expiry != null && today != null) {
                LaterExpiryRow(expiry.date, today, onMoveExpiry, below)
            } else if (reason != null) {
                NoLaterDate(
                    reason = stringResource(reason),
                    actions = batch.noOfferActions,
                    onEdit = onEdit,
                    onThrownAway = { onTake(Outcome.THROWN_AWAY) },
                    modifier = below.testTag("no_later_date_${batch.id}"),
                )
            } else if (!hasLifecycleChips) {
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

/**
 * "Move to freezer" or "Move to fridge" on a batch. With one storage area in [targets], a tap moves the batch to it.
 * With more than one, a tap opens a menu with their names. With none, the button is not there.
 *
 * @param description What the button does, for a screen reader.
 */
@Composable
private fun MoveChip(label: String, description: String, targets: List<MoveTarget>, onMove: (String) -> Unit, tag: String) {
    if (targets.isEmpty()) return
    var choosing by remember { mutableStateOf(false) }
    var menuMounted by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = {
                if (targets.size == 1) {
                    onMove(targets.first().areaId)
                } else {
                    menuMounted = true
                    choosing = true
                }
            },
            label = { Text(label) },
            modifier = Modifier.semantics { contentDescription = description }.testTag(tag),
        )
        if (targets.size > 1 && menuMounted) {
            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                targets.forEach { target ->
                    DropdownMenuItem(
                        text = { Text(target.name) },
                        onClick = {
                            choosing = false
                            onMove(target.areaId)
                        },
                        modifier = Modifier.testTag("move_target_${target.areaId}"),
                    )
                }
            }
        }
    }
}

/**
 * In the place of "Still good?": why the batch has no later-date offer, in one line (rule 9 of the shared
 * specification). The actions below the line are actions of the menu of the batch: "Edit batch" opens the edit form,
 * where the person corrects the opened date, and "Thrown away" records the batch as thrown away.
 */
@Composable
private fun NoLaterDate(
    reason: String,
    actions: List<NoOfferAction>,
    onEdit: () -> Unit,
    onThrownAway: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier) {
        Text(
            reason,
            Modifier.testTag("no_later_date_reason"),
            color = scheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        if (actions.isNotEmpty()) {
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEach { action ->
                    when (action) {
                        NoOfferAction.EDIT -> AssistChip(
                            onClick = onEdit,
                            label = { Text(stringResource(R.string.edit_batch)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
                            modifier = Modifier.testTag("no_later_date_edit"),
                        )
                        NoOfferAction.THROWN_AWAY -> AssistChip(
                            onClick = onThrownAway,
                            label = { Text(stringResource(R.string.action_thrown_away)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_trash), contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
                            colors = AssistChipDefaults.assistChipColors(labelColor = scheme.error, leadingIconContentColor = scheme.error),
                            border = BorderStroke(1.dp, scheme.error.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("no_later_date_thrown_away"),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The before-date tips of the expiring batches of the food (rule 10 of the shared specification, ADR 0015 in the
 * cvkefridge repository), shown flat on the surface. Each text has the words of its source, as they are in the table,
 * and the name of the source is below it. The last line is the statement that the licences of the sources ask for.
 */
@Composable
private fun BeforeDateTipsSection(tips: List<TipLine>, attribution: String?, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().testTag("before_date_tips"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        EditorialSectionHeader(stringResource(R.string.before_date_tips_title))
        tips.forEach { tip ->
            Column(
                Modifier.semantics(mergeDescendants = true) {}.testTag("before_date_tip_${tip.id}"),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(tip.text, color = scheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.before_date_tip_source, tip.sourceName),
                    color = scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.before_date_tips_note),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            if (attribution != null) {
                Text(
                    attribution,
                    Modifier.testTag("before_date_tips_attribution"),
                    color = scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/**
 * "Still good?" with the quick choices for a later expiry date, and "Other date", which opens the date picker. The
 * picker starts at the expiry date or at today, whichever is later.
 */
@Composable
private fun LaterExpiryRow(expiry: CalendarDate, today: CalendarDate, onMove: (CalendarDate) -> Unit, modifier: Modifier = Modifier) {
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking) {
        DateDialog(
            initial = maxOf(expiry, today),
            onConfirm = {
                picking = false
                onMove(it)
            },
            onDismiss = { picking = false },
        )
    }
    Column(modifier) {
        Text(
            stringResource(R.string.later_expiry_title),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LaterExpiry.quickDays.forEach { days ->
                val week = days == 7
                val description = stringResource(if (week) R.string.later_expiry_week_description else R.string.later_expiry_day_description)
                AssistChip(
                    onClick = { onMove(LaterExpiry.date(expiry, today, days)) },
                    label = { Text(stringResource(if (week) R.string.later_expiry_week else R.string.later_expiry_day)) },
                    modifier = Modifier.semantics { contentDescription = description }.testTag("later_expiry_$days"),
                )
            }
            val other = stringResource(R.string.later_expiry_other_description)
            AssistChip(
                onClick = { picking = true },
                label = { Text(stringResource(R.string.later_expiry_other)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_calendar), contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
                modifier = Modifier.semantics { contentDescription = other }.testTag("later_expiry_other"),
            )
        }
    }
}
