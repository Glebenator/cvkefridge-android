// Provide navigation between the main sections of the app.
package com.cvke.fridge.ui

import com.cvke.fridge.EntryPoint
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.ui.theme.Motion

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
    fun addAgain(productId: String) = onAddFood(Screen.AddFood(productId, openArea()))
    fun scan() = onScan(openArea())

    val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal).asPaddingValues()
    fun select(entry: Tab) {
        if (entry == Tab.MY_FRIDGE) showMyFridge(FoodFilter(areaId = StorageArea.fridge.id, defaultFridgeTab = true)) else tab = entry
    }
    Scaffold(
        bottomBar = { TabBar(tab, onSelect = ::select, addReady = state is FridgeUiState.Ready, onAdd = ::addFood) },
        snackbarHost = { NoticeHost(snackbar, Modifier.padding(bottom = RAISE)) },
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
                        onAddFood = ::addFood,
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
                        onAddFood = ::addFood,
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

private val RAISE = 20.dp

@Composable
private fun TabLabel(entry: Tab) {
    val label = stringResource(entry.label)
    val size = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = 12.sp, stepSize = 0.5.sp)
    if (entry != Tab.MY_FRIDGE) {
        Text(label, maxLines = 1, autoSize = size)
        return
    }
    BoxWithConstraints {
        val style = LocalTextStyle.current.copy(fontSize = 8.sp)
        val width = rememberTextMeasurer().measure(label, style, softWrap = false).size.width
        val compact = width > constraints.maxWidth
        Text(
            if (compact) stringResource(R.string.tab_my_fridge_short) else label,
            if (compact) Modifier.clearAndSetSemantics { contentDescription = label } else Modifier,
            maxLines = 1,
            autoSize = size,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabBar(tab: Tab, onSelect: (Tab) -> Unit, addReady: Boolean, onAdd: () -> Unit) {
    @Composable
    fun RowScope.Item(entry: Tab) {
        val selected = entry == tab
        NavigationBarItem(
            selected = selected,
            onClick = { onSelect(entry) },
            icon = { Icon(painterResource(if (selected) entry.selectedIcon else entry.icon), contentDescription = null) },
            modifier = Modifier.testTag(entry.tag),
            label = { TabLabel(entry) },
        )
    }
    val add = stringResource(R.string.action_add)
    Box {
        NavigationBar {
            Item(Tab.HOME)
            Item(Tab.MY_FRIDGE)
            Box(Modifier.weight(1f).align(Alignment.Bottom), contentAlignment = Alignment.BottomCenter) {
                Text(
                    add,
                    Modifier.padding(bottom = 16.dp).clearAndSetSemantics {},
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Item(Tab.HISTORY)
            Item(Tab.SETTINGS)
        }
        AnimatedVisibility(
            visible = addReady,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = -RAISE),
            enter = scaleIn(tween(Motion.ENTER_MILLIS, easing = Motion.standard)) + fadeIn(tween(Motion.ENTER_MILLIS)),
            exit = fadeOut(tween(Motion.EXIT_MILLIS)),
        ) {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(stringResource(R.string.add_food)) } },
                state = rememberTooltipState(),
            ) {
                FloatingActionButton(
                    onClick = onAdd,
                    modifier = Modifier.testTag("add_food"),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp, pressedElevation = 2.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.add_food))
                }
            }
        }
    }
}
