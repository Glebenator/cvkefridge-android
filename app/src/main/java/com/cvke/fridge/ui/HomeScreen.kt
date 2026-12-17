package com.cvke.fridge.ui

import android.text.format.DateFormat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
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
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.cvke.fridge.BuildConfig
import com.cvke.fridge.R
import com.cvke.fridge.core.AppVersion
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.TakeRequest
import com.cvke.fridge.inventory.withoutDialog
import com.cvke.fridge.photo.ProductPhoto
import com.cvke.fridge.reminder.ReminderSettings
import com.cvke.fridge.ui.theme.BrandTile
import com.cvke.fridge.ui.theme.CvkeFridgeTheme
import com.cvke.fridge.ui.theme.Motion
import com.cvke.fridge.ui.theme.Size
import com.cvke.fridge.ui.theme.fadingEdges
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.floor

/**
 * Home, the first screen: a calm, card-free editorial layout with a compact header and inline status summary, a
 * frameless 7-day calendar strip directly on the surface, and flat urgency groups aligned with [Freshness]
 * (Expired, Expiring, Later this week) with quiet one-tap actions.
 *
 * Tapping any day on the week strip filters the list below instantly with no animation (ADR 0006); tapping it again
 * (or "Show all") returns to the full urgency groups. Only expired food sits on [CvkeFridgeTheme.status.expiredSurface]
 * so safety warnings stand out without turning the whole screen into stacked cards.
 *
 * @param photos The photo of each product that has one.
 * @param onShowFreshness Opens My Fridge filtered to expired or expiring food.
 * @param onPerform Records "Used" or "Thrown away" for a batch that needs attention.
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
    onPerform: (InventoryAction) -> Unit,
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
    val stripSide = PaddingValues(
        start = insets.calculateStartPadding(direction) + 8.dp,
        end = insets.calculateEndPadding(direction) + 8.dp,
    )
    val ready = state as? FridgeUiState.Ready
    val content = ready?.content
    var about by rememberSaveable { mutableStateOf(false) }
    if (about) AboutSheet(onClose = { about = false })
    var taking by rememberSaveable(stateSaver = TakeRequestSaver) { mutableStateOf(null) }
    taking?.let { request -> if (ready != null) TakeDialog(request, ready.inventory, ready.foods, onPerform, onDismiss = { taking = null }) }
    fun takeBatch(batch: AttentionBatch, outcome: Outcome) {
        if (outcome == Outcome.THROWN_AWAY && batch.freshness == Freshness.EXPIRED) {
            // An expired batch is thrown away as a whole with one tap.
            onPerform(InventoryAction.Take(batch.productId, listOf(batch.id), batch.quantity, outcome))
        } else {
            val request = TakeRequest(batch.productId, listOf(batch.id), outcome)
            val action = ready?.let { request.withoutDialog(it.inventory, it.foods) }
            if (action != null) onPerform(action) else taking = request
        }
    }

    Column(
        modifier.fillMaxSize().background(scheme.surface).verticalScroll(rememberScrollState()).testTag("home_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier
                .widthIn(max = Size.contentMax)
                .fillMaxWidth()
                // The space at the bottom keeps the content clear of the raised add button.
                .padding(top = insets.calculateTopPadding() + 20.dp, bottom = Size.addButtonsClearance),
        ) {
            Column(Modifier.padding(side)) {
                HomeHeader(content, onViewAll, onShowFreshness, onAbout = { about = true })
                if (content?.sample == true) SampleNote(Modifier.padding(top = 12.dp))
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
                        ReminderOffer(offer, onTurnOn = turnOn, onDismiss = onDismissReminderOffer, Modifier.padding(top = 8.dp))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            if (state is FridgeUiState.LoadFailed) {
                LoadFailed(onTryAgain, Modifier.padding(side))
            } else {
                ThisWeekBody(content, photos, onViewAll, onAddFood, onScan, onOpenFood, ::takeBatch, side, stripSide)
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
 * Uncontained header: the product icon (the one place on Home with the signature gradient), greeting and title, the
 * About button, and a quiet inline summary line ("12 items · 1 expired · 3 expiring") with 48 dp touch targets.
 */
