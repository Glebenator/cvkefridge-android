// Show, filter and sort the stock in My Fridge.
package com.cvke.fridge.ui

import androidx.annotation.StringRes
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.TakeRequest
import com.cvke.fridge.ui.theme.CvkeFridgeTheme
import com.cvke.fridge.ui.theme.Size

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyFridgeScreen(
    viewModel: FridgeViewModel,
    filter: FoodFilter,
    onFilterChange: (FoodFilter) -> Unit,
    onAddFood: () -> Unit,
    onAddAgain: (productId: String) -> Unit,
    onScan: () -> Unit,
    onOpenFood: (Screen.Food) -> Unit,
    onManageAreas: () -> Unit,
    insets: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val side = insets.horizontalPadding(16.dp)
    var sortKey by rememberSaveable { mutableStateOf(SortKey.EXPIRY) }
    var ascending by rememberSaveable { mutableStateOf(SortKey.EXPIRY.ascendingFirst) }

    val ready = state as? FridgeUiState.Ready
    val content = ready?.content
    val labels = Category.entries.associateWith { stringResource(it.label()) }
    val view = remember(content, filter, labels) { content?.filtered(filter, labels) }
    val rows = remember(view, sortKey, ascending) { view?.let { InventoryContent.sort(it.rows, sortKey, ascending) }.orEmpty() }

    val take = rememberTakeHandler(ready, viewModel::perform)
    val delete = rememberDeleteHandler(ready, viewModel::perform)
    fun act(row: FoodRow, action: CardAction) {
        val outcome = action.outcome()
        when {
            outcome == null -> delete(row.productId, row.batchIds)
            action == CardAction.USE_OLDEST || action == CardAction.THROW_AWAY_OLDEST ->
                viewModel.perform(InventoryAction.Take(row.productId, listOf(row.batchIds.first()), row.firstQuantity, outcome))
            else -> take(TakeRequest(row.productId, row.batchIds, outcome))
        }
    }

    val list = rememberLazyListState()
    var shownFilter by rememberSaveable(stateSaver = jsonSaver<FoodFilter>()) { mutableStateOf(filter) }
    LaunchedEffect(filter) {
        if (filter != shownFilter) {
            shownFilter = filter
            list.scrollToItem(0)
        }
    }

    Column(modifier.fillMaxSize().background(scheme.surface)) {
        TopAppBar(
            title = { Text(stringResource(R.string.tab_my_fridge), Modifier.semantics { heading() }, fontWeight = FontWeight.Bold) },
            actions = {
                SortActions(sortKey, ascending) { key, order ->
                    sortKey = key
                    ascending = order
                }
                MoreMenu(onManageAreas)
            },
        )
        AreaTabs(
            content?.areas.orEmpty(),
            view?.areaId,
            onSelect = { onFilterChange(filter.copy(areaId = it)) },
            Modifier.padding(insets.horizontalPadding()),
        )
        CenteredLazyColumn(
            listModifier = Modifier.testTag("my_fridge_screen"),
            state = list,
            contentPadding = PaddingValues(top = 12.dp, bottom = Size.addButtonsClearance),
        ) {
            item(key = "header") {
                Column {
                    if (content?.sample == true) SampleNote(Modifier.padding(side).padding(bottom = 12.dp))
                    SearchField(filter.query, onChange = { onFilterChange(filter.copy(query = it)) }, Modifier.padding(side))
                    if (filter.reminderLeadDays != null) {
                        TextButton(
                            { onFilterChange(filter.copy(reminderLeadDays = null)) },
                            Modifier.padding(side).testTag("show_all_attention"),
                        ) { Text(stringResource(R.string.show_all_attention)) }
                    }
                    if (view != null) FilterRow(view, filter, onFilterChange, Modifier.padding(side).padding(top = 4.dp))
                }
            }
            when {
                state is FridgeUiState.LoadFailed -> item(key = "failed") { LoadFailed(viewModel::load, Modifier.padding(side)) }
                view == null -> item(key = "loading") { ListMessage(stringResource(R.string.loading), "loading") }
                view.areaFoodCount == 0 -> item(key = "none") {
                    EmptyState(stringResource(R.string.no_items), "no_items") { AddFoodButtons(onScan, onAddFood) }
                }
                rows.isEmpty() -> item(key = "no_match") {
                    ListMessage(stringResource(R.string.list_no_match), "list_no_match") {
                        if (view.category != null || filter.freshness.isNotEmpty()) {
                            TextButton(
                                onClick = { onFilterChange(filter.copy(category = null, freshness = emptySet(), reminderLeadDays = null)) },
                                Modifier.testTag("filter_clear"),
                            ) { Text(stringResource(R.string.filter_clear)) }
                        }
                    }
                }
                else -> items(rows, key = { it.key }, contentType = { "food" }) { row ->
                    FoodCard(
                        row,
                        photos[row.productId],
                        onOpen = { onOpenFood(Screen.Food(row.productId, row.batchIds)) },
                        onAddAgain = { onAddAgain(row.productId) },
                        onAction = { act(row, it) },
                        Modifier.padding(side),
                        showArea = filter.areaId == null,
                    )
                }
            }
        }
    }
}

