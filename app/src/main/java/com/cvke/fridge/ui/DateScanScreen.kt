package com.cvke.fridge.ui

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.inventory.DateCandidate
import com.cvke.fridge.inventory.DateKind
import com.cvke.fridge.inventory.DateOrder
import com.cvke.fridge.inventory.PrintedDates
import com.cvke.fridge.inventory.ScannedDate
import com.cvke.fridge.scan.DateFrameReader
import com.cvke.fridge.scan.ScanCamera
import com.cvke.fridge.scan.ScanDebouncer
import com.cvke.fridge.scan.ScanRead
import com.cvke.fridge.scan.deviceToday
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import android.util.Size as PixelSize
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * The date scanner. The camera reads the text near the printed date, the phone recognises the text with the model in
 * the app, and [PrintedDates] finds the dates in it. Nothing leaves the phone, and the app keeps no picture.
 *
 * The scan never saves by itself. When the same dates come in two reads, the camera stops and the panel shows the
 * date as a question: "Is this the date on the package?", with the text that the camera read and the label words.
 * When the text can be more than one date, the panel shows each date, in the order of the locale, and the person
 * selects one. A date long ago, a date with no year, and a month with no day each have a note. "Use this date" gives
 * the date to the form, which keeps it as a printed date, with the date type that the label words give
 * ([DateKind.dateType]). "Scan again" starts the camera again.
 *
 * The camera permission, the hints, and the layout are those of the barcode scanner ([ScanScreen]). "Enter the date"
 * opens the date picker, so the screen also works with no camera and with no permission. A date from the picker has no
 * label words, so it gives no date type.
 *
 * @param readsWithoutCamera The reads that do not come from the camera ([ScanRead]). The app has none.
 */
@Composable
fun DateScanScreen(
    onUse: (ScannedDate) -> Unit,
    onClose: () -> Unit,
    readsWithoutCamera: Flow<ScanRead> = emptyFlow(),
) {
    val (access, requestCamera) = rememberCameraAccess()
    var result by rememberSaveable(stateSaver = CandidatesSaver) { mutableStateOf<List<DateCandidate>?>(null) }
    var entering by rememberSaveable { mutableStateOf(false) }
    // The dates of the last result. When the camera reads again, it ignores them for a short time.
    var lastKey by rememberSaveable { mutableStateOf<String?>(null) }
    val reading = result == null && !entering
    val locale = LocalConfiguration.current.locales[0]
    val order = remember(locale) { dateOrder(locale) }
    val currentOrder = remember { AtomicReference(order) }
    SideEffect { currentOrder.set(order) }

    val haptics = LocalHapticFeedback.current
    val debouncer = remember { ScanDebouncer(windowMillis = 2_000) }
    LaunchedEffect(reading) { if (reading) debouncer.ignore(lastKey, SystemClock.elapsedRealtime()) }
    val onCandidates by rememberUpdatedState { found: List<DateCandidate> ->
        if (reading && found.isNotEmpty()) {
            val key = found.joinToString(" ") { it.date.text }
            if (debouncer.read(key, SystemClock.elapsedRealtime()) != null) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                lastKey = key
                result = found
            }
        }
    }
    val camera = remember { ScanCamera(DateFrameReader(currentOrder::get), TEXT_PICTURE) { onCandidates(it) } }
    DisposableEffect(camera) { onDispose { camera.close() } }
    SideEffect { camera.isPaused = !reading }
    LaunchedEffect(readsWithoutCamera) {
        readsWithoutCamera.collect { read ->
            if (read is ScanRead.Lines) onCandidates(PrintedDates.read(read.lines, deviceToday(), currentOrder.get()))
        }
    }
    val torchAvailable by camera.hasTorch.collectAsStateWithLifecycle()
    val torchOn by camera.torchOn.collectAsStateWithLifecycle()

    if (entering) {
        DateDialog(
            initial = null,
            onConfirm = {
                entering = false
                onUse(ScannedDate(it, dateType = null))
            },
            onDismiss = { entering = false },
        )
    }

    SubScreen(
        title = stringResource(R.string.date_scan_title),
        onBack = onClose,
        snackbar = null,
        tag = "date_scan_screen",
        close = true,
        actions = { if (access == CameraAccess.GRANTED && torchAvailable) TorchButton(camera, torchOn) },
    ) { padding ->
        ScannerLayout(
            padding = padding,
            cameraArea = {
                if (access == CameraAccess.GRANTED) {
                    CameraView(camera, reading, DATE_TEXTS, windowHeightRatio = 0.3f)
                } else {
                    AccessMessage(access, requestCamera, DATE_TEXTS)
                }
            },
            panel = { modifier ->
                Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(
                        Modifier
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                            .testTag("date_scan_panel"),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val candidates = result
                        if (candidates == null) {
                            DateScanIdle(onEnter = { entering = true })
                        } else {
                            DateResult(candidates, onUse = onUse, onScanAgain = { result = null })
                        }
                    }
                }
            },
        )
    }
}

/** What the scanner does with the picture, and the way to enter the date with no scan. */
@Composable
private fun DateScanIdle(onEnter: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(painterResource(R.drawable.ic_info), contentDescription = null, tint = scheme.onSurfaceVariant)
        Text(
            stringResource(R.string.date_scan_privacy),
            Modifier.testTag("date_scan_privacy"),
            color = scheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    OutlinedButton(onEnter, Modifier.testTag("date_enter")) {
        Icon(painterResource(R.drawable.ic_calendar), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.action_enter_date))
    }
}

