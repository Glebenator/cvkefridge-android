package com.cvke.fridge.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.BuildConfig
import com.cvke.fridge.R
import com.cvke.fridge.core.AppVersion
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.photo.ProductPhoto
import com.cvke.fridge.ui.theme.BrandSpinner
import com.cvke.fridge.ui.theme.BrandTile
import com.cvke.fridge.ui.theme.CvkeFridgeTheme
import com.cvke.fridge.ui.theme.Motion
import com.cvke.fridge.ui.theme.Size
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Home, the first screen: a greeting, a compact totals card, an interactive expiry calendar (month or week view with
 * freshness dots on days that have food expiring), and the agenda below it.
 *
 * By default, the agenda below the calendar shows the batches that need attention (expired and expiring soon) so
 * overdue items are never hidden on an earlier month. Tapping any day in the calendar focuses the agenda on all active
 * batches expiring on that day (including fresh future items). Tapping the same day again, or selecting "Needs
 * attention", returns to the default agenda.
 */
@Composable
fun HomeScreen(
    viewModel: FridgeViewModel,
    onViewAll: () -> Unit,
    onShowFreshness: (Freshness) -> Unit,
    onAddFood: () -> Unit,
    onScan: () -> Unit,
    onOpenFood: (Screen.Food) -> Unit,
    insets: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    val reminders by viewModel.reminderSettings.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val side = insets.horizontalPadding(16.dp)
    val ready = state as? FridgeUiState.Ready
    val content = ready?.content
    var about by rememberSaveable { mutableStateOf(false) }
    if (about) AboutSheet(onClose = { about = false })

    // Calendar UI state: preserved across tab switches and configuration changes.
    var selectedDateText by rememberSaveable { mutableStateOf<String?>(null) }
    var weekMode by rememberSaveable { mutableStateOf(true) }
    val today = ready?.today
    var anchorDateText by rememberSaveable { mutableStateOf(today?.text) }
    val anchor = anchorDateText?.let(CalendarDate::parse) ?: today
    val selectedDate = selectedDateText?.let(CalendarDate::parse)

    fun jumpToDate(date: CalendarDate, select: Boolean) {
        anchorDateText = date.text
        selectedDateText = if (select) date.text else null
    }

    Column(
        modifier.fillMaxSize().background(scheme.surface).verticalScroll(rememberScrollState()).testTag("home_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier
                .widthIn(max = Size.contentMax)
                .fillMaxWidth()
                // The space at the bottom keeps the content clear of the add button.
                .padding(top = insets.calculateTopPadding() + 16.dp, bottom = Size.addButtonsClearance)
                .padding(side),
        ) kitchen@ {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandTile(size = 52.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(greeting(), color = scheme.primary, style = MaterialTheme.typography.labelLarge)
                    Text(
                        stringResource(R.string.home_title),
                        Modifier.semantics { heading() },
                        color = scheme.onSurface,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }
                IconButton(onClick = { about = true }, Modifier.testTag("about_button")) {
                    Icon(
                        painterResource(R.drawable.ic_info),
                        contentDescription = stringResource(R.string.about),
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            if (content?.foodCount == 0) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(numberFormat()(content.foodCount), Modifier.testTag("total_items"), color = scheme.onSurfaceVariant)
                    Text(stringResource(R.string.home_empty_unit), color = scheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(36.dp))
                Card(
                    Modifier.fillMaxWidth().testTag("no_items"),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = scheme.primaryContainer),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(painterResource(R.drawable.food_fridge), null, Modifier.size(100.dp), tint = scheme.onPrimaryContainer)
                        Spacer(Modifier.height(20.dp))
                        Text(
                            stringResource(R.string.home_first_title),
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.home_first_body),
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(Modifier.height(24.dp))
                        Button(onScan, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("empty_scan")) {
                            Icon(painterResource(R.drawable.ic_barcode_scan), contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.action_scan_barcode))
                        }
                        TextButton(onAddFood, Modifier.fillMaxWidth().testTag("empty_add_food")) {
                            Text(stringResource(R.string.action_add_by_hand))
                        }
                    }
                }
                return@kitchen
            }
            TotalsCard(content, onShowFreshness)
            if (content?.sample == true) SampleNote(Modifier.padding(top = 16.dp))
            if (content != null && content.foodCount > 0 && today != null && anchor != null) {
                Spacer(Modifier.height(16.dp))
                ExpiryCalendarCard(
                    today = today,
                    anchor = anchor,
                    weekMode = weekMode,
                    selectedDate = selectedDate,
                    scheduled = content.scheduled,
                    onSelectDate = { tapped ->
                        if (tapped == selectedDate) {
                            selectedDateText = null
                        } else {
                            jumpToDate(tapped, select = true)
                        }
                    },
                    onStep = { delta ->
                        val next = if (weekMode) {
                            anchor.plusDays(7 * delta) ?: anchor
                        } else {
                            CalendarMonth.of(anchor).plusMonths(delta).firstDay()
                        }
                        jumpToDate(next, select = false)
                    },
                    onToday = { jumpToDate(today, select = false) },
                    onToggleMode = {
                        weekMode = !weekMode
                        anchorDateText = (selectedDate ?: if (weekMode) today else anchor).text
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
            if (state is FridgeUiState.LoadFailed) {
                LoadFailed(viewModel::load)
            } else if (selectedDate != null && content != null && content.foodCount > 0) {
                SelectedDayAgenda(
                    date = selectedDate,
                    batches = content.scheduled[selectedDate].orEmpty(),
                    nextDate = HomeCalendar.nextScheduledDate(selectedDate, content.scheduled),
                    photos = photos,
                    onOpenFood = onOpenFood,
                    onShowAttention = { selectedDateText = null },
                    onJumpNext = { next -> jumpToDate(next, select = true) },
                )
            } else {
                NeedsAttention(content, photos, onViewAll, onOpenFood, onUndated = { onShowFreshness(Freshness.NO_EXPIRY_DATE) })
            }
            // The offer is for a person with food that can expire. The permission question comes after "Turn on".
            val offer = reminders?.takeIf { !it.enabled && !it.offerDismissed && content?.foods?.any { row -> row.goodUntil != null } == true }
            if (offer != null) {
                NotificationAccessHost(
                    asked = offer.permissionAsked,
                    onAsked = viewModel::notificationPermissionAsked,
                    onTurnOn = { viewModel.setRemindersOn(on = true, fromOffer = true) },
                    // The person said no to the notifications. Home does not offer reminders again.
                    onNotAllowed = viewModel::dismissReminderOffer,
                ) { _, turnOn, _ ->
                    ReminderOffer(offer, onTurnOn = turnOn, onDismiss = viewModel::dismissReminderOffer, Modifier.padding(top = 16.dp))
                }
            }
        }
    }
}

/**
 * Interactive expiry calendar card: month or week grid with freshness dots on days that have active batches expiring.
 */
@Composable
private fun ExpiryCalendarCard(
    today: CalendarDate,
    anchor: CalendarDate,
    weekMode: Boolean,
    selectedDate: CalendarDate?,
    scheduled: Map<CalendarDate, List<CalendarBatch>>,
    onSelectDate: (CalendarDate) -> Unit,
    onStep: (delta: Int) -> Unit,
    onToday: () -> Unit,
    onToggleMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    val firstDayOfWeek = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val weekdays = remember(firstDayOfWeek) { HomeCalendar.weekdayOrder(firstDayOfWeek) }
    val month = CalendarMonth.of(anchor)
    val cells = remember(anchor, weekMode, firstDayOfWeek, today, scheduled) {
        if (weekMode) {
            HomeCalendar.weekCells(anchor, firstDayOfWeek, today, scheduled)
        } else {
            HomeCalendar.monthCells(month, firstDayOfWeek, today, scheduled)
        }
    }
    val monthTitle = remember(month, locale) { formatMonthYear(month, locale) }
    val onTodayView = if (weekMode) cells.any { it.isToday } else month == CalendarMonth.of(today)

    Card(
        modifier.fillMaxWidth().testTag("home_calendar"),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp)
                .animateContentSize(animationSpec = tween(Motion.ENTER_MILLIS, easing = Motion.standard)),
        ) {
            FlowRow(
                Modifier.fillMaxWidth().padding(start = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    monthTitle,
                    Modifier.semantics { heading() }.testTag("calendar_month_title"),
                    color = scheme.onSurface,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )
                FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
                    if (!onTodayView || selectedDate != null) {
                        TextButton(
                            onClick = onToday,
                            modifier = Modifier.testTag("calendar_today"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(stringResource(R.string.calendar_today))
                        }
                    }
                    TextButton(
                        onClick = onToggleMode,
                        modifier = Modifier.testTag("calendar_mode"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(stringResource(if (weekMode) R.string.calendar_month_view else R.string.calendar_week_view))
                    }
                    IconButton(onClick = { onStep(-1) }, Modifier.testTag("calendar_prev")) {
                        Icon(
                            painterResource(R.drawable.ic_chevron_left),
                            contentDescription = stringResource(if (weekMode) R.string.calendar_previous_week else R.string.calendar_previous_month),
                            tint = scheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onStep(1) }, Modifier.testTag("calendar_next")) {
                        Icon(
                            painterResource(R.drawable.ic_chevron_right),
                            contentDescription = stringResource(if (weekMode) R.string.calendar_next_week else R.string.calendar_next_month),
                            tint = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth()) {
                for (dayOfWeek in weekdays) {
                    Text(
                        dayOfWeek.getDisplayName(TextStyle.NARROW, locale),
                        Modifier.weight(1f),
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            val weeks = remember(cells) { cells.chunked(7) }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (week in weeks) {
                    Row(Modifier.fillMaxWidth()) {
                        for (cell in week) {
                            CalendarDayTile(
                                cell = cell,
                                isSelected = cell.date == selectedDate,
                                onClick = { onSelectDate(cell.date) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One tappable day cell in the calendar grid: day number, today/selected ring, and freshness dots below. */
@Composable
private fun CalendarDayTile(
    cell: CalendarDayCell,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val status = CvkeFridgeTheme.status
    val dots = cell.dotFreshnesses
    val dayColor = dots.firstOrNull()?.let { CvkeFridgeTheme.kitchen.freshness(it) }
    val dateLabel = longDateText(cell.date)
    val description = if (cell.batches.isEmpty()) {
        stringResource(R.string.calendar_day_empty_description, dateLabel)
    } else {
        pluralStringResource(R.plurals.calendar_day_description, cell.batches.size, dateLabel, cell.batches.size)
    }
    val textColor = when {
        isSelected -> scheme.onPrimary
        cell.isToday -> dayColor?.ink ?: scheme.onSurface
        dayColor != null && cell.inMonth -> dayColor.ink
        !cell.inMonth -> scheme.onSurfaceVariant.copy(alpha = 0.38f)
        else -> scheme.onSurface
    }
    val fontWeight = when {
        isSelected || cell.isToday || (cell.batches.isNotEmpty() && cell.inMonth) -> FontWeight.SemiBold
        else -> FontWeight.Normal
    }

    Column(
        modifier
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                selected = isSelected
            }
            .padding(vertical = 3.dp)
            .testTag("calendar_day_${cell.date.text}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .sizeIn(minWidth = 32.dp, minHeight = 32.dp)
                .clip(CircleShape)
                .then(
                    when {
                        isSelected -> Modifier.background(scheme.primary, CircleShape)
                        cell.isToday -> Modifier.background(dayColor?.fill ?: scheme.surface, CircleShape)
                            .border(1.5.dp, dayColor?.ink ?: scheme.primary, CircleShape)
                        dayColor != null && cell.inMonth -> Modifier.background(dayColor.fill, CircleShape)
                        else -> Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                numberFormat()(cell.date.day),
                color = textColor,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = fontWeight),
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(3.dp))
        Row(
            Modifier.height(6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (freshness in dots) {
                val baseColor = when (freshness) {
                    Freshness.EXPIRED -> scheme.error
                    Freshness.EXPIRING -> status.warning
                    Freshness.FRESH -> status.success
                    Freshness.NO_EXPIRY_DATE -> scheme.outline
                }
                Box(
                    Modifier
                        .size(5.dp)
                        .background(if (cell.inMonth) baseColor else baseColor.copy(alpha = 0.45f), CircleShape),
                )
            }
        }
    }
}

/** The agenda for one date that the person tapped on the calendar. */
@Composable
private fun SelectedDayAgenda(
    date: CalendarDate,
    batches: List<CalendarBatch>,
    nextDate: CalendarDate?,
    photos: Map<String, ProductPhoto>,
    onOpenFood: (Screen.Food) -> Unit,
    onShowAttention: () -> Unit,
    onJumpNext: (CalendarDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier) {
        FlowRow(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                longDateText(date),
                Modifier.semantics { heading() }.testTag("calendar_day_heading"),
                color = scheme.onSurface,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            TextButton(onShowAttention, Modifier.testTag("calendar_clear_day")) {
                Text(stringResource(R.string.attention_title))
            }
        }
        if (batches.isEmpty()) {
            Card(
                Modifier.fillMaxWidth().testTag("calendar_day_empty"),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(scheme.surfaceContainerLow, scheme.onSurfaceVariant),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.calendar_day_empty), style = MaterialTheme.typography.bodyLarge)
                    if (nextDate != null) {
                        OutlinedButton(
                            onClick = { onJumpNext(nextDate) },
                            modifier = Modifier.testTag("calendar_jump_next"),
                        ) {
                            ButtonLabel(R.drawable.ic_calendar, stringResource(R.string.calendar_jump_next, dateText(nextDate)))
                        }
                    }
                }
            }
        } else {
            AgendaBatchList(batches, photos, onOpenFood, "calendar_day_list") { batch -> "calendar_batch_${batch.id}" }
        }
    }
}

/** "Good morning" before 12:00, "Good afternoon" before 17:00, and then "Good evening", for the clock of the device. */
@Composable
private fun greeting(): String {
    var hour by remember { mutableIntStateOf(LocalTime.now().hour) }
    LifecycleResumeEffect(Unit) {
        hour = LocalTime.now().hour
        onPauseOrDispose {}
    }
    return stringResource(
        when {
            hour < 12 -> R.string.greeting_morning
            hour < 17 -> R.string.greeting_afternoon
            else -> R.string.greeting_evening
        },
    )
}

@Composable
private fun TotalsCard(content: InventoryContent?, onShowFreshness: (Freshness) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val colors = CvkeFridgeTheme.kitchen
    val wallpaper = CvkeFridgeTheme.usesWallpaper
    val number = numberFormat()
    val noValue = stringResource(R.string.hero_no_value)
    val action = stringResource(R.string.metric_show)

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth / LocalDensity.current.fontScale < 308.dp ||
            (content?.foodCount ?: 0) > 999

        @Composable
        fun Count(label: String, value: Int?, modifier: Modifier, filter: Freshness? = null) {
            val (background, ink) = when {
                value == null || value == 0 -> scheme.surfaceContainer to scheme.onSurface
                filter == Freshness.EXPIRING -> colors.apricot.strong to colors.apricot.ink
                filter == Freshness.EXPIRED -> colors.berry.strong to colors.berry.ink
                !wallpaper -> scheme.surfaceContainer to scheme.onSurface
                else -> scheme.primary to scheme.onPrimary
            }
            Column(
                modifier.clip(MaterialTheme.shapes.large).background(background)
                    .then(
                        if (filter != null && value != null) {
                            Modifier.clickable(role = Role.Button, onClickLabel = action) { onShowFreshness(filter) }
                        } else Modifier,
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        value?.let(number) ?: noValue,
                        (if (compact) Modifier else Modifier.weight(1f))
                            .then(if (filter == null) Modifier.testTag("total_items") else Modifier),
                        style = (if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium)
                            .copy(fontWeight = FontWeight.Bold),
                        color = ink,
                    )
                    if (compact) {
                        Text(label, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.labelLarge, color = ink)
                    }
                    if (filter == null && !compact && value != null && value < 100) {
                        Icon(painterResource(R.drawable.food_grocery_bag), null, Modifier.size(26.dp), tint = ink)
                    }
                    if (filter != null && value != null) {
                        Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(20.dp), tint = ink)
                    }
                }
                if (!compact) Text(label, style = MaterialTheme.typography.labelLarge, color = ink)
            }
        }

        val total = @Composable { m: Modifier -> Count(stringResource(R.string.hero_label), content?.foodCount, m) }
        val soon = @Composable { m: Modifier ->
            Count(stringResource(R.string.metric_expiring), content?.expiringCount, m.testTag("metric_expiring"), Freshness.EXPIRING)
        }
        val past = @Composable { m: Modifier ->
            Count(stringResource(R.string.metric_expired), content?.expiredCount, m.testTag("metric_expired"), Freshness.EXPIRED)
        }
        if (!compact) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val item = Modifier.weight(1f).fillMaxHeight()
                total(item)
                soon(item)
                past(item)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                total(Modifier.fillMaxWidth())
                soon(Modifier.fillMaxWidth())
                past(Modifier.fillMaxWidth())
            }
        }
    }
}

/** The group of the expired and the expiring batches, as full-width agenda cards. "View all" opens My Fridge. */
@Composable
private fun NeedsAttention(
    content: InventoryContent?,
    photos: Map<String, ProductPhoto>,
    onViewAll: () -> Unit,
    onOpenFood: (Screen.Food) -> Unit,
    onUndated: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier) {
        Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.attention_title),
                Modifier.weight(1f).semantics { heading() },
                color = scheme.onSurface,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            )
            TextButton(onViewAll, Modifier.testTag("view_all")) { Text(stringResource(R.string.attention_view_all)) }
        }
        val undated = content?.undatedCount ?: 0
        if (undated > 0) {
            TextButton(onUndated, Modifier.testTag("undated")) {
                Text(pluralStringResource(R.plurals.undated, undated, undated))
            }
        }
        val phase = when {
            content == null -> AttentionPhase.LOADING
            content.attention.isEmpty() && undated == 0 -> AttentionPhase.NONE
            else -> AttentionPhase.LIST
        }
        // The content comes in the place of the loading line with a fade. The cards and the numbers change at once.
        Crossfade(phase, animationSpec = tween(Motion.ENTER_MILLIS, easing = Motion.standard), label = "attention") { shown ->
            when (shown) {
                AttentionPhase.LOADING -> Notice(stringResource(R.string.loading), "loading") { BrandSpinner() }
                AttentionPhase.NONE -> Card(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("all_fresh"),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(scheme.secondaryContainer, scheme.onSecondaryContainer),
                ) {
                    Row(
                        Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, Modifier.size(32.dp))
                        Column {
                            Text(stringResource(R.string.attention_none_title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                pluralStringResource(
                                    R.plurals.attention_none_body,
                                    Freshness.expiringWithinDays,
                                    Freshness.expiringWithinDays,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                AttentionPhase.LIST -> AgendaBatchList(content?.attention.orEmpty(), photos, onOpenFood, "attention_list") { batch ->
                    "attention_${batch.id}"
                }
            }
        }
    }
}

@Composable
private fun AgendaBatchList(
    batches: List<AgendaBatch>,
    photos: Map<String, ProductPhoto>,
    onOpenFood: (Screen.Food) -> Unit,
    tag: String,
    batchTag: (AgendaBatch) -> String,
) {
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (batch in batches) {
            AgendaBatchCard(batch, photos[batch.productId], onOpenFood, Modifier.testTag(batchTag(batch)))
        }
    }
}
/** What the group of the batches that need attention shows. */
private enum class AttentionPhase { LOADING, NONE, LIST }

/**
 * Full-width calendar-agenda card for one batch: a freshness accent bar on the start edge, product photo/category tile,
 * name, quantity + optional storage area + category, and good-until status.
 */
@Composable
private fun AgendaBatchCard(
    batch: AgendaBatch,
    photo: ProductPhoto?,
    onOpenFood: (Screen.Food) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val statusIcon = when (batch.freshness) {
        Freshness.EXPIRED -> R.drawable.ic_alert_outline
        Freshness.EXPIRING -> R.drawable.ic_clock
        else -> R.drawable.ic_calendar
    }
    val separator = stringResource(R.string.meta_separator)
    val meta = listOfNotNull(
        quantityText(batch.quantity, batch.unit), batch.areaName, stringResource(batch.category.label()),
    ).joinToString(" $separator ")
    val accent = CvkeFridgeTheme.kitchen.freshness(batch.freshness)

    Card(
        onClick = { onOpenFood(Screen.Food(batch.productId, listOf(batch.id))) },
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(scheme.surfaceContainerLow, scheme.onSurface),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProductTile(photo, batch.category, batch.name, size = 56.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(batch.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    meta,
                    color = scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier.padding(top = 2.dp).background(accent.fill, MaterialTheme.shapes.small)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(statusIcon),
                        contentDescription = null,
                        Modifier.size(16.dp),
                        tint = accent.ink,
                    )
                    Text(
                        expiryText(batch.daysLeft, batch.goodUntil, batch.dateType),
                        color = accent.ink,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                Modifier.size(20.dp),
                tint = scheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatMonthYear(month: CalendarMonth, locale: Locale): String {
    val formatter = DateTimeFormatter.ofPattern("LLLL yyyy", locale)
    val raw = formatter.format(LocalDate.of(month.year, month.month, 1))
    return raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
}

/**
 * About: the icon and the name of the product, its version, and the maker. The maker is "Made by" with the cvke
 * letters, as the design system of the owner says. The sheet comes up from the bottom edge.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AboutSheet(onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val version = remember { AppVersion(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE).label }
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp).testTag("about"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BrandTile(size = 72.dp)
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.app_name),
                Modifier.semantics { heading() },
                color = scheme.onSurface,
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                stringResource(R.string.about_version, version),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(32.dp))
            Row(
                Modifier.semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.about_made_by),
                    color = scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                )
                Image(
                    painterResource(R.drawable.cvke_letters),
                    contentDescription = stringResource(R.string.about_maker),
                    Modifier.width(72.dp),
                )
            }
        }
    }
}
@Composable
private fun Notice(text: String, tag: String, modifier: Modifier = Modifier, leading: @Composable () -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    Card(
        modifier.fillMaxWidth().testTag(tag),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(scheme.surfaceContainerLow, scheme.onSurfaceVariant),
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