@Composable
private fun HomeHeader(
    content: InventoryContent?,
    onViewAll: () -> Unit,
    onShowFreshness: (Freshness) -> Unit,
    onAbout: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val status = CvkeFridgeTheme.status
    val number = numberFormat()
    val noValue = stringResource(R.string.hero_no_value)
    val sep = stringResource(R.string.meta_separator)

    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            BrandTile(size = 42.dp)
            Column(Modifier.weight(1f)) {
                Text(greeting(), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Text(
                    stringResource(R.string.home_title),
                    Modifier.semantics { heading() },
                    color = scheme.onSurface,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onAbout, Modifier.testTag("about_button")) {
                Icon(
                    painterResource(R.drawable.ic_info),
                    contentDescription = stringResource(R.string.about),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.Center,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            InlineStatLink(
                value = content?.let { number(it.foodCount) } ?: noValue,
                label = content?.let { pluralStringResource(R.plurals.home_items_unit, it.foodCount) },
                tone = scheme.onSurfaceVariant,
                emphasize = false,
                enabled = content != null,
                onClick = onViewAll,
                modifier = Modifier.testTag("total_items"),
            )
            if (content != null && content.foodCount > 0) {
                Text(sep, Modifier.clearAndSetSemantics {}, color = scheme.outline, style = MaterialTheme.typography.bodyMedium)
                InlineStatLink(
                    value = number(content.expiredCount),
                    label = pluralStringResource(R.plurals.home_stat_expired, content.expiredCount),
                    tone = if (content.expiredCount > 0) scheme.error else scheme.onSurfaceVariant,
                    emphasize = content.expiredCount > 0,
                    enabled = true,
                    onClick = { onShowFreshness(Freshness.EXPIRED) },
                    modifier = Modifier.testTag("metric_expired"),
                )
                Text(sep, Modifier.clearAndSetSemantics {}, color = scheme.outline, style = MaterialTheme.typography.bodyMedium)
                InlineStatLink(
                    value = number(content.expiringCount),
                    label = pluralStringResource(R.plurals.home_stat_expiring, content.expiringCount),
                    tone = if (content.expiringCount > 0) status.warning else scheme.onSurfaceVariant,
                    emphasize = content.expiringCount > 0,
                    enabled = true,
                    onClick = { onShowFreshness(Freshness.EXPIRING) },
                    modifier = Modifier.testTag("metric_expiring"),
                )
            }
        }
    }
}

/** Quiet inline clickable text metric ("12 items", "1 expired", "3 expiring") with a 48 dp touch target. */
@Composable
private fun InlineStatLink(
    value: String,
    label: String?,
    tone: Color,
    emphasize: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val action = stringResource(R.string.metric_show)
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { onClick(label = action, action = null) }
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            value,
            color = tone,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (emphasize) FontWeight.SemiBold else FontWeight.Medium),
        )
        if (label != null) {
            Text(
                label,
                color = tone,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (emphasize) FontWeight.SemiBold else FontWeight.Normal),
            )
        }
    }
}

/** What the main body of Home shows. */
private enum class HomePhase { LOADING, NO_ITEMS, READY }

/** Loading, empty state, or the frameless 7-day calendar overview + editorial urgency list. */
@Composable
private fun ThisWeekBody(
    content: InventoryContent?,
    photos: Map<String, ProductPhoto>,
    onViewAll: () -> Unit,
    onAddFood: () -> Unit,
    onScan: () -> Unit,
    onOpenFood: (productId: String) -> Unit,
    onTakeBatch: (AttentionBatch, Outcome) -> Unit,
    side: PaddingValues,
    stripSide: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val phase = when {
        content == null -> HomePhase.LOADING
        content.foodCount == 0 -> HomePhase.NO_ITEMS
        else -> HomePhase.READY
    }
    Crossfade(phase, modifier = modifier, animationSpec = tween(Motion.ENTER_MILLIS, easing = Motion.standard), label = "home_phase") { shown ->
        when (shown) {
            HomePhase.LOADING -> LoadingState(Modifier.padding(side))
            HomePhase.NO_ITEMS ->
                EmptyState(stringResource(R.string.no_items), "no_items", Modifier.padding(side)) { AddFoodButtons(onScan, onAddFood) }
            HomePhase.READY -> if (content != null) {
                WeekOverviewAndList(content, photos, onViewAll, onOpenFood, onTakeBatch, side, stripSide)
            }
        }
    }
}

/** One calendar day of the 7-day week overview. */
private data class CalendarDay(val offset: Int, val date: LocalDate, val batches: List<AttentionBatch>)

/**
 * Frameless 7-day calendar strip directly on the surface, a hairline divider, and the flat urgency list (or selected
 * day) underneath. Selection stores the ISO calendar date so it stays accurate across midnight, and day filtering has
 * no motion (ADR 0006).
 */
