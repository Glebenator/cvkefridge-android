// Provide navigation between the main sections of the app.
package com.cvke.fridge.ui

import com.cvke.fridge.EntryPoint
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.StorageArea

enum class Tab(
    @param:DrawableRes val icon: Int,
    @param:DrawableRes val selectedIcon: Int,
    @param:StringRes val label: Int,
    val tag: String,
) {
    HOME(R.drawable.ic_home_outline, R.drawable.ic_home, R.string.tab_home, "tab_home"),
    MY_FRIDGE(R.drawable.ic_fridge_outline, R.drawable.ic_fridge, R.string.tab_my_fridge, "tab_my_fridge"),

    HISTORY(R.drawable.ic_history, R.drawable.ic_history, R.string.tab_history, "tab_history"),
    SETTINGS(R.drawable.ic_settings, R.drawable.ic_settings_filled, R.string.settings, "tab_settings"),
}

@Composable
fun TabsScreen(
    viewModel: FridgeViewModel,
    entryRequest: FridgeViewModel.EntryRequest?,
    snackbar: SnackbarHostState,
    onAddFood: (Screen.AddFood) -> Unit,
    onScan: (openAreaId: String?) -> Unit,
    onScanReceipt: () -> Unit,
    onOpenFood: (Screen.Food) -> Unit,
    onAddDate: (String) -> Unit,
    onManageAreas: () -> Unit,
    onBackup: () -> Unit,
    onHousehold: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var filter by rememberSaveable(stateSaver = jsonSaver<FoodFilter>()) { mutableStateOf(FoodFilter()) }
    val screens = rememberSaveableStateHolder()
    fun showMyFridge(with: FoodFilter) {
        filter = with
        tab = Tab.MY_FRIDGE
    }
    val reminders by viewModel.reminderSettings.collectAsStateWithLifecycle()
    LaunchedEffect(entryRequest, reminders) {
        if (entryRequest != null) {
            when (entryRequest.destination) {
                EntryPoint.Attention -> showMyFridge(FoodFilter(freshness = setOf(Freshness.EXPIRING, Freshness.EXPIRED)))
                EntryPoint.Reminder -> {
                    val lead = reminders?.leadDays ?: return@LaunchedEffect
                    showMyFridge(FoodFilter(freshness = setOf(Freshness.EXPIRING, Freshness.EXPIRED), reminderLeadDays = lead))
                }
                EntryPoint.Settings -> tab = Tab.SETTINGS
                EntryPoint.Add, is EntryPoint.Food -> return@LaunchedEffect
            }
            viewModel.showRequestDone(entryRequest)
        }
    }
    BackHandler(enabled = tab != Tab.HOME) { tab = Tab.HOME }
    fun openArea() = filter.areaId.takeIf { tab == Tab.MY_FRIDGE }
    fun addFood() = onAddFood(Screen.AddFood(openAreaId = openArea()))
    fun addByHand() = onAddFood(Screen.AddFood(openAreaId = openArea(), byHand = true))
    fun addAgain(productId: String) = onAddFood(Screen.AddFood(productId, openArea()))
    fun scan() = onScan(openArea())

    val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal).asPaddingValues()
    fun select(entry: Tab) {
        if (entry == Tab.MY_FRIDGE) showMyFridge(FoodFilter(areaId = StorageArea.fridge.id, defaultFridgeTab = true)) else tab = entry
    }
    Scaffold(
        bottomBar = { TabBar(tab, onSelect = ::select, addReady = state is FridgeUiState.Ready, onAdd = ::addFood) },
        snackbarHost = { NoticeHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())) {
            screens.SaveableStateProvider(tab.name) {
                when (tab) {
                    Tab.HOME -> HomeScreen(
                        viewModel,
                        onViewAll = { showMyFridge(FoodFilter(freshness = setOf(Freshness.EXPIRED, Freshness.EXPIRING))) },
                        onScanReceipt = onScanReceipt,
                        onShowFreshness = { showMyFridge(FoodFilter(freshness = setOf(it))) },
                        onAddFood = ::addByHand,
                        onAddAgain = ::addAgain,
                        onScan = ::scan,
                        onOpenFood = onOpenFood,
                        onHousehold = onHousehold,
                        insets = insets,
                    )
                    Tab.MY_FRIDGE -> MyFridgeScreen(
                        viewModel,
                        filter,
                        onFilterChange = { filter = it },
                        onAddDate = onAddDate,
                        onAddFood = ::addByHand,
                        onAddAgain = ::addAgain,
                        onScan = ::scan,
                        onOpenFood = onOpenFood,
                        onHousehold = onHousehold,
                        onManageAreas = onManageAreas,
                        insets = insets,
                    )
                    Tab.HISTORY -> HistoryScreen(
                        viewModel,
                        onOpenFood = { onOpenFood(Screen.Food(it)) },
                        onAddAgain = ::addAgain,
                        insets = insets,
                    )
                    Tab.SETTINGS -> SettingsScreen(viewModel, insets, onBackup, onHousehold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabBar(tab: Tab, onSelect: (Tab) -> Unit, addReady: Boolean, onAdd: () -> Unit) {
    val add = stringResource(R.string.action_add)
    val full = stringResource(R.string.tab_my_fridge)
    val short = stringResource(R.string.tab_my_fridge_short)
    val labels = Tab.entries.map { stringResource(it.label) }
    val text = MaterialTheme.typography.labelMedium
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = with(LocalDensity.current) { ((maxWidth - 32.dp) / 5 - 4.dp).roundToPx() }
        val (compact, labelStyle) = remember(width, labels, short, add, text, measurer) {
            val narrow = measurer.measure(full, text, softWrap = false).size.width > width
            val titles = labels.map { if (it == full && narrow) short else it } + add
            val size = (24 downTo 12).firstOrNull { step ->
                val candidate = text.copy(fontSize = (step / 2f).sp)
                titles.all { measurer.measure(it, candidate, softWrap = false).size.width <= width }
            } ?: 12
            narrow to text.copy(fontSize = (size / 2f).sp)
        }

        @Composable
        fun Label(value: String, modifier: Modifier = Modifier, style: TextStyle = labelStyle) {
            Box(modifier) {
                Text(value, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = style, maxLines = 1)
            }
        }

        @Composable
        fun RowScope.Item(entry: Tab) {
            val selected = entry == tab
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(entry) },
                icon = { Icon(painterResource(if (selected) entry.selectedIcon else entry.icon), contentDescription = null) },
                modifier = Modifier.testTag(entry.tag),
                label = {
                    if (compact && entry == Tab.MY_FRIDGE) {
                        Label(short, Modifier.clearAndSetSemantics { contentDescription = full })
                    } else {
                        Label(labels[entry.ordinal])
                    }
                },
            )
        }

        NavigationBar {
            Item(Tab.HOME)
            Item(Tab.MY_FRIDGE)
            Box(Modifier.weight(1f).align(Alignment.CenterVertically)) {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                    tooltip = { PlainTooltip { Text(stringResource(R.string.add_food)) } },
                    state = rememberTooltipState(),
                ) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = addReady, role = Role.Button, onClick = onAdd)
                            .alpha(if (addReady) 1f else 0.38f).testTag("add_food"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            Modifier.size(width = 52.dp, height = 32.dp).background(scheme.primary, MaterialTheme.shapes.extraLarge),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_food), tint = scheme.onPrimary)
                        }
                        Label(add, Modifier.clearAndSetSemantics {}, labelStyle.copy(color = scheme.onSurfaceVariant))
                    }
                }
            }
            Item(Tab.HISTORY)
            Item(Tab.SETTINGS)
        }
    }
}
