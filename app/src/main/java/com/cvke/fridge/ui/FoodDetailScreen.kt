// Show the product, its batches and the available stock actions.
package com.cvke.fridge.ui

import androidx.annotation.DrawableRes
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.history.DayName
import com.cvke.fridge.history.HistoryContent
import com.cvke.fridge.history.HistoryLine
import com.cvke.fridge.history.OutcomeTotal
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.KeepTime
import com.cvke.fridge.inventory.LaterExpiry
import com.cvke.fridge.inventory.StorageAdvices
import com.cvke.fridge.inventory.TakeRequest
import com.cvke.fridge.photo.ProductPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun FoodDetailScreen(
    viewModel: FridgeViewModel,
    contracts: PhotoContracts,
    screen: Screen.Food,
    snackbar: SnackbarHostState,
    onEditProduct: () -> Unit,
    onEditBatch: (batchId: String) -> Unit,
    onAddBatch: (areaId: String?) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    val photoImports by viewModel.photoImports.collectAsStateWithLifecycle()
    val ready = state as? FridgeUiState.Ready
    var prepared by remember(screen) { mutableStateOf<FoodPage?>(null) }
    LaunchedEffect(ready, screen) {
        if (ready == null) return@LaunchedEffect
        prepared = withContext(Dispatchers.Default) {
            FoodDetail.of(ready.inventory, screen.productId, ready.today, ready.foods, ready.tips)
                ?.let { FoodPage(it, ready.history.lines, screen.batchIds) }
        }
        if (prepared == null) onBack()
    }
    val page = prepared.takeIf { ready != null }
    val detail = page?.detail
    val storageAdvice = remember(detail?.product, ready?.foods) {
        detail?.product?.let { product -> StorageAdvices.of(product.storageText, product.foodId?.let { ready?.foods?.food(it) }) }
    }

    val today = ready?.today
    var allHistory by rememberSaveable { mutableStateOf(false) }

    val photo = photos[screen.productId]
    val addingPhoto = screen.productId in photoImports
    val sources = rememberPhotoSources(contracts, viewModel::newCameraCapture) { viewModel.setPhoto(screen.productId, it) }

    val take = rememberTakeHandler(ready, viewModel::perform)
    val delete = rememberDeleteHandler(ready, viewModel::perform)
    var splitting by rememberSaveable(stateSaver = jsonSaver<SplitSource?>()) { mutableStateOf(null) }
    val request = splitting
    if (detail != null && request != null) {
        val line = remember(page, request) { detail.batches.firstOrNull { it.id == request.batchId } }
        SplitBatchDialog(viewModel, detail.product, request, line, onDismiss = { splitting = null })
    }

    var titleClipped by remember(detail?.product?.name) { mutableStateOf(false) }
    SubScreen(
        title = detail?.product?.name ?: stringResource(R.string.food_title),
        onTitleOverflow = { titleClipped = it },
        onBack = onBack,
        snackbar = null,
        bottomBar = {
            Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.BottomCenter) {
                NoticeHost(snackbar)
            }
        },
        tag = if (detail == null) "food_loading" else "food_screen",
        actions = {
            if (detail != null) {
                IconButton(onEditProduct, Modifier.testTag("edit_food")) {
                    Icon(painterResource(R.drawable.ic_edit), contentDescription = stringResource(R.string.edit_food))
                }
                FoodMenu(onDelete = { delete(screen.productId, null) })
            }
        },
    ) { padding ->
        if (detail == null) {
            NotReady(state, viewModel::load, padding)
            return@SubScreen
        }
        val history = page.history
        val selected = page.selected
        val selectedIds = page.selectedIds
        CenteredLazyColumn(
            modifier = Modifier.padding(padding),
            listModifier = Modifier.testTag("food_list"),
            contentPadding = PaddingValues(16.dp),
        ) {
            val hasPhoto = photo != null || addingPhoto
            item(key = "product") {
                ProductHeader(detail, photo, titleClipped, Modifier.padding(bottom = 8.dp))
            }
            if (detail.batches.isEmpty()) {
                item(key = "none") {
                    EmptyState(stringResource(R.string.food_no_batches), "no_batches") {
                        Button({ onAddBatch(null) }, Modifier.padding(top = 16.dp).testTag("add_again")) {
                            ButtonLabel(R.drawable.ic_add, stringResource(R.string.action_add_again))
                        }
                    }
                }
            } else {
                if (selected.isNotEmpty()) {
                    item(key = "take") {
                        Column {
                            if (selected.size < detail.batches.size) {
                                val scope = listOfNotNull(
                                    selected.map { it.areaName }.distinct().joinToString(),
                                    selected.singleOrNull()?.goodUntil?.date?.let { dateText(it) },
                                    quantityText(selected.sumOf { it.quantity }, detail.product.unit),
                                )
                                Text(scope.joinToString(" " + stringResource(R.string.meta_separator) + " "), style = MaterialTheme.typography.labelLarge)
                            }
                            TakeButtons(
                                onUsed = { take(TakeRequest(screen.productId, selectedIds, Outcome.USED)) },
                                onThrownAway = { take(TakeRequest(screen.productId, selectedIds, Outcome.THROWN_AWAY)) },
                            )
                        }
                    }
                }
                if (detail.batches.size > 1) {
                    item(key = "batches") {
                        Text(
                            pluralStringResource(R.plurals.food_batches, detail.batches.size, detail.batches.size),
                            Modifier.padding(top = 8.dp).semantics { heading() },
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
                items(detail.batches, key = { it.id }) { batch ->
                    BatchCard(
                        batch = batch,
                        detail = detail,
                        useFirst = selected.size > 1 && batch.id == selected.first().id,
                        onEdit = { onEditBatch(batch.id) },
                        onSplit = { splitting = SplitSource.of(batch, detail.product) },
                        onTake = { take(TakeRequest(screen.productId, listOf(batch.id), it)) },
                        today = today,
                        onDelete = { delete(screen.productId, listOf(batch.id)) },
                        onPerform = viewModel::perform,
                    )
                }
                item(key = "add") {
                    OutlinedButton({ onAddBatch(page.selectedArea) }, Modifier.padding(top = 8.dp).fillMaxWidth().testTag("add_batch")) {
                        ButtonLabel(R.drawable.ic_add, stringResource(R.string.food_add_batch))
                    }
                }
            }
            item(key = "note") {
                FoodNote(
                    productId = screen.productId,
                    note = detail.product.note,
                    onSave = { viewModel.perform(InventoryAction.SaveProduct(detail.product.copy(note = it), detail.product)) },
                )
            }
            item(key = "photo") {
                if (hasPhoto) {
                    FoodPhoto(photo, addingPhoto, sources, onRemove = { viewModel.removePhoto(screen.productId) })
                } else {
                    PhotoButtons(sources, Modifier.padding(top = 8.dp))
                }
            }
            if (detail.tips.isNotEmpty()) {
                item(key = "before_date_tips") { BeforeDateTipsCard(detail.tips, detail.tipsAttribution, Modifier.padding(top = 8.dp)) }
            }
            storageAdvice?.let { advice ->
                item(key = "storage_advice") { StorageAdviceCard(advice, Modifier.padding(top = 8.dp)) }
            }
            if (history.isNotEmpty()) {
                item(key = "history") { FoodHistoryHeader(history, Modifier.padding(top = 16.dp)) }
                val shown = if (allHistory) history else history.take(FOOD_HISTORY_COUNT)
                items(shown, key = { "history_${it.changeId}" }) { line -> FoodHistoryLine(line, today) }
                if (shown.size < history.size) {
                    item(key = "history_all") {
                        TextButton(onClick = { allHistory = true }, Modifier.testTag("food_history_all")) {
                            Text(pluralStringResource(R.plurals.food_history_show_all, history.size, history.size))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductHeader(detail: FoodDetail, photo: ProductPhoto?, titleClipped: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val product = detail.product
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("food_header"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProductTile(photo, product.category, product.name, size = 52.dp)
        Column(Modifier.weight(1f)) {
            if (titleClipped) Text(product.name, style = MaterialTheme.typography.titleMedium)
            if (detail.batches.isNotEmpty()) {
                Text(quantityText(detail.total, product.unit), style = MaterialTheme.typography.titleLarge)
            }
            Text(stringResource(product.category.label()), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun FoodPhoto(photo: ProductPhoto?, adding: Boolean, sources: PhotoSources, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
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
                        PhotoAddingRow("photo_adding", Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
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

@Composable
private fun TakeButtons(onUsed: () -> Unit, onThrownAway: () -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onUsed, Modifier.testTag("food_used")) {
            ButtonLabel(R.drawable.ic_check, stringResource(R.string.action_used))
        }
        OutlinedButton(onThrownAway, Modifier.testTag("food_thrown_away")) {
            ButtonLabel(R.drawable.ic_trash, stringResource(R.string.action_thrown_away))
        }
    }
}

private const val FOOD_HISTORY_COUNT = 5

@Composable
private fun FoodHistoryHeader(lines: List<HistoryLine>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val used = remember(lines) { HistoryContent.total(lines, Outcome.USED) }
    val thrownAway = remember(lines) { HistoryContent.total(lines, Outcome.THROWN_AWAY) }
    Column(modifier.fillMaxWidth().testTag("food_history"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            stringResource(R.string.food_history),
            Modifier.semantics { heading() },
            color = scheme.onSurface,
            style = MaterialTheme.typography.titleMedium,
        )
        FoodHistoryTotal(used, R.plurals.food_history_used)
        FoodHistoryTotal(thrownAway, R.plurals.food_history_thrown_away)
    }
}

@Composable
private fun FoodHistoryTotal(total: OutcomeTotal, @PluralsRes label: Int) {
    if (total.batchCount == 0) return
    Text(
        pluralStringResource(label, total.batchCount, totalsText(total.quantities), total.batchCount),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun FoodHistoryLine(line: HistoryLine, today: CalendarDate?, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val outcome = stringResource(line.outcome.label())
    val name = today?.let { HistoryContent.dayName(line.date, it) } ?: DayName.DATE
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) {}
            .testTag("food_history_${line.changeId}"),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(line.outcome.icon()), contentDescription = null, Modifier.padding(start = 8.dp), tint = outcomeColor(line.outcome))
        Column {
            Text(
                "$outcome ${stringResource(R.string.meta_separator)} ${quantityText(line.quantity, line.unit)}",
                color = scheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                if (name == DayName.DATE) dateText(line.date) else dayText(line.date, name),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun FoodMenu(onDelete: () -> Unit) {
    OverflowMenu("food_menu", stringResource(R.string.more_actions)) {
        MenuItem(stringResource(R.string.food_delete), "menu_delete_food", onClick = onDelete)
    }
}

@Composable
private fun BatchDetailText(text: String, tag: String? = null) {
    Text(
        text,
        if (tag == null) Modifier else Modifier.testTag(tag),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun BatchCard(
    batch: BatchLine,
    detail: FoodDetail,
    useFirst: Boolean,
    onEdit: () -> Unit,
    onSplit: () -> Unit,
    onTake: (Outcome) -> Unit,
    today: CalendarDate?,
    onDelete: () -> Unit,
    onPerform: (InventoryAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val pickFrozenDate = rememberDatePick(batch.goodUntil?.date) {
        onPerform(InventoryAction.ChangeFrozenDate(batch.id, it))
    }
    SurfaceCard(modifier.fillMaxWidth().testTag("batch_${batch.id}")) {
        val expiry = batch.expiry
        val goodUntil = batch.goodUntil
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (useFirst) {
                    Text(stringResource(R.string.food_use_first), color = scheme.primary, style = MaterialTheme.typography.labelLarge)
                }
                if (detail.batches.size > 1) {
                    Text(quantityText(batch.quantity, detail.product.unit), color = scheme.onSurface, style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    expiryText(batch.daysLeft, batch.goodUntil, batch.expiry?.dateType),
                    color = freshnessColor(batch.freshness, goodUntil),
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (goodUntil != null) {
                    BatchDetailText(
                        if (expiry != null && goodUntil.source == GoodUntilSource.of(expiry.source)) {
                            expiryDateLine(expiry)
                        } else {
                            goodUntilDateLine(goodUntil)
                        },
                        "batch_good_until_${batch.id}",
                    )
                }
                batch.expiryBelowGoodUntil?.let { below ->
                    BatchDetailText(expiryDateLine(below), "batch_expiry_${batch.id}")
                }
                BatchDetailText(
                    "${batch.areaName} ${stringResource(R.string.meta_separator)} " +
                        stringResource(R.string.batch_date_added, dateText(batch.dateAdded)),
                )
                @Composable
                fun DateLine(date: CalendarDate?, @StringRes label: Int, tag: String) {
                    if (date != null) BatchDetailText(stringResource(label, dateText(date)), tag)
                }
                DateLine(batch.openedDate, R.string.batch_opened_date, "batch_opened_${batch.id}")
                val estimate = batch.openedDays
                if (estimate != null && batch.openedDate == null && batch.frozenDate == null && batch.thawedDate == null &&
                    batch.area.kind != StorageKind.FREEZER && (batch.daysLeft == null || batch.daysLeft >= estimate)
                ) {
                    BatchDetailText(keepTimeText(KeepTime.ofDays(estimate), opened = true), "after_opening_${batch.id}")
                }
                if (batch.openedWithNoEstimate) {
                    BatchDetailText(stringResource(R.string.batch_opened_no_estimate), "batch_opened_no_estimate_${batch.id}")
                }
                DateLine(batch.frozenDate, R.string.batch_frozen_date, "batch_frozen_${batch.id}")
                DateLine(batch.thawedDate, R.string.batch_thawed_date, "batch_thawed_${batch.id}")
                if (batch.frozenWithDefaultDays) {
                    BatchDetailText(stringResource(R.string.batch_frozen_default_estimate), "batch_frozen_default_estimate_${batch.id}")
                }
            }
            OverflowMenu("batch_menu_${batch.id}", stringResource(R.string.batch_more_actions), tint = scheme.onSurfaceVariant) {
                MenuItem(stringResource(R.string.edit_batch), "menu_edit_batch", R.drawable.ic_edit, onClick = onEdit)
                TakeMenuItems(onUsed = { onTake(Outcome.USED) }, onThrownAway = { onTake(Outcome.THROWN_AWAY) })
                HorizontalDivider()
                MenuItem(stringResource(R.string.batch_delete), "menu_delete_batch") {
                    onDelete()
                }
            }
        }
        val below = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
        if (batch.canSplit || batch.openedDate == null || batch.freezeTargets.isNotEmpty() || batch.thawTargets.isNotEmpty() || batch.canChangeFrozenDate) {
            FlowRow(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (batch.openedDate == null) {
                    ActionChip(
                        R.string.action_opened_today, "batch_open_${batch.id}",
                        description = R.string.action_opened_today_description,
                    ) { onPerform(InventoryAction.OpenBatch(batch.id)) }
                }
                MoveChip(
                    label = R.string.action_move_to_freezer,
                    description = R.string.action_move_to_freezer_description,
                    kind = StorageKind.FREEZER,
                    targets = batch.freezeTargets,
                    onMove = { onPerform(InventoryAction.FreezeBatch(batch.id, it)) },
                    tag = "batch_freeze_${batch.id}",
                )
                MoveChip(
                    label = R.string.action_move_to_fridge,
                    description = R.string.action_move_to_fridge_description,
                    kind = StorageKind.FRIDGE,
                    targets = batch.thawTargets,
                    onMove = { onPerform(InventoryAction.ThawBatch(batch.id, it)) },
                    tag = "batch_thaw_${batch.id}",
                )
                if (batch.canSplit) {
                    ActionChip(R.string.split_batch, "batch_split_${batch.id}", R.string.split_batch_description, onClick = onSplit)
                }
                if (batch.canChangeFrozenDate) {
                    ActionChip(
                        R.string.action_change_frozen_date, "batch_change_date_${batch.id}",
                        description = R.string.action_change_frozen_date_description,
                        icon = R.drawable.ic_calendar,
                        onClick = pickFrozenDate,
                    )
                }
            }
        }
        val reason = batch.noOfferReason?.message()
        if (batch.offer.isOffered && expiry != null && today != null) {
            LaterExpiryRow(expiry.date, today, { onPerform(InventoryAction.MoveExpiry(batch.id, it)) }, below)
        } else if (reason != null) {
            NoLaterDate(
                reason = stringResource(reason),
                actions = batch.noOfferActions,
                onEdit = onEdit,
                onThrownAway = { onTake(Outcome.THROWN_AWAY) },
                modifier = below.testTag("no_later_date_${batch.id}"),
            )
        }
    }
}

@Composable
private fun ActionChip(
    @StringRes label: Int,
    tag: String,
    @StringRes description: Int? = null,
    @DrawableRes icon: Int? = null,
    onClick: () -> Unit,
) {
    val spoken = description?.let { stringResource(it) }
    val modifier = if (spoken == null) Modifier else Modifier.semantics { contentDescription = spoken }
    AssistChip(
        onClick = onClick,
        label = { Text(stringResource(label)) },
        modifier = modifier.testTag(tag),
        leadingIcon = icon?.let { { Icon(painterResource(it), contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) } },
    )
}

@Composable
private fun MoveChip(
    @StringRes label: Int,
    @StringRes description: Int,
    kind: StorageKind,
    targets: List<MoveTarget>,
    onMove: (String) -> Unit,
    tag: String,
) {
    if (targets.isEmpty()) return
    var choosing by rememberSaveable { mutableStateOf(false) }
    ActionChip(label, tag, description) {
        if (targets.size == 1) onMove(targets.first().areaId) else choosing = true
    }
    if (choosing) {
        PickerSheet(stringResource(label), "move", onDismiss = { choosing = false }) {
            targets.forEach { target ->
                PickerRow(target.name, kind.icon(), false, "move_target_${target.areaId}") {
                    choosing = false
                    onMove(target.areaId)
                }
            }
        }
    }
}

@Composable
private fun NoLaterDate(
    reason: String,
    actions: List<NoOfferAction>,
    onEdit: () -> Unit,
    onThrownAway: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            reason,
            Modifier.testTag("no_later_date_reason"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (actions.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEach { action ->
                    when (action) {
                        NoOfferAction.EDIT -> ActionChip(
                            R.string.edit_batch, "no_later_date_edit", icon = R.drawable.ic_edit, onClick = onEdit,
                        )
                        NoOfferAction.THROWN_AWAY -> ActionChip(
                            R.string.action_thrown_away, "no_later_date_thrown_away", icon = R.drawable.ic_trash, onClick = onThrownAway,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BeforeDateTipsCard(tips: List<TipLine>, attribution: String?, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    SurfaceCard(modifier.fillMaxWidth().testTag("before_date_tips")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.before_date_tips_title),
                Modifier.semantics { heading() },
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
            )
            tips.forEach { tip ->
                Column(
                    Modifier.semantics(mergeDescendants = true) {}.testTag("before_date_tip_${tip.id}"),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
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
}

@Composable
private fun LaterExpiryRow(expiry: CalendarDate, today: CalendarDate, onMove: (CalendarDate) -> Unit, modifier: Modifier = Modifier) {
    val pickDate = rememberDatePick(maxOf(expiry, today), onConfirm = onMove)
    Column(modifier) {
        Text(
            stringResource(R.string.later_expiry_title),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LaterExpiry.quickDays.forEach { days ->
                val week = days == 7
                ActionChip(
                    if (week) R.string.later_expiry_week else R.string.later_expiry_day,
                    "later_expiry_$days",
                    description = if (week) R.string.later_expiry_week_description else R.string.later_expiry_day_description,
                ) { onMove(LaterExpiry.date(expiry, today, days)) }
            }
            ActionChip(
                R.string.later_expiry_other, "later_expiry_other", R.string.later_expiry_other_description,
                icon = R.drawable.ic_calendar, onClick = pickDate,
            )
        }
    }
}