@Composable
private fun WeekOverviewAndList(
    content: InventoryContent,
    photos: Map<String, ProductPhoto>,
    onViewAll: () -> Unit,
    onOpenFood: (productId: String) -> Unit,
    onTakeBatch: (AttentionBatch, Outcome) -> Unit,
    side: PaddingValues,
    stripSide: PaddingValues,
) {
    val scheme = MaterialTheme.colorScheme
    val today = remember(content.today) { content.today.let { LocalDate.of(it.year, it.month, it.day) } }
    val days = remember(content.attention, today) {
        (0..InventoryContent.WEEK_LAST_DAY).map { offset ->
            CalendarDay(offset, today.plusDays(offset.toLong()), content.attention.filter { it.daysLeft == offset })
        }
    }
    var selectedDate by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedDay = days.firstOrNull { it.date.toString() == selectedDate }

    Column {
        Row(
            Modifier.padding(side).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                weekRangeLabel(days.first().date, days.last().date),
                Modifier.weight(1f).semantics { heading() },
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            )
            if (selectedDay != null) {
                TextButton(onClick = { selectedDate = null }, Modifier.testTag("week_clear_day")) {
                    Text(stringResource(R.string.week_show_all_week))
                }
            } else {
                TextButton(onClick = onViewAll, Modifier.testTag("view_all")) {
                    Text(stringResource(R.string.attention_view_all))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        FramelessWeekStrip(
            days = days,
            selectedDate = selectedDay?.date,
            onSelect = { date ->
                val text = date.toString()
                selectedDate = if (selectedDate == text) null else text
            },
            side = stripSide,
        )
        EditorialDivider(Modifier.padding(side).padding(top = 12.dp, bottom = 16.dp))
        Column(Modifier.padding(side)) {
            if (selectedDay != null) {
                SelectedDaySection(selectedDay, photos, onOpenFood, onTakeBatch)
            } else if (content.attention.isEmpty()) {
                AllFreshNotice()
            } else {
                EditorialUrgencyList(content.attention, photos, onOpenFood, onTakeBatch)
            }
        }
    }
}

/**
 * Frameless 7-day calendar strip directly on `surface`: weekday name, day-of-month number (with a primary circle on
 * today), and up to 3 quiet indicator dots underneath days with expiring food. Uses 8 dp side padding and 0 dp gap so
 * all 7 cells fit at 48 dp+ on 360 dp phones without scrolling at normal font scale, and scrolls with fading edges at
 * large text scales.
 */
@Composable
private fun FramelessWeekStrip(
    days: List<CalendarDay>,
    selectedDate: LocalDate?,
    onSelect: (LocalDate) -> Unit,
    side: PaddingValues,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val direction = LocalLayoutDirection.current
        val room = maxWidth - side.calculateStartPadding(direction) - side.calculateEndPadding(direction)
        val smallest = 48.dp * maxOf(1f, LocalDensity.current.fontScale)
        val cell = maxOf(floor((room / days.size).value).dp, smallest)
        val scroll = rememberScrollState()
        Row(
            Modifier
                .fadingEdges(scroll, MaterialTheme.colorScheme.surface)
                .horizontalScroll(scroll)
                .padding(side)
                .selectableGroup()
                .testTag("week_strip"),
        ) {
            days.forEach { day ->
                FramelessDayCell(day, selected = day.date == selectedDate, onClick = { onSelect(day.date) }, Modifier.width(cell))
            }
        }
    }
}

@Composable
private fun FramelessDayCell(day: CalendarDay, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val status = CvkeFridgeTheme.status
    val locale = LocalConfiguration.current.locales[0]
    val count = day.batches.size
    val isToday = day.offset == 0
    val weekdayShort = remember(day.date, locale) { day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) }
    val countText = pluralStringResource(R.plurals.week_items, count, count)
    val description = stringResource(R.string.week_day_description, dayFullLabel(day), countText)
    val shape = MaterialTheme.shapes.medium
    val number = numberFormat()
    val dotColor = if (day.offset <= Freshness.expiringWithinDays) status.warning else scheme.outline

    Column(
        modifier
            .heightIn(min = 68.dp)
            .clip(shape)
            .background(if (selected) scheme.secondaryContainer else Color.Transparent)
            .selectable(selected, onClick = onClick, role = Role.Tab)
            .clearAndSetSemantics {
                contentDescription = description
                this.selected = selected
                role = Role.Tab
                onClick { onClick(); true }
                testTag = "day_${day.offset}"
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(
            weekdayShort,
            color = when {
                selected -> scheme.onSecondaryContainer
                isToday -> scheme.primary
                else -> scheme.onSurfaceVariant
            },
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (isToday || selected) FontWeight.Bold else FontWeight.Medium),
            maxLines = 1,
        )
        Box(
            Modifier
                .sizeIn(minWidth = 30.dp, minHeight = 30.dp)
                .clip(CircleShape)
                .background(if (isToday) scheme.primary else Color.Transparent)
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                number(day.date.dayOfMonth),
                color = when {
                    isToday -> scheme.onPrimary
                    selected -> scheme.onSecondaryContainer
                    else -> scheme.onSurface
                },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = if (isToday || selected) FontWeight.Bold else FontWeight.SemiBold),
                maxLines = 1,
            )
        }
        Row(
            Modifier.height(6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(minOf(count, 3)) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(dotColor))
            }
        }
    }
}