@Composable
private fun AreaTabs(areas: List<AreaSummary>, selectedId: String?, onSelect: (String?) -> Unit, modifier: Modifier = Modifier) {
    val group = stringResource(R.string.filter_storage_area)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val equalWidth = with(LocalDensity.current) { (constraints.maxWidth / (areas.size + 1)).toDp() }
        PrimaryScrollableTabRow(
            selectedTabIndex = areas.indexOfFirst { it.id == selectedId } + 1,
            edgePadding = 0.dp,
            minTabWidth = max(TabRowDefaults.ScrollableTabRowMinTabWidth, equalWidth),
        ) {
            @Composable
            fun AreaTab(id: String?, name: String, tag: String) {
                val description = stringResource(R.string.filter_description, group, name)
                Tab(
                    selected = id == selectedId,
                    onClick = { onSelect(id) },
                    modifier = Modifier.semantics { contentDescription = description }.testTag(tag),
                    text = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AreaTab(null, stringResource(R.string.area_all), "area_all")
            areas.forEach { AreaTab(it.id, it.name, "area_${it.id}") }
        }
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val textStyle = MaterialTheme.typography.bodyLarge
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).background(scheme.surfaceContainerHigh, CircleShape).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = scheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        BasicTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.weight(1f).testTag("search_field"),
            textStyle = textStyle.copy(color = scheme.onSurface),
            singleLine = true,
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(stringResource(R.string.search_placeholder), color = scheme.onSurfaceVariant, style = textStyle, maxLines = 1)
                    }
                    field()
                }
            },
        )
        if (value.isEmpty()) {
            Spacer(Modifier.width(12.dp))
        } else {
            IconButton(onClick = { onChange("") }, Modifier.testTag("search_clear")) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.search_clear), tint = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun FilterRow(view: FilteredFoods, filter: FoodFilter, onFilterChange: (FoodFilter) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CategoryChip(view, onSelect = { onFilterChange(filter.copy(category = it)) })
        FreshnessChip(Freshness.EXPIRING, R.string.filter_expiring, view.expiringCount, "filter_expiring", filter, onFilterChange)
        FreshnessChip(Freshness.EXPIRED, R.string.filter_expired, view.expiredCount, "filter_expired", filter, onFilterChange)
        if (view.undatedCount > 0 || Freshness.NO_EXPIRY_DATE in filter.freshness) {
            FreshnessChip(Freshness.NO_EXPIRY_DATE, R.string.no_expiry, view.undatedCount, "filter_undated", filter, onFilterChange)
        }
    }
}