/**
 * The dates that the camera read, as a question. One date has "Use this date". With more than one date, each date is
 * an item of a list, and a tap on an item uses that date. Screen readers hear the question when it comes.
 */
@Composable
private fun DateResult(candidates: List<DateCandidate>, onUse: (ScannedDate) -> Unit, onScanAgain: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val one = candidates.size == 1
    Column(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("date_result"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            stringResource(if (one) R.string.date_result_one_title else R.string.date_result_many_title),
            Modifier.semantics { heading() },
            color = scheme.onSurface,
            style = MaterialTheme.typography.titleMedium,
        )
        if (one) {
            CandidateDetails(candidates.single(), index = 0, hero = true)
        } else {
            Text(stringResource(R.string.date_result_many_body), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (!one) {
        Column(Modifier.fillMaxWidth()) {
            candidates.forEachIndexed { index, candidate ->
                if (index > 0) EditorialDivider()
                CandidateRow(candidate, index) { onUse(ScannedDate(candidate.date, candidate.kind.dateType)) }
            }
        }
    }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onScanAgain, Modifier.testTag("date_scan_again")) { Text(stringResource(R.string.action_scan_again)) }
        if (one) {
            val candidate = candidates.single()
            Button({ onUse(ScannedDate(candidate.date, candidate.kind.dateType)) }, Modifier.testTag("date_use")) {
                Text(stringResource(R.string.action_use_date))
            }
        }
    }
}

/** Single-date confirmation block directly on the panel (no non-clickable card border). */
@Composable
private fun CandidateDetails(candidate: DateCandidate, index: Int, hero: Boolean) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp).testTag("date_candidate_$index"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            longDateText(candidate.date),
            color = MaterialTheme.colorScheme.onSurface,
            style = if (hero) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
        )
        CandidateMeta(candidate)
    }
}

/** One clickable candidate in the multi-date list directly on the panel. */
@Composable
private fun CandidateRow(candidate: DateCandidate, index: Int, onUse: () -> Unit) {
    val useLabel = stringResource(R.string.date_result_use_description)
    ListItem(
        headlineContent = { Text(longDateText(candidate.date), style = MaterialTheme.typography.titleMedium) },
        modifier = Modifier
            .clickable(onClickLabel = useLabel, role = Role.Button, onClick = onUse)
            .testTag("date_candidate_$index"),
        supportingContent = { CandidateMeta(candidate) },
        trailingContent = { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun CandidateMeta(candidate: DateCandidate) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(R.string.date_result_read, candidate.text), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        if (candidate.kind != DateKind.UNKNOWN) {
            Text(
                stringResource(R.string.date_result_label, stringResource(candidate.kind.label())),
                Modifier.testTag("date_kind"),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (candidate.monthOnly) Text(stringResource(R.string.date_result_month_only), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        if (candidate.yearAssumed) Text(stringResource(R.string.date_result_year_assumed), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        if (candidate.longAgo) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Icon(painterResource(R.drawable.ic_alert), contentDescription = null, Modifier.size(18.dp), tint = scheme.error)
                Text(
                    pluralStringResource(R.plurals.date_result_long_ago, PrintedDates.LONG_AGO_DAYS, PrintedDates.LONG_AGO_DAYS),
                    Modifier.testTag("date_long_ago"),
                    color = scheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** The order of the day and the month in the short date format of the [locale]. */
private fun dateOrder(locale: Locale): DateOrder {
    val pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale)
    val day = pattern.indexOf('d')
    val month = pattern.indexOf('M')
    return if (month in 0 until day) DateOrder.MONTH_FIRST else DateOrder.DAY_FIRST
}

private val DATE_TEXTS = CameraTexts(
    askTitle = R.string.date_camera_ask_title,
    deniedBody = R.string.date_camera_denied_body,
    noneBody = R.string.date_camera_none_body,
    failedBody = R.string.date_camera_failed_body,
    hint = R.string.date_scan_hint,
    slowHint = R.string.date_scan_hint_slow,
    description = R.string.date_scan_camera_description,
)

/** Small print needs a larger picture than a barcode. */
private val TEXT_PICTURE = PixelSize(1920, 1080)

/** Keeps the result when the screen turns, and when Android stops the app in the background. */
private val CandidatesSaver: Saver<List<DateCandidate>?, Any> = listSaver(
    save = { candidates ->
        candidates.orEmpty().flatMap {
            listOf(it.date.text, it.kind.name, it.text, it.labelWords.orEmpty(), it.monthOnly, it.yearAssumed, it.longAgo)
        }
    },
    restore = { saved ->
        saved.chunked(7).mapNotNull { values ->
            val date = CalendarDate.parse(values[0] as String) ?: return@mapNotNull null
            DateCandidate(
                date = date,
                kind = DateKind.valueOf(values[1] as String),
                text = values[2] as String,
                labelWords = (values[3] as String).ifEmpty { null },
                monthOnly = values[4] as Boolean,
                yearAssumed = values[5] as Boolean,
                longAgo = values[6] as Boolean,
            )
        }.takeIf { it.isNotEmpty() }
    },
)