/**
 * Card-free editorial urgency list aligned with [Freshness]: Expired items sit on [CvkeFridgeTheme.status.expiredSurface],
 * Expiring items (0..[Freshness.expiringWithinDays] days) sit directly on `surface`, and Later this week (days after
 * that) sit below with optional collapse.
 */
@Composable
private fun EditorialUrgencyList(
    attention: List<AttentionBatch>,
    photos: Map<String, ProductPhoto>,
    onOpenFood: (productId: String) -> Unit,
    onTakeBatch: (AttentionBatch, Outcome) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val status = CvkeFridgeTheme.status
    val expired = remember(attention) { attention.filter { it.freshness == Freshness.EXPIRED } }
    val expiring = remember(attention) { attention.filter { it.freshness == Freshness.EXPIRING } }
    val later = remember(attention) { attention.filter { it.freshness != Freshness.EXPIRED && it.freshness != Freshness.EXPIRING } }
    val leadingWidth = if (attention.any { photos[it.productId] != null }) 34.dp else 18.dp
    var expandLater by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.testTag("attention_list"), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (expired.isNotEmpty()) {
            Surface(
                Modifier.fillMaxWidth().testTag("bucket_past_date"),
                shape = MaterialTheme.shapes.large,
                color = status.expiredSurface,
            ) {
                Column(Modifier.padding(top = 10.dp, bottom = 4.dp)) {
                    EditorialSectionHeader(
                        stringResource(R.string.bucket_expired),
                        Modifier.padding(start = 12.dp, bottom = 2.dp),
                        color = scheme.error,
                    )
                    expired.forEachIndexed { index, batch ->
                        if (index > 0) EditorialDivider(Modifier.padding(horizontal = 12.dp))
                        EditorialRow(
                            batch = batch,
                            photo = photos[batch.productId],
                            leadingWidth = leadingWidth,
                            showExpiry = true,
                            onOpen = { onOpenFood(batch.productId) },
                            onTakeBatch = onTakeBatch,
                        )
                    }
                }
            }
        }
        if (expiring.isNotEmpty()) {
            Column(Modifier.testTag("bucket_expiring")) {
                EditorialSectionHeader(
                    stringResource(R.string.bucket_expiring),
                    Modifier.padding(start = 12.dp, bottom = 4.dp),
                    color = status.warning,
                )
                expiring.forEachIndexed { index, batch ->
                    if (index > 0) EditorialDivider(Modifier.padding(horizontal = 12.dp))
                    EditorialRow(
                        batch = batch,
                        photo = photos[batch.productId],
                        leadingWidth = leadingWidth,
                        showExpiry = true,
                        onOpen = { onOpenFood(batch.productId) },
                        onTakeBatch = onTakeBatch,
                    )
                }
            }
        }
        if (later.isNotEmpty()) {
            val collapsible = later.size > LATER_COLLAPSE_THRESHOLD
            val shown = if (!collapsible || expandLater) later else later.take(LATER_PREVIEW_ROWS)
            Column(
                Modifier
                    .animateContentSize(tween(Motion.ENTER_MILLIS, easing = Motion.standard))
                    .testTag("bucket_later"),
            ) {
                EditorialSectionHeader(
                    stringResource(R.string.bucket_later_this_week),
                    Modifier.padding(start = 12.dp, bottom = 4.dp),
                    color = scheme.onSurfaceVariant,
                )
                shown.forEachIndexed { index, batch ->
                    if (index > 0) EditorialDivider(Modifier.padding(horizontal = 12.dp))
                    EditorialRow(
                        batch = batch,
                        photo = photos[batch.productId],
                        leadingWidth = leadingWidth,
                        showExpiry = true,
                        onOpen = { onOpenFood(batch.productId) },
                        onTakeBatch = onTakeBatch,
                    )
                }
                if (collapsible) {
                    TextButton(
                        onClick = { expandLater = !expandLater },
                        Modifier.padding(start = 2.dp).testTag("show_all"),
                    ) {
                        Text(
                            if (expandLater) {
                                stringResource(R.string.bucket_show_fewer)
                            } else {
                                pluralStringResource(R.plurals.bucket_show_all_later, later.size, later.size)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Flat section shown when a single calendar day is selected. */
@Composable
private fun SelectedDaySection(
    day: CalendarDay,
    photos: Map<String, ProductPhoto>,
    onOpenFood: (productId: String) -> Unit,
    onTakeBatch: (AttentionBatch, Outcome) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val status = CvkeFridgeTheme.status
    val isWarn = day.offset <= Freshness.expiringWithinDays

    Column(Modifier.fillMaxWidth().testTag("day_batches")) {
        EditorialSectionHeader(
            dayFullLabel(day),
            Modifier.padding(start = 12.dp, bottom = 4.dp),
            color = if (isWarn && day.batches.isNotEmpty()) status.warning else scheme.onSurfaceVariant,
        )
        if (day.batches.isEmpty()) {
            Text(
                if (day.offset == 0) {
                    stringResource(R.string.week_nothing_today)
                } else {
                    stringResource(R.string.week_nothing, dayNameOnly(day.date))
                },
                Modifier.padding(start = 12.dp, top = 8.dp),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            val leadingWidth = if (day.batches.any { photos[it.productId] != null }) 34.dp else 18.dp
            day.batches.forEachIndexed { index, batch ->
                if (index > 0) EditorialDivider(Modifier.padding(horizontal = 12.dp))
                EditorialRow(
                    batch = batch,
                    photo = photos[batch.productId],
                    leadingWidth = leadingWidth,
                    // The day heading already states when it expires; show text only when estimated.
                    showExpiry = batch.goodUntil.source.isEstimate,
                    onOpen = { onOpenFood(batch.productId) },
                    onTakeBatch = onTakeBatch,
                )
            }
        }
    }
}

/**
 * One flat editorial batch row, styled strictly from [batch.freshness]: an alert icon for expired items, a status dot
 * (or product photo when added) for upcoming items, food name, quantity and expiry text, and a quiet action button
 * ("Thrown away" pill for expired items, outlined check circle with tooltip for upcoming items). All rows share the
 * same horizontal inset so text columns align across expired and upcoming groups.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorialRow(
    batch: AttentionBatch,
    photo: ProductPhoto?,
    leadingWidth: Dp,
    showExpiry: Boolean,
    onOpen: () -> Unit,
    onTakeBatch: (AttentionBatch, Outcome) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val status = CvkeFridgeTheme.status
    val expired = batch.freshness == Freshness.EXPIRED
    val expiring = batch.freshness == Freshness.EXPIRING
    val likely = if (expired) Outcome.THROWN_AWAY else Outcome.USED
    val usedLabel = stringResource(R.string.action_used)
    val thrownAwayLabel = stringResource(R.string.action_thrown_away)
    fun take(outcome: Outcome) = onTakeBatch(batch, outcome)

    val dotColor = when (batch.freshness) {
        Freshness.EXPIRED -> scheme.error
        Freshness.EXPIRING -> status.warning
        Freshness.FRESH, Freshness.NO_EXPIRY_DATE -> scheme.outlineVariant
    }
    val expiryTone = when (batch.freshness) {
        Freshness.EXPIRED, Freshness.EXPIRING -> freshnessColor(batch.freshness)
        Freshness.FRESH, Freshness.NO_EXPIRY_DATE -> scheme.onSurfaceVariant
    }
    val separator = stringResource(R.string.meta_separator)
    val quantity = quantityText(batch.quantity, batch.unit)
    val expiry = if (showExpiry) expiryText(batch.daysLeft, batch.goodUntil) else null
    val stacked = LocalDensity.current.fontScale >= STACKED_FONT_SCALE

    val actionButton = @Composable {
        if (expired) {
            OutlinedButton(
                onClick = { take(likely) },
                Modifier.clearAndSetSemantics { testTag = "take_${batch.id}" },
                border = BorderStroke(1.dp, scheme.error.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
            ) { Text(thrownAwayLabel) }
        } else {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(stringResource(R.string.home_mark_used)) } },
                state = rememberTooltipState(),
            ) {
                OutlinedIconButton(
                    onClick = { take(likely) },
                    Modifier.clearAndSetSemantics { testTag = "take_${batch.id}" },
                    border = BorderStroke(1.5.dp, scheme.outlineVariant),
                    colors = IconButtonDefaults.outlinedIconButtonColors(contentColor = scheme.onSurfaceVariant),
                ) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(18.dp))
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .semantics(mergeDescendants = true) {
                val used = CustomAccessibilityAction(usedLabel) { take(Outcome.USED); true }
                val thrownAway = CustomAccessibilityAction(thrownAwayLabel) { take(Outcome.THROWN_AWAY); true }
                customActions = if (expired) listOf(thrownAway, used) else listOf(used, thrownAway)
            }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("attention_${batch.id}"),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(leadingWidth), contentAlignment = Alignment.Center) {
                if (photo != null) {
                    ProductTile(photo, batch.category, scheme.surfaceContainerHigh, scheme.onSurfaceVariant, size = 34.dp)
                } else if (expired) {
                    Icon(painterResource(R.drawable.ic_alert_outline), contentDescription = null, Modifier.size(18.dp), tint = scheme.error)
                } else {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor))
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    batch.name,
                    color = scheme.onSurface,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (expired && photo != null) {
                        Icon(painterResource(R.drawable.ic_alert_outline), contentDescription = null, Modifier.size(14.dp), tint = scheme.error)
                    }
                    Text(
                        buildAnnotatedString {
                            append(quantity)
                            if (expiry != null) {
                                append(" $separator ")
                                withStyle(SpanStyle(color = expiryTone, fontWeight = if (expired || expiring) FontWeight.Medium else FontWeight.Normal)) {
                                    append(expiry)
                                }
                            } else {
                                append(" $separator ${stringResource(batch.category.label())}")
                            }
                        },
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (!stacked) actionButton()
        }
        if (stacked) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) { actionButton() }
        }
    }
}

/** Calm unboxed notice shown below the calendar when nothing expires in the next week. */
@Composable
private fun AllFreshNotice() {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .semantics(mergeDescendants = true) {}
            .testTag("all_fresh"),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_check_circle),
            contentDescription = null,
            Modifier.size(28.dp),
            tint = CvkeFridgeTheme.status.success,
        )
        Column {
            Text(
                stringResource(R.string.attention_none_title),
                color = scheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                pluralStringResource(
                    R.plurals.attention_none_body,
                    InventoryContent.WEEK_LAST_DAY,
                    InventoryContent.WEEK_LAST_DAY,
                ),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Volatile
private var shortMonthDayFormat: Pair<Locale, DateTimeFormatter>? = null

private fun shortMonthDayFormatter(locale: Locale): DateTimeFormatter {
    val cached = shortMonthDayFormat
    if (cached != null && cached.first == locale) return cached.second
    val pattern = DateFormat.getBestDateTimePattern(locale, "MMMd")
    return DateTimeFormatter.ofPattern(pattern, locale).also { shortMonthDayFormat = locale to it }
}

/** Locale-correct short month and day, for example "Nov 20" or "20 Nov" depending on locale. */
@Composable
private fun shortMonthDay(date: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(date, locale) {
        date.format(shortMonthDayFormatter(locale))
    }
}

/** Locale-aware week date range using a string template. */
@Composable
private fun weekRangeLabel(start: LocalDate, end: LocalDate): String =
    stringResource(R.string.week_range, shortMonthDay(start), shortMonthDay(end))

/** Full readable label for a selected day: "Today, Nov 20", "Tomorrow, Nov 21", or "Monday, Nov 23". */
@Composable
private fun dayFullLabel(day: CalendarDay): String {
    val name = when (day.offset) {
        0 -> stringResource(R.string.week_today)
        1 -> stringResource(R.string.week_tomorrow)
        else -> dayNameOnly(day.date)
    }
    return stringResource(R.string.week_day_full, name, shortMonthDay(day.date))
}

@Composable
private fun dayNameOnly(date: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(date, locale) { date.dayOfWeek.getDisplayName(TextStyle.FULL, locale) }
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

/** Number of preview rows shown in "Later this week" before expanding. */
private const val LATER_PREVIEW_ROWS = 2

/** Collapse "Later this week" only when there are more than this many rows. */
private const val LATER_COLLAPSE_THRESHOLD = 2

/** From this font scale, secondary controls wrap below primary text. */
private const val STACKED_FONT_SCALE = 1.3f