@Composable
private fun CategoryChip(view: FilteredFoods, onSelect: (Category?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val group = stringResource(R.string.filter_category)
    val all = stringResource(R.string.category_all)
    val selectedLabel = view.category?.let { stringResource(it.label()) }
    val description = stringResource(R.string.filter_description, group, selectedLabel ?: all)
    Box {
        FilterChip(
            selected = view.category != null,
            onClick = {
                focus.clearFocus()
                open = true
            },
            leadingIcon = { Icon(painterResource(view.category?.icon() ?: R.drawable.ic_categories), null, Modifier.size(FilterChipDefaults.IconSize)) },
            label = { Text(selectedLabel ?: group, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier
                .semantics {
                    role = Role.DropdownList
                    contentDescription = description
                }
                .testTag("filter_category"),
            trailingIcon = {
                Icon(painterResource(R.drawable.ic_menu_down), contentDescription = null, Modifier.size(FilterChipDefaults.IconSize))
            },
        )
        if (open) {
            CategorySheet(
                selected = view.category,
                filter = view,
                onDismiss = { open = false },
                onPick = {
                    open = false
                    onSelect(it)
                },
            )
        }
    }
}

@Composable
private fun FreshnessChip(
    freshness: Freshness,
    @StringRes label: Int,
    count: Int,
    tag: String,
    filter: FoodFilter,
    onFilterChange: (FoodFilter) -> Unit,
) {
    val on = freshness in filter.freshness
    val accent = CvkeFridgeTheme.kitchen.freshness(freshness)
    val text = stringResource(label)
    val description = pluralStringResource(
        R.plurals.filter_count_description,
        count,
        stringResource(R.string.filter_description, stringResource(R.string.filter_freshness), text),
        count,
    )
    FilterChip(
        selected = on,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = accent.fill,
            labelColor = accent.ink,
            selectedContainerColor = accent.strong,
            selectedLabelColor = accent.ink,
            selectedLeadingIconColor = accent.ink,
        ),
        border = null,
        onClick = { onFilterChange(filter.copy(reminderLeadDays = null, freshness = if (on) filter.freshness - freshness else filter.freshness + freshness)) },
        label = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text, maxLines = 1)
                Text(numberFormat()(count), maxLines = 1)
            }
        },
        modifier = Modifier.semantics { contentDescription = description }.testTag(tag),
        leadingIcon = if (!on) null else {
            { Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(FilterChipDefaults.IconSize)) }
        },
    )
}

@Composable
private fun SortActions(sortKey: SortKey, ascending: Boolean, onChange: (SortKey, Boolean) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Box {
        IconButton(onClick = {
            focus.clearFocus()
            open = true
        }, Modifier.testTag("sort_key")) {
            Icon(
                painterResource(R.drawable.ic_sort),
                contentDescription = stringResource(R.string.sort_change_key, stringResource(sortKey.label())),
            )
        }
        if (open) {
            PickerSheet(stringResource(R.string.sort_picker), "sort", onDismiss = { open = false }) {
                PickerOptions {
                    SortKey.entries.forEach { option ->
                        val icon = when (option) {
                            SortKey.NAME -> R.drawable.ic_sort
                            SortKey.EXPIRY -> R.drawable.ic_clock
                            SortKey.DATE_ADDED -> R.drawable.ic_calendar
                            SortKey.QUANTITY -> R.drawable.ic_pieces
                            SortKey.CATEGORY -> R.drawable.ic_categories
                        }
                        PickerRow(
                            stringResource(option.label()), icon, option == sortKey, "sort_option_${option.name.lowercase()}",
                        ) {
                            open = false
                            onChange(option, if (option == sortKey) ascending else option.ascendingFirst)
                        }
                    }
                }
            }
        }
    }
    IconButton(onClick = { onChange(sortKey, !ascending) }, Modifier.testTag("sort_order")) {
        Icon(
            painterResource(if (ascending) R.drawable.ic_arrow_up else R.drawable.ic_arrow_down),
            contentDescription = stringResource(if (ascending) R.string.sort_ascending else R.string.sort_descending),
        )
    }
}

@Composable
private fun MoreMenu(onManageAreas: () -> Unit) {
    OverflowMenu("my_fridge_menu", stringResource(R.string.more_actions)) {
        MenuItem(stringResource(R.string.storage_areas), "menu_storage_areas", onClick = onManageAreas)
    }
}
