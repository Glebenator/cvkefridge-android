package com.cvke.fridge.ui

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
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
import com.cvke.fridge.R
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.DateType
import com.cvke.fridge.inventory.DateCandidate
import com.cvke.fridge.inventory.DateKind
import com.cvke.fridge.inventory.DateOrder
import com.cvke.fridge.inventory.PrintedDates
import com.cvke.fridge.inventory.ScannedDate
import com.cvke.fridge.rememberDateScanDebugger
import com.cvke.fridge.scan.AutoCaptureGate
import com.cvke.fridge.scan.CaptureTrigger
import com.cvke.fridge.scan.DateFrameReader
import com.cvke.fridge.scan.DateFrameResult
import com.cvke.fridge.scan.DateScanDebouncer
import com.cvke.fridge.scan.DateScanDebugFrame
import com.cvke.fridge.scan.GateState
import com.cvke.fridge.scan.LiveText
import com.cvke.fridge.scan.NormalizedRect
import com.cvke.fridge.scan.ScanCamera
import com.cvke.fridge.scan.ScanGeometry
import com.cvke.fridge.scan.ScanRead
import com.cvke.fridge.scan.ScanWindowSpec
import com.cvke.fridge.scan.StillDateReader
import com.cvke.fridge.scan.StillDebugSummary
import com.cvke.fridge.scan.deviceToday
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import android.util.Size as PixelSize
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/** The release build uses the empty implementation. The camera thread reads [capturing]. */
internal interface DateScanDebugger {
    val capturing: Boolean get() = false
    fun onFrame(frame: DateScanDebugFrame) = Unit
    fun onStill(still: StillDebugSummary) = Unit
    fun updatePending(debouncer: DateScanDebouncer, now: Long) = Unit

    @Composable fun Toggle() = Unit
    @Composable fun Overlay() = Unit
    @Composable fun Panel(gate: GateState, text: LiveText, zoom: Float) = Unit
}

/**
 * The date scanner. The camera reads the text near the printed date, the phone recognises the text with the model in
 * the app, and [PrintedDates] finds the dates in it. Nothing leaves the phone, and the app keeps no picture.
 *
 * The scanner has two stages. The live reader ([DateFrameReader]) reads the camera frames quickly, and
 * [AutoCaptureGate] decides when the date-like text in the scan window is stable and sharp. The camera then takes a
 * still picture of high resolution, in memory, and [StillDateReader] reads it with more passes. "Read the date" takes
 * the still picture at once, for a date that the live reader cannot see, for example an embossed date. While the still
 * reader reads, the live reader stops. When the still picture has no date, the screen says what helps, and the camera
 * reads again.
 *
 * The scan never saves by itself. The panel shows the date as a question: "Is this the date on the package?", with the
 * photo of the read text, the text that the phone read, and the label words. The photo stays in memory only while the
 * result shows. When the text can be more than one date, the panel shows each date, in the order of the locale, and
 * the person selects one. A date long ago, a date with no year, and a month with no day each have a note. "Use this
 * date" gives the date to the form, which keeps it as a printed date, with the date type that the label words give
 * ([DateKind.dateType]). "Scan again" starts the camera again.
 *
 * The camera permission, the hints, and the layout are those of the barcode scanner ([ScanScreen]). "Enter the date"
 * opens the date picker, so the screen also works with no camera and with no permission. A date from the picker has no
 * label words, so it gives no date type.
 *
 * @param readsWithoutCamera The reads that do not come from the camera ([ScanRead]). The app has none. They go to the
 *   date parser and to the confirmation of two reads ([DateScanDebouncer]), with no still picture.
 */
