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
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.OutlinedCard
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.DateScanDebugButton
import com.cvke.fridge.DateScanDebugOverlay
import com.cvke.fridge.DateScanDebugPanel
import com.cvke.fridge.R
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.DateType
import com.cvke.fridge.inventory.DateCandidate
import com.cvke.fridge.inventory.DateKind
import com.cvke.fridge.inventory.DateOrder
import com.cvke.fridge.inventory.PrintedDates
import com.cvke.fridge.inventory.ScannedDate
import com.cvke.fridge.logDateScanDebug
import com.cvke.fridge.scan.DateFrameReader
import com.cvke.fridge.scan.DateFrameResult
import com.cvke.fridge.scan.DateScanDebouncer
import com.cvke.fridge.scan.DateScanDebugFrame
import com.cvke.fridge.scan.ScanCamera
import com.cvke.fridge.scan.ScanRead
import com.cvke.fridge.scan.deviceToday
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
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
    var editingInitial by rememberSaveable { mutableStateOf<String?>(null) }
    var editingDateType by rememberSaveable { mutableStateOf<String?>(null) }
    // The dates of the last result. When the camera reads again, it ignores them for a short time.
    var lastResult by rememberSaveable(stateSaver = CandidatesSaver) { mutableStateOf<List<DateCandidate>?>(null) }
    val reading = result == null && !entering
    val locale = LocalConfiguration.current.locales[0]
    val order by rememberUpdatedState(remember(locale) { dateOrder(locale) })
    var debugEnabled by rememberSaveable { mutableStateOf(false) }
    var debugFrozen by rememberSaveable { mutableStateOf(false) }
    var debugFrame by remember { mutableStateOf<DateScanDebugFrame?>(null) }
    var debugPending by remember { mutableStateOf<List<Pair<CalendarDate, Int>>>(emptyList()) }
    // Read both debug flags in DateScanScreen's own scope so toggling Debug or Freeze always recomposes SideEffect.
    val shouldCaptureDebug = debugEnabled && !debugFrozen
    val captureDebug = remember { AtomicBoolean(shouldCaptureDebug) }

    fun openPicker(initial: CalendarDate?, dateType: DateType?) {
        editingInitial = initial?.text
        editingDateType = dateType?.name
        entering = true
    }

    val haptics = LocalHapticFeedback.current
    val debouncer = remember { DateScanDebouncer(windowMillis = 2_000) }
    LaunchedEffect(reading) { if (reading) debouncer.ignore(lastResult, SystemClock.elapsedRealtime()) }
    val onCandidates by rememberUpdatedState { found: List<DateCandidate> ->
        if (reading) {
            val now = SystemClock.elapsedRealtime()
            val confirmed = debouncer.read(found, now)
            if (shouldCaptureDebug) {
                debugPending = debouncer.pendingCounts(now)
            }
            if (confirmed != null) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                lastResult = confirmed
                result = confirmed
            }
        }
    }
    val onFrame by rememberUpdatedState { frame: DateFrameResult ->
        val debug = frame.debug
        if (shouldCaptureDebug && debug != null) {
            debugFrame = debug
        }
        onCandidates(frame.candidates)
    }
    val camera = remember {
        ScanCamera(DateFrameReader(order = { order }, captureDebug = { captureDebug.get() }), TEXT_PICTURE) { onFrame(it) }
    }
    DisposableEffect(camera) { onDispose { camera.close() } }
    SideEffect {
        camera.isPaused = !reading
        captureDebug.set(shouldCaptureDebug)
    }
    LaunchedEffect(readsWithoutCamera) {
        readsWithoutCamera.collect { read ->
            if (read is ScanRead.Lines) onCandidates(PrintedDates.read(read.lines, deviceToday(), order))
        }
    }
    val torchAvailable by camera.hasTorch.collectAsStateWithLifecycle()
    val torchOn by camera.torchOn.collectAsStateWithLifecycle()
    val zoomRatio by camera.zoomRatio.collectAsStateWithLifecycle()
    val maxZoomRatio by camera.maxZoomRatio.collectAsStateWithLifecycle()
    LaunchedEffect(debugFrame) {
        debugFrame?.let { logDateScanDebug(it, zoomRatio, debugPending, debouncer.requiredConfirmations) }
    }

    if (entering) {
        DateDialog(
            initial = editingInitial?.let(CalendarDate::parse),
            onConfirm = {
                entering = false
                onUse(ScannedDate(it, dateType = editingDateType?.let(DateType::valueOf)))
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
        actions = {
            if (access == CameraAccess.GRANTED) {
                DateScanDebugButton(
                    enabled = debugEnabled,
                    onToggle = {
                        debugEnabled = !debugEnabled
                        if (!debugEnabled) {
                            debugFrozen = false
                            debugFrame = null
                            debugPending = emptyList()
                        }
                    },
                )
            }
            if (access == CameraAccess.GRANTED && maxZoomRatio >= 2f) ZoomButton(camera, zoomRatio)
            if (access == CameraAccess.GRANTED && torchAvailable) TorchButton(camera, torchOn)
        },
    ) { padding ->
        ScannerLayout(
            padding = padding,
            cameraArea = {
                if (access == CameraAccess.GRANTED) {
                    CameraView(
                        camera = camera,
                        reading = reading,
                        texts = DATE_TEXTS,
                        windowHeightRatio = 0.3f,
                        overlay = { DateScanDebugOverlay(debugEnabled, debugFrame, Modifier.fillMaxSize()) },
                    )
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
                            DateScanDebugPanel(
                                enabled = debugEnabled,
                                frozen = debugFrozen,
                                frame = debugFrame,
                                zoomRatio = zoomRatio,
                                pending = debugPending,
                                requiredConfirmations = debouncer.requiredConfirmations,
                                onToggleFreeze = { debugFrozen = !debugFrozen },
                            )
                            DateScanIdle(onEnter = { openPicker(initial = null, dateType = null) })
                        } else {
                            DateResult(
                                candidates = candidates,
                                onUse = onUse,
                                onEdit = { initial, dateType -> openPicker(initial, dateType) },
                                onScanAgain = { result = null },
                            )
                            DateScanDebugPanel(
                                enabled = debugEnabled,
                                frozen = debugFrozen,
                                frame = debugFrame,
                                zoomRatio = zoomRatio,
                                pending = debugPending,
                                requiredConfirmations = debouncer.requiredConfirmations,
                                onToggleFreeze = { debugFrozen = !debugFrozen },
                            )
                        }
                    }
                }
            },
        )
    }
}

