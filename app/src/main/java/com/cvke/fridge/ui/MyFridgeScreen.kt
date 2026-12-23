// Show, filter and sort the stock in My Fridge.
package com.cvke.fridge.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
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
import com.cvke.fridge.inventory.TakeRequest
import com.cvke.fridge.ui.theme.BrandSpinner
import com.cvke.fridge.ui.theme.CvkeFridgeTheme
import com.cvke.fridge.ui.theme.Size
import kotlinx.coroutines.delay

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
    onAddDate: (String) -> Unit,
    onManageAreas: () -> Unit,
    onHousehold: () -> Unit,
    insets: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val side = insets.horizontalPadding(16.dp)
    var sortKey by rememberSaveable { mutableStateOf(SortKey.EXPIRY) }
    var ascending by rememberSaveable { mutableStateOf(SortKey.EXPIRY.ascendingFirst) }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { revision++ } }
    fun changeFilter(next: FoodFilter) {
        revision++
        onFilterChange(next)
    }

    val ready = state as? FridgeUiState.Ready
    val content = ready?.takeIf { it.stock != null }?.content
    val query = content?.let { rememberFoodQuery(it, filter, sortKey, ascending, revision) }
    val latestQuery by rememberUpdatedState(query)
    var result by remember { mutableStateOf<FoodResults?>(null) }
    LaunchedEffect(Unit) {
        snapshotFlow { latestQuery }.collectFoodResults {
            if (it?.query === latestQuery) result = it
        }
    }
    val shown = result?.takeIf { query != null }
    val view = shown?.view
    val isCurrent = remember(shown, ready) {
        { shown != null && shown.query.revision == revision && shown.query === latestQuery && viewModel.state.value === ready }
    }
    if (view != null && shown.query === query && (filter.areaId != view.areaId || filter.category != view.category)) {
        SideEffect { changeFilter(filter.copy(areaId = view.areaId, category = view.category)) }
    }

    val take = rememberTakeHandler(ready, viewModel::perform)
    val delete = rememberDeleteHandler(ready, viewModel::perform)
    fun act(row: FoodRow, action: CardAction) {
        val outcome = action.outcome()
        if (outcome == null) {
            delete(row.productId, row.batchIds)
        } else {
            val swipe = action == CardAction.SWIPE_USE || action == CardAction.SWIPE_THROW_AWAY
            take(TakeRequest(row.productId, row.batchIds, outcome, confirmSingle = swipe))
        }
    }

    val list = rememberLazyListState()
    var shownFilter by rememberSaveable(stateSaver = jsonSaver<FoodFilter>()) { mutableStateOf(filter) }
    val appliedFilter = shown?.query?.filter
    LaunchedEffect(appliedFilter) {
        if (appliedFilter != null && appliedFilter != shownFilter) {
            shownFilter = appliedFilter
            list.scrollToItem(0)
        }
    }
    val loading = if (shown == null || shown.query !== query) {
        produceState(false) {
            delay(300)
            value = true
        }.value
    } else false

    Column(modifier.fillMaxSize().background(scheme.surface)) {
        @Composable
        fun Actions() {
            SortActions(sortKey, ascending) { key, order ->
                revision++
                sortKey = key
                ascending = order
            }
            MoreMenu(onManageAreas)
        }
        val window = LocalWindowInfo.current.containerSize
        val wide = with(LocalDensity.current) { window.height.toDp() < 480.dp && window.width.toDp() >= 560.dp }
        val areas = content?.areas.orEmpty()
        val selectArea = { id: String? -> changeFilter(filter.selectArea(id)) }
        if (wide) {
            Row(
                Modifier.padding(insets.horizontalPadding()).padding(top = insets.calculateTopPadding()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AreaTabs(areas, filter.areaId, selectArea, Modifier.weight(1f))
                Actions()
            }
        } else {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_my_fridge), Modifier.semantics { heading() }, fontWeight = FontWeight.Bold) },
                actions = { Actions() },
            )
            AreaTabs(areas, filter.areaId, selectArea, Modifier.padding(insets.horizontalPadding()))
        }
        if (view == null || query == null) {
            if (state is FridgeUiState.LoadFailed) LoadFailed(viewModel::load, Modifier.padding(side))
            else if (loading) LoadingRow(Modifier.align(Alignment.CenterHorizontally).padding(32.dp).testTag("loading"))
            return@Column
        }
        val controlsMatch = shown.query.sameControls(query)
        CenteredLazyColumn(
            modifier = Modifier.testTag(if (shown.query === query) "search_applied" else "search_pending"),
            listModifier = Modifier.testTag("my_fridge_screen"),
            state = list,
            contentPadding = PaddingValues(top = 12.dp, bottom = Size.addButtonsClearance),
        ) {
            item(key = "header", contentType = "header") {
                Column {
                    SharingNotice(viewModel.sharing, onHousehold, Modifier.padding(side))
                    if (query.content.sample) SampleNote(Modifier.padding(side).padding(bottom = 12.dp))
                    val area = query.content.areas.firstOrNull { it.id == filter.areaId }
                    val scope = if (filter.searchesAllAreas || area == null) stringResource(R.string.search_all_areas)
                    else stringResource(R.string.search_in_area, area.name)
                    SearchField(filter.query, scope, loading, onChange = { changeFilter(filter.search(it)) }, Modifier.padding(side))
                    if (filter.reminderLeadDays != null) {
                        TextButton(
                            { changeFilter(filter.copy(reminderLeadDays = null)) },
                            Modifier.padding(side).testTag("show_all_attention"),
                        ) { Text(stringResource(R.string.show_all_attention)) }
                    }
                    FilterRow(view, filter, ::changeFilter, Modifier.padding(side).padding(top = 4.dp))
                }
            }
            when {
                view.areaFoodCount == 0 && shown.query.filter.query.isBlank() -> item(key = "none", contentType = "none") {
                    EmptyState(stringResource(R.string.no_items), "no_items") { AddFoodButtons(onScan, onAddFood) }
                }
                view.rows.isEmpty() -> item(key = "no_match", contentType = "message") {
                    ListMessage(stringResource(R.string.list_no_match), "list_no_match")
                    if (filter.query.isNotBlank() && filter.areaId != null) {
                        Box(Modifier.fillMaxWidth().padding(side), contentAlignment = Alignment.Center) {
                            TextButton({ changeFilter(filter.selectArea(null)) }, Modifier.testTag("search_everywhere")) {
                                Text(stringResource(R.string.search_all_areas))
                            }
                        }
                    }
                }
                else -> items(view.rows, key = { it.key }, contentType = { "food" }) { row ->
                    FoodCard(
                        row,
                        photos[row.productId],
                        onOpen = { onOpenFood(Screen.Food(row.productId, row.batchIds)) },
                        onAddAgain = { onAddAgain(row.productId) },
                        onAddDate = onAddDate,
                        onAction = { act(row, it) },
                        Modifier.padding(side),
                        showArea = view.areaId == null,
                        enabled = controlsMatch,
                        isCurrent = isCurrent,
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberFoodQuery(
    content: InventoryContent,
    filter: FoodFilter,
    sortKey: SortKey,
    ascending: Boolean,
    revision: Int,
): FoodQuery {
    val resources = LocalResources.current
    val labels = remember(LocalConfiguration.current) {
        Category.entries.associateWith { resources.getString(it.label()) }
    }
    return remember(content, filter, sortKey, ascending, labels, revision) {
        FoodQuery(content, filter, sortKey, ascending, labels, revision)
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
private fun SearchField(value: String, scope: String, loading: Boolean, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val textStyle = MaterialTheme.typography.bodyLarge
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).background(scheme.surfaceContainerHigh, CircleShape).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            val label = stringResource(R.string.loading)
            BrandSpinner(Modifier.semantics { contentDescription = label }, size = 24.dp)
        } else {
            Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = scheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        BasicTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.weight(1f).semantics { contentDescription = scope }.testTag("search_field"),
            textStyle = textStyle.copy(color = scheme.onSurface),
            singleLine = true,
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(scope, color = scheme.onSurfaceVariant, style = textStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    val lastSelected = filter.freshness.lastOrNull()
    val scroll = rememberScrollState()
    val active = remember { BringIntoViewRequester() }
    LaunchedEffect(lastSelected, filter.estimatedOnly, view.category) {
        if (lastSelected != null || filter.estimatedOnly) active.bringIntoView() else scroll.scrollTo(0)
    }

    @Composable
    fun FreshnessChip(value: Freshness, @StringRes label: Int, count: Int, tag: String) {
        DateChip(
            label, count, tag, selected = value in filter.freshness, freshness = value,
            modifier = if (value == lastSelected) Modifier.bringIntoViewRequester(active) else Modifier,
        ) {
            onFilterChange(filter.toggleFreshness(value))
        }
    }

    Row(
        modifier.fillMaxWidth().horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryChip(view, filter, onFilterChange)
        if (view.category != null || filter.hasDateFilter) {
            TextButton(onClick = { onFilterChange(filter.clearFilters()) }, Modifier.testTag("filter_clear")) {
                Text(stringResource(R.string.filter_clear))
            }
        }
        if (filter.estimatedOnly) {
            DateChip(
                R.string.filter_estimated, view.estimatedCount, "filter_estimated", selected = true,
                modifier = if (lastSelected == null) Modifier.bringIntoViewRequester(active) else Modifier,
            ) {
                onFilterChange(filter.toggleEstimated())
            }
        }
        FreshnessChip(Freshness.EXPIRING, R.string.filter_expiring, view.expiringCount, "filter_expiring")
        FreshnessChip(Freshness.EXPIRED, R.string.filter_expired, view.expiredCount, "filter_expired")
        FreshnessChip(Freshness.NO_EXPIRY_DATE, R.string.no_expiry, view.undatedCount, "filter_undated")
    }
}

@Composable
private fun CategoryChip(view: FilteredFoods, filter: FoodFilter, onFilterChange: (FoodFilter) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val group = stringResource(R.string.filter_category)
    val all = stringResource(R.string.category_all)
    val selectedLabel = view.category?.let { stringResource(it.label()) }
    val filters = stringResource(R.string.filter_open)
    val label = selectedLabel ?: filters
    val description = stringResource(
        R.string.filter_menu, label, if (selectedLabel == null) stringResource(R.string.filter_description, group, all) else filters,
        stringResource(R.string.filter_estimated),
    )
    Box {
        FilterChip(
            selected = view.category != null,
            onClick = {
                focus.clearFocus()
                open = true
            },
            leadingIcon = { Icon(painterResource(view.category?.icon() ?: R.drawable.ic_categories), null, Modifier.size(FilterChipDefaults.IconSize)) },
            label = { Text(label) },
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
                    onFilterChange(filter.copy(category = it))
                },
                dateSource = {
                    DateChip(R.string.filter_estimated, view.estimatedCount, "filter_estimate_choice", filter.estimatedOnly) {
                        open = false
                        onFilterChange(filter.toggleEstimated())
                    }
                },
            )
        }
    }
}

@Composable
private fun DateChip(
    @StringRes label: Int,
    count: Int,
    tag: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    freshness: Freshness? = null,
    onClick: () -> Unit,
) {
    val accent = freshness?.takeIf { count > 0 }?.let { CvkeFridgeTheme.kitchen.freshness(it) }
    val group = stringResource(if (freshness == null) R.string.filter_date_source else R.string.filter_freshness)
    val text = stringResource(label)
    val description = pluralStringResource(
        R.plurals.filter_count_description,
        count,
        stringResource(R.string.filter_description, group, text),
        count,
    )
    FilterChip(
        selected = selected,
        colors = if (accent == null) FilterChipDefaults.filterChipColors() else FilterChipDefaults.filterChipColors(
            containerColor = accent.fill,
            labelColor = accent.ink,
            selectedContainerColor = accent.strong,
            selectedLabelColor = accent.ink,
            selectedLeadingIconColor = accent.ink,
        ),
        border = if (accent == null) FilterChipDefaults.filterChipBorder(enabled = true, selected = selected) else null,
        onClick = onClick,
        label = { Text(if (count == 0) text else stringResource(R.string.filter_label_count, text, numberFormat()(count))) },
        modifier = modifier.semantics { contentDescription = description }.testTag(tag),
        leadingIcon = if (!selected) null else {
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