@Composable
fun DateScanScreen(
    onUse: (ScannedDate) -> Unit,
    onClose: () -> Unit,
    readsWithoutCamera: Flow<ScanRead> = emptyFlow(),
) {
    var result by rememberSaveable(stateSaver = CandidatesSaver) { mutableStateOf<List<DateCandidate>?>(null) }
    var entering by rememberSaveable { mutableStateOf(false) }
    var editingInitial by rememberSaveable { mutableStateOf<String?>(null) }
    var editingDateType by rememberSaveable { mutableStateOf<String?>(null) }
    // The dates of the last result. When the camera reads again, it ignores them for a short time.
    var lastResult by rememberSaveable(stateSaver = CandidatesSaver) { mutableStateOf<List<DateCandidate>?>(null) }
    // The photo of the read text, in memory only, while the result shows.
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var stillReading by remember { mutableStateOf(false) }
    var noDate by remember { mutableStateOf(false) }
    var gateState by remember { mutableStateOf(GateState.IDLE) }
    var liveText by remember { mutableStateOf(LiveText.NONE) }
    val reading = result == null && !entering
    val locale = LocalConfiguration.current.locales[0]
    val order by rememberUpdatedState(remember(locale) { dateOrder(locale) })
    val debugger = rememberDateScanDebugger()

    fun openPicker(initial: CalendarDate?, dateType: DateType?) {
        editingInitial = initial?.text
        editingDateType = dateType?.name
        entering = true
    }

    val haptics = LocalHapticFeedback.current
    val debouncer = remember { DateScanDebouncer() }
    val gate = remember { AutoCaptureGate() }
    // The dates that the live reader confirmed, with the time. A still picture with no date uses them.
    val liveConfirmed = remember { AtomicReference<Pair<Long, List<DateCandidate>>?>(null) }
    val scanWindow = remember { AtomicReference<ScanWindowSpec?>(null) }
    LaunchedEffect(reading) { if (reading) debouncer.ignore(lastResult, SystemClock.elapsedRealtime()) }
    LaunchedEffect(noDate) {
        if (noDate) {
            delay(NO_DATE_MILLIS)
            noDate = false
        }
    }

    fun show(found: List<DateCandidate>, crop: Bitmap?) {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        lastResult = found
        result = found
        photo = crop
    }

    fun confirmLive(candidates: List<DateCandidate>, now: Long): List<DateCandidate>? {
        val confirmed = debouncer.read(candidates, now)
        debugger.updatePending(debouncer, now)
        return confirmed
    }

    val onCandidates by rememberUpdatedState { candidates: List<DateCandidate> ->
        if (reading && !stillReading) {
            confirmLive(candidates, SystemClock.elapsedRealtime())?.let { show(it, null) }
        }
    }
    val stillReader = remember { StillDateReader(order = { order }) }
    DisposableEffect(stillReader) { onDispose { stillReader.close() } }
    val scope = rememberCoroutineScope()

    /** Takes a still picture for [trigger] and reads it. The live reader stops until the read ends. */
    fun ScanCamera<*>.capture(trigger: CaptureTrigger) {
        if (stillReading) return
        stillReading = true
        noDate = false
        gateState = gate.state
        isPaused = true
        scope.launch {
            val read = try {
                captureStill()?.let { still ->
                    val (cropWidth, cropHeight) = ScanGeometry.uprightSize(still.crop.width, still.crop.height, still.rotationDegrees)
                    val window = scanWindow.get()?.let { spec -> ScanGeometry.windowInImage(spec, cropWidth, cropHeight) }
                    stillReader.read(still, window ?: NormalizedRect.BAND, trigger, debug = debugger.capturing)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A still picture that cannot be decoded or read gives no date. The camera reads again.
                null
            }
            stillReading = false
            val now = SystemClock.elapsedRealtime()
            read?.debug?.let(debugger::onStill)
            val fallback = liveConfirmed.getAndSet(null)?.takeIf { now - it.first <= LIVE_FALLBACK_MILLIS }?.second
            val found = read?.candidates.orEmpty().ifEmpty { fallback.orEmpty() }
            val stillOpen = result == null && !entering
            if (found.isNotEmpty() && stillOpen) {
                gate.onCaptureSucceeded()
                show(found, read?.previewCrop)
            } else {
                gate.onCaptureFailed(now)
                if (stillOpen) noDate = true
            }
            gateState = gate.state
        }
    }

    val onFrame by rememberUpdatedState<ScanCamera<DateFrameResult>.(DateFrameResult) -> Unit> { frame ->
        frame.debug?.let(debugger::onFrame)
        if (reading && !stillReading) {
            val now = SystemClock.elapsedRealtime()
            val confirmed = confirmLive(frame.candidates, now)
            if (!state.value.canCapture) {
                // With no still capture, the dates that the live reader confirmed are the result.
                if (confirmed != null) show(confirmed, null)
            } else {
                if (confirmed != null) liveConfirmed.set(now to confirmed)
                var trigger = frame.observation?.let { gate.onFrame(it, now) }
                if (trigger == null && confirmed != null && gate.state != GateState.WAITING_FOR_MOVEMENT) {
                    trigger = gate.captureNow(CaptureTrigger.AUTO_DATE)
                }
                gateState = gate.state
                liveText = gate.liveText
                if (trigger != null) capture(trigger)
            }
        }
    }
    val camera = remember {
        ScanCamera(
            DateFrameReader(order = { order }, window = scanWindow::get, captureDebug = { debugger.capturing }),
            TEXT_PICTURE,
            stillCapture = true,
        ) { frame -> onFrame(frame) }
    }
    LaunchedEffect(readsWithoutCamera) {
        readsWithoutCamera.collect { read ->
            if (read is ScanRead.Lines) onCandidates(PrintedDates.read(read.lines, deviceToday(), order))
        }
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

    ScannerScaffold(
        camera = camera,
        config = DATE_SCANNER,
        reading = reading && !stillReading,
        onClose = onClose,
        actions = { state ->
            debugger.Toggle()
            if (state.maxZoomRatio >= 2f) ZoomButton(camera, state.zoomRatio)
        },
        overlay = { debugger.Overlay() },
        hint = when {
            noDate -> R.string.date_scan_no_date
            gateState == GateState.WAITING_FOR_MOVEMENT -> R.string.date_scan_hint_move
            else -> null
        },
        highlightWindow = gateState == GateState.STABILIZING && liveText == LiveText.DATE_LIKE,
        onScanWindow = { spec ->
            scanWindow.set(spec)
            camera.setViewport(spec.viewWidth.roundToInt(), spec.viewHeight.roundToInt())
        },
    ) { state ->
        val candidates = result
        if (candidates != null) {
            DateResult(
                candidates = candidates,
                photo = photo,
                onUse = onUse,
                onEdit = ::openPicker,
                onScanAgain = {
                    result = null
                    photo = null
                    gate.onScanAgain(SystemClock.elapsedRealtime())
                    gateState = gate.state
                },
            )
        }
        debugger.Panel(gateState, liveText, state.zoomRatio)
        if (candidates == null) {
            if (state.canCapture) {
                DateCapture(stillReading) { gate.captureNow(CaptureTrigger.MANUAL)?.let { camera.capture(it) } }
            }
            DateScanIdle(onEnter = { openPicker(initial = null, dateType = null) })
        }
    }
}

/**
 * The button that takes a photo of the date in the window and reads it now. While the phone reads the photo, a
 * spinner and a text show in its place.
 */
@Composable
private fun DateCapture(reading: Boolean, onCapture: () -> Unit) {
    if (reading) {
        ScannerProgress(stringResource(R.string.date_scan_reading), Modifier.heightIn(min = 48.dp).testTag("date_reading"))
    } else {
        Button(onCapture, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("date_capture")) {
            ButtonLabel(R.drawable.ic_camera, stringResource(R.string.action_read_date))
        }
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
    ScannerPrivacyNote(R.string.date_scan_privacy, "date_scan_privacy")
    OutlinedButton(onEnter, Modifier.testTag("date_enter")) {
        ButtonLabel(R.drawable.ic_calendar, stringResource(R.string.action_enter_date))
    }
}

/**
 * The dates that the camera read, as a question, below the [photo] of the read text. One date has "Use this date".
 * With more than one date, each date is an item of a list, and a tap on an item uses that date. Screen readers hear
 * the question when it comes.
 */
@Composable
private fun DateResult(
    candidates: List<DateCandidate>,
    photo: Bitmap?,
    onUse: (ScannedDate) -> Unit,
    onEdit: (CalendarDate?, DateType?) -> Unit,
    onScanAgain: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val one = candidates.size == 1
    if (photo != null) {
        val image = remember(photo) { photo.asImageBitmap() }
        Image(
            bitmap = image,
            contentDescription = stringResource(R.string.date_result_photo_description),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 120.dp)
                .clip(MaterialTheme.shapes.medium)
                .border(1.dp, scheme.outlineVariant, MaterialTheme.shapes.medium)
                .testTag("date_photo"),
            contentScale = ContentScale.Fit,
        )
    }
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

private val DATE_SCANNER = ScannerConfig(
    title = R.string.date_scan_title,
    screenTag = "date_scan_screen",
    panelTag = "date_scan_panel",
    windowHeightRatio = 0.3f,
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

/** The time that the message "no date" shows after a still picture with no date. */
private const val NO_DATE_MILLIS = 5_000L

/** The dates that the live reader confirmed count for a still picture with no date for this time. */
private const val LIVE_FALLBACK_MILLIS = 4_000L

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
