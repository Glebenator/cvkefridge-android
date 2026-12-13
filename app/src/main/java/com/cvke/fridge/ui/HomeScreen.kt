package com.cvke.fridge.ui

import androidx.annotation.DrawableRes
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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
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
import com.cvke.fridge.BuildConfig
import com.cvke.fridge.R
import com.cvke.fridge.core.AppVersion
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.photo.ProductPhoto
import com.cvke.fridge.reminder.ReminderSettings
import com.cvke.fridge.ui.theme.BrandSpinner
import com.cvke.fridge.ui.theme.BrandTile
import com.cvke.fridge.ui.theme.CvkeFridgeTheme
import com.cvke.fridge.ui.theme.IconTile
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
 *
 * @param photos The photo of each product that has one.
 * @param reminders The reminder settings, or null before they are read.
 */
@Composable
fun HomeScreen(
    state: FridgeUiState,
    photos: Map<String, ProductPhoto>,
    onViewAll: () -> Unit,
    onShowFreshness: (Freshness) -> Unit,
    onAddFood: () -> Unit,
    onScan: () -> Unit,
    onOpenFood: (productId: String) -> Unit,
    onTryAgain: () -> Unit,
    reminders: ReminderSettings?,
    onTurnOnReminders: () -> Unit,
    onDismissReminderOffer: () -> Unit,
    onPermissionAsked: () -> Unit,
    insets: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val direction = LocalLayoutDirection.current
    val side = PaddingValues(
        start = insets.calculateStartPadding(direction) + 16.dp,
        end = insets.calculateEndPadding(direction) + 16.dp,
    )
    val ready = state as? FridgeUiState.Ready
    val content = ready?.content
    var about by rememberSaveable { mutableStateOf(false) }
    if (about) AboutSheet(onClose = { about = false })

    // Calendar UI state: preserved across tab switches and configuration changes.
    var selectedDateText by rememberSaveable { mutableStateOf<String?>(null) }
    var weekMode by rememberSaveable { mutableStateOf(false) }
    var monthYear by rememberSaveable { mutableIntStateOf(ready?.today?.year ?: 0) }
    var monthNum by rememberSaveable { mutableIntStateOf(ready?.today?.month ?: 0) }
    var weekAnchorText by rememberSaveable { mutableStateOf<String?>(null) }

    val today = ready?.today
    val displayedMonth = if (monthYear > 0 && monthNum in 1..12) {
        CalendarMonth(monthYear, monthNum)
    } else if (today != null) {
        CalendarMonth.of(today)
    } else {
        null
    }
    val weekAnchor = weekAnchorText?.let(CalendarDate::parse) ?: today
    val selectedDate = selectedDateText?.let(CalendarDate::parse)

    fun setMonth(month: CalendarMonth) {
        monthYear = month.year
        monthNum = month.month
    }

    fun jumpToDate(date: CalendarDate, select: Boolean) {
        setMonth(CalendarMonth.of(date))
        weekAnchorText = date.text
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
                .padding(top = insets.calculateTopPadding() + 24.dp, bottom = Size.addButtonsClearance)
                .padding(side),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(greeting(), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.home_title),
                        Modifier.semantics { heading() },
                        color = scheme.onSurface,
                        style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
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
            TotalsCard(content, onShowFreshness)
            if (content?.sample == true) SampleNote(Modifier.padding(top = 16.dp))
            // The offer is for a person with food that can expire. The permission question comes after "Turn on".
            val offer = reminders?.takeIf { !it.enabled && !it.offerDismissed && content?.foods?.any { row -> row.goodUntil != null } == true }
            if (offer != null) {
                NotificationAccessHost(
                    asked = offer.permissionAsked,
                    onAsked = onPermissionAsked,
                    onTurnOn = onTurnOnReminders,
                    // The person said no to the notifications. Home does not offer reminders again.
                    onNotAllowed = onDismissReminderOffer,
                ) { _, turnOn, _ ->
                    ReminderOffer(offer, onTurnOn = turnOn, onDismiss = onDismissReminderOffer, Modifier.padding(top = 16.dp))
                }
            }
            if (content != null && content.foodCount > 0 && today != null && displayedMonth != null && weekAnchor != null) {
                Spacer(Modifier.height(16.dp))
                ExpiryCalendarCard(
                    today = today,
                    month = displayedMonth,
                    weekAnchor = weekAnchor,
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
                    onPrevious = {
                        if (weekMode) {
                            val prev = weekAnchor.plusDays(-7) ?: weekAnchor
                            weekAnchorText = prev.text
                            setMonth(CalendarMonth.of(prev))
                        } else {
                            val prev = displayedMonth.plusMonths(-1)
                            setMonth(prev)
                            weekAnchorText = prev.firstDay().text
                        }
                    },
                    onNext = {
                        if (weekMode) {
                            val next = weekAnchor.plusDays(7) ?: weekAnchor
                            weekAnchorText = next.text
                            setMonth(CalendarMonth.of(next))
                        } else {
                            val next = displayedMonth.plusMonths(1)
                            setMonth(next)
                            weekAnchorText = next.firstDay().text
                        }
                    },
                    onToday = { jumpToDate(today, select = false) },
                    onToggleMode = {
                        val nextWeekMode = !weekMode
                        weekMode = nextWeekMode
                        if (nextWeekMode) {
                            val anchor = selectedDate ?: today
                            weekAnchorText = anchor.text
                            setMonth(CalendarMonth.of(anchor))
                        } else {
                            setMonth(CalendarMonth.of(selectedDate ?: weekAnchor))
                        }
                    },
                )
            }
            Spacer(Modifier.height(20.dp))
            if (state is FridgeUiState.LoadFailed) {
                LoadFailed(onTryAgain)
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
                NeedsAttention(content, photos, onViewAll, onAddFood, onScan, onOpenFood)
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
    month: CalendarMonth,
    weekAnchor: CalendarDate,
    weekMode: Boolean,
    selectedDate: CalendarDate?,
    scheduled: Map<CalendarDate, List<CalendarBatch>>,
    onSelectDate: (CalendarDate) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onToggleMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    val firstDayOfWeek = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val weekdays = remember(firstDayOfWeek) { HomeCalendar.weekdayOrder(firstDayOfWeek) }
    val cells = remember(month, weekAnchor, weekMode, firstDayOfWeek, today, scheduled) {
        if (weekMode) {
            HomeCalendar.weekCells(weekAnchor, firstDayOfWeek, today, scheduled)
        } else {
            HomeCalendar.monthCells(month, firstDayOfWeek, today, scheduled)
        }
    }
    val headerMonth = if (weekMode) CalendarMonth.of(weekAnchor) else month
    val monthTitle = remember(headerMonth, locale) { formatMonthYear(headerMonth, locale) }
    val onTodayView = if (weekMode) {
        cells.any { it.isToday }
    } else {
        month == CalendarMonth.of(today)
    }

    Card(
        modifier.fillMaxWidth().testTag("home_calendar"),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainer),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp)
                .animateContentSize(animationSpec = tween(Motion.ENTER_MILLIS, easing = Motion.standard)),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    monthTitle,
                    Modifier.weight(1f).semantics { heading() }.testTag("calendar_month_title"),
                    color = scheme.onSurface,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
                IconButton(onClick = onPrevious, Modifier.testTag("calendar_prev")) {
                    Icon(
                        painterResource(R.drawable.ic_chevron_left),
                        contentDescription = stringResource(if (weekMode) R.string.calendar_previous_week else R.string.calendar_previous_month),
                        tint = scheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onNext, Modifier.testTag("calendar_next")) {
                    Icon(
                        painterResource(R.drawable.ic_chevron_right),
                        contentDescription = stringResource(if (weekMode) R.string.calendar_next_week else R.string.calendar_next_month),
                        tint = scheme.onSurfaceVariant,
                    )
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
    val dateLabel = longDateText(cell.date)
    val description = if (cell.batches.isEmpty()) {
        stringResource(R.string.calendar_day_empty_description, dateLabel)
    } else {
        pluralStringResource(R.plurals.calendar_day_description, cell.batches.size, dateLabel, cell.batches.size)
    }
    val textColor = when {
        isSelected -> scheme.onPrimary
        cell.isToday -> scheme.primary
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
                .size(32.dp)
                .clip(CircleShape)
                .then(
                    when {
                        isSelected -> Modifier.background(scheme.primary, CircleShape)
                        cell.isToday -> Modifier.border(1.5.dp, scheme.primary, CircleShape)
                        else -> Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                cell.date.day.toString(),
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
            for (freshness in cell.dotFreshnesses) {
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
    onOpenFood: (productId: String) -> Unit,
    onShowAttention: () -> Unit,
    onJumpNext: (CalendarDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier) {
        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                longDateText(date),
                Modifier.weight(1f).semantics { heading() }.testTag("calendar_day_heading"),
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
                            Icon(painterResource(R.drawable.ic_calendar), contentDescription = null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.calendar_jump_next, dateText(nextDate)))
                        }
                    }
                }
            }
        } else {
            Column(
                Modifier.fillMaxWidth().testTag("calendar_day_list"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (batch in batches) {
                    AgendaBatchCard(
                        name = batch.name,
                        category = batch.category,
                        quantity = batch.quantity,
                        unit = batch.unit,
                        areaName = batch.areaName,
                        goodUntil = batch.goodUntil,
                        daysLeft = batch.daysLeft,
                        freshness = batch.freshness,
                        photo = photos[batch.productId],
                        onOpen = { onOpenFood(batch.productId) },
                        modifier = Modifier.testTag("calendar_batch_${batch.id}"),
                    )
                }
            }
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

/**
 * The card with the totals: the number of foods, and the numbers of expiring and expired batches. Each of the two
 * numbers of batches is a button when the inventory is loaded, and it looks like one (see [Metric]).
 */
@Composable
private fun TotalsCard(content: InventoryContent?, onShowFreshness: (Freshness) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val status = CvkeFridgeTheme.status
    val noValue = stringResource(R.string.hero_no_value)
    val number = numberFormat()
    Card(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainer),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 14.dp)) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.hero_label),
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        content?.let { number(it.foodCount) } ?: noValue,
                        Modifier.testTag("total_items"),
                        color = scheme.onSurface,
                        style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }
                // The icon of the product. It is the one place on Home with the signature gradient.
                BrandTile()
            }
            HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), color = scheme.outlineVariant)
            // The two numbers are side by side. With large text they do not fit, and the second is below the first.
            BoxWithConstraints {
                val sideBySide = maxWidth / LocalDensity.current.fontScale >= 264.dp
                val expiring = @Composable { item: Modifier ->
                    Metric(
                        R.drawable.ic_clock,
                        content?.let { number(it.expiringCount) } ?: noValue,
                        stringResource(R.string.metric_expiring),
                        status.warning,
                        status.warningContainer,
                        status.onWarningContainer,
                        enabled = content != null,
                        onClick = { onShowFreshness(Freshness.EXPIRING) },
                        item.testTag("metric_expiring"),
                    )
                }
                val expired = @Composable { item: Modifier ->
                    Metric(
                        R.drawable.ic_alert_outline,
                        content?.let { number(it.expiredCount) } ?: noValue,
                        stringResource(R.string.metric_expired),
                        scheme.error,
                        scheme.errorContainer,
                        scheme.onErrorContainer,
                        enabled = content != null,
                        onClick = { onShowFreshness(Freshness.EXPIRED) },
                        item.testTag("metric_expired"),
                    )
                }
                if (sideBySide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        expiring(Modifier.weight(1f))
                        expired(Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        expiring(Modifier.fillMaxWidth())
                        expired(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

/**
 * One number of the card with its name, as a button: a Material surface with its own tone and an arrow at the end, so
 * that the person can see that a tap opens something. A press shows the Material ripple. Screen readers hear the
 * number and the name as one button.
 */
@Composable
private fun Metric(
    @DrawableRes icon: Int,
    value: String,
    label: String,
    color: Color,
    container: Color,
    onContainer: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val action = stringResource(R.string.metric_show)
    Surface(
        onClick = onClick,
        modifier = modifier.semantics { onClick(label = action, action = null) },
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerHighest,
    ) {
        Row(
            Modifier.heightIn(min = 60.dp).padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(icon, container, onContainer)
            Column(Modifier.weight(1f)) {
                Text(value, color = color, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
                Text(label, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            }
            // The arrow is there when the number is loaded and the button works.
            if (enabled) {
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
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
    onAddFood: () -> Unit,
    onScan: () -> Unit,
    onOpenFood: (productId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier) {
        Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.attention_title),
                Modifier.weight(1f).semantics { heading() },
                color = scheme.onSurface,
                style = MaterialTheme.typography.titleLarge,
            )
            TextButton(onViewAll, Modifier.testTag("view_all")) { Text(stringResource(R.string.attention_view_all)) }
        }
        // "All fresh" is for food that is there. An inventory with no food says so.
        val phase = when {
            content == null -> AttentionPhase.LOADING
            content.foodCount == 0 -> AttentionPhase.NO_ITEMS
            content.attention.isEmpty() -> AttentionPhase.ALL_FRESH
            else -> AttentionPhase.LIST
        }
        // The content comes in the place of the loading line with a fade. The cards and the numbers change at once.
        Crossfade(phase, animationSpec = tween(Motion.ENTER_MILLIS, easing = Motion.standard), label = "attention") { shown ->
            when (shown) {
                AttentionPhase.LOADING -> Notice(stringResource(R.string.loading), "loading") { BrandSpinner() }
                AttentionPhase.NO_ITEMS ->
                    EmptyState(stringResource(R.string.no_items), "no_items") { AddFoodButtons(onScan, onAddFood) }
                AttentionPhase.ALL_FRESH -> Card(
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
                AttentionPhase.LIST -> {
                    Column(
                        Modifier.fillMaxWidth().testTag("attention_list"),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        content?.attention.orEmpty().forEach { batch ->
                            AgendaBatchCard(
                                name = batch.name,
                                category = batch.category,
                                quantity = batch.quantity,
                                unit = batch.unit,
                                areaName = null,
                                goodUntil = batch.goodUntil,
                                daysLeft = batch.daysLeft,
                                freshness = batch.freshness,
                                photo = photos[batch.productId],
                                onOpen = { onOpenFood(batch.productId) },
                                modifier = Modifier.testTag("attention_${batch.id}"),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** What the group of the batches that need attention shows. */
private enum class AttentionPhase { LOADING, NO_ITEMS, ALL_FRESH, LIST }

/**
 * Full-width calendar-agenda card for one batch: a freshness accent bar on the start edge, product photo/category tile,
 * name, quantity + optional storage area + category, and good-until status.
 */
@Composable
private fun AgendaBatchCard(
    name: String,
    category: com.cvke.fridge.core.Category,
    quantity: Long,
    unit: com.cvke.fridge.core.MeasureUnit?,
    areaName: String?,
    goodUntil: com.cvke.fridge.core.GoodUntil,
    daysLeft: Int,
    freshness: Freshness,
    photo: ProductPhoto?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val status = CvkeFridgeTheme.status
    val container: Color
    val onContainer: Color
    val accent: Color
    val statusIcon: Int
    when (freshness) {
        Freshness.EXPIRED -> {
            container = scheme.errorContainer
            onContainer = scheme.onErrorContainer
            accent = scheme.error
            statusIcon = R.drawable.ic_alert
        }
        Freshness.EXPIRING -> {
            container = status.warningContainer
            onContainer = status.onWarningContainer
            accent = status.warning
            statusIcon = R.drawable.ic_clock
        }
        else -> {
            container = scheme.surfaceContainerLow
            onContainer = scheme.onSurface
            accent = status.success
            statusIcon = R.drawable.ic_calendar
        }
    }
    val separator = stringResource(R.string.meta_separator)
    val meta = buildString {
        append(quantityText(quantity, unit))
        if (areaName != null) {
            append(" $separator ")
            append(areaName)
        }
        append(" $separator ")
        append(stringResource(category.label()))
    }
    val statusTint = if (freshness == Freshness.FRESH) status.success else onContainer

    Card(
        onClick = onOpen,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(container, onContainer),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(start = 10.dp, top = 12.dp, bottom = 12.dp, end = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accent, RoundedCornerShape(2.dp)),
            )
            ProductTile(photo, category, onContainer.copy(alpha = 0.1f), onContainer)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    meta,
                    color = onContainer.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier.padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(statusIcon),
                        contentDescription = null,
                        Modifier.size(16.dp),
                        tint = statusTint,
                    )
                    Text(
                        expiryText(daysLeft, goodUntil),
                        color = statusTint,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                Modifier.size(20.dp),
                tint = onContainer.copy(alpha = 0.6f),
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

/** One line in the place of the cards: the inventory loads, or it has no food. */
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