/** Toggles between 1x and 2x zoom so small printed dates can focus cleanly. */
@Composable
private fun ZoomButton(camera: ScanCamera<*>, zoomRatio: Float) {
    val zoomed = zoomRatio >= 1.5f
    val description = stringResource(if (zoomed) R.string.zoom_reset else R.string.zoom_in)
    TextButton(
        onClick = { camera.setZoom(if (zoomed) 1f else 2f) },
        modifier = Modifier.semantics { contentDescription = description }.testTag("zoom"),
    ) {
        Text(stringResource(if (zoomed) R.string.zoom_2x else R.string.zoom_1x))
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
private fun DateResult(
    candidates: List<DateCandidate>,
    onUse: (ScannedDate) -> Unit,
    onEdit: (CalendarDate?, DateType?) -> Unit,
    onScanAgain: () -> Unit,
) {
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
        if (!one) {
            Text(stringResource(R.string.date_result_many_body), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
    candidates.forEachIndexed { index, candidate ->
        CandidateCard(candidate, index, onUse = if (one) null else ({ onUse(ScannedDate(candidate.date, candidate.kind.dateType)) }))
    }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onScanAgain, Modifier.testTag("date_scan_again")) { Text(stringResource(R.string.action_scan_again)) }
        if (one) {
            val candidate = candidates.single()
            OutlinedButton({ onEdit(candidate.date, candidate.kind.dateType) }, Modifier.testTag("date_edit")) {
                Text(stringResource(R.string.action_edit))
            }
            Button({ onUse(ScannedDate(candidate.date, candidate.kind.dateType)) }, Modifier.testTag("date_use")) {
                Text(stringResource(R.string.action_use_date))
            }
        } else {
            OutlinedButton({ onEdit(candidates.firstOrNull()?.date, null) }, Modifier.testTag("date_enter")) {
                Text(stringResource(R.string.action_enter_date))
            }
        }
    }
}

/**
 * One date that the camera read: the date in the long format of the locale, the read text, the label, and the notes.
 * With [onUse], a tap on the card uses the date.
 */
@Composable
private fun CandidateCard(candidate: DateCandidate, index: Int, onUse: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    val useLabel = stringResource(R.string.date_result_use_description)
    OutlinedCard(Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(longDateText(candidate.date), style = MaterialTheme.typography.titleMedium) },
            modifier = Modifier
                .then(if (onUse != null) Modifier.clickable(onClickLabel = useLabel, role = Role.Button, onClick = onUse) else Modifier)
                .testTag("date_candidate_$index"),
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.date_result_read, candidate.text))
                    if (candidate.kind != DateKind.UNKNOWN) {
                        Text(stringResource(R.string.date_result_label, stringResource(candidate.kind.label())), Modifier.testTag("date_kind"))
                    }
                    if (candidate.monthOnly) Text(stringResource(R.string.date_result_month_only))
                    if (candidate.yearAssumed) Text(stringResource(R.string.date_result_year_assumed))
                    if (candidate.longAgo) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            Icon(painterResource(R.drawable.ic_alert), contentDescription = null, Modifier.size(18.dp), tint = scheme.error)
                            Text(
                                pluralStringResource(R.plurals.date_result_long_ago, PrintedDates.LONG_AGO_DAYS, PrintedDates.LONG_AGO_DAYS),
                                Modifier.testTag("date_long_ago"),
                                color = scheme.error,
                            )
                        }
                    }
                }
            },
            trailingContent = onUse?.let { { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null) } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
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
