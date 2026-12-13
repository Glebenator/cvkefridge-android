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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import com.cvke.fridge.logDateScanStill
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
import com.cvke.fridge.ui.theme.BrandSpinner
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import android.util.Size as PixelSize
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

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
    val (access, requestCamera) = rememberCameraAccess()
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
    var debugEnabled by rememberSaveable { mutableStateOf(false) }
    var debugFrozen by rememberSaveable { mutableStateOf(false) }
    var debugFrame by remember { mutableStateOf<DateScanDebugFrame?>(null) }
    var debugStill by remember { mutableStateOf<StillDebugSummary?>(null) }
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
    val gate = remember { AutoCaptureGate() }
    // The dates that the live reader confirmed, with the time. A still picture with no date uses them.
    val liveConfirmed = remember { AtomicReference<Pair<Long, List<DateCandidate>>?>(null) }
    val scanWindow = remember { AtomicReference<ScanWindowSpec?>(null) }
    val frameHandler = remember { AtomicReference<(DateFrameResult) -> Unit> {} }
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

    val onCandidates by rememberUpdatedState { found: List<DateCandidate> ->
        if (reading && !stillReading) {
            val now = SystemClock.elapsedRealtime()
            val confirmed = debouncer.read(found, now)
            if (shouldCaptureDebug) {
                debugPending = debouncer.pendingCounts(now)
            }
            if (confirmed != null) show(confirmed, null)
        }
    }
    val camera = remember {
        ScanCamera(
            DateFrameReader(order = { order }, window = scanWindow::get, captureDebug = { captureDebug.get() }),
            TEXT_PICTURE,
            stillCapture = true,
        ) { frame -> frameHandler.get()(frame) }
    }
    DisposableEffect(camera) { onDispose { camera.close() } }
    val stillReader = remember { StillDateReader(order = { order }) }
    DisposableEffect(stillReader) { onDispose { stillReader.close() } }
    val scope = rememberCoroutineScope()
    val canCapture by camera.canCapture.collectAsStateWithLifecycle()

    /** Takes a still picture for [trigger] and reads it. The live reader stops until the read ends. */
    fun capture(trigger: CaptureTrigger) {
        if (stillReading) return
        stillReading = true
        noDate = false
        gateState = gate.state
        camera.isPaused = true
        scope.launch {
            val read = try {
                camera.captureStill()?.let { still ->
                    val (cropWidth, cropHeight) = ScanGeometry.uprightSize(still.crop.width, still.crop.height, still.rotationDegrees)
                    val window = scanWindow.get()?.let { spec -> ScanGeometry.windowInImage(spec, cropWidth, cropHeight) }
                    stillReader.read(still, window ?: NormalizedRect.BAND, trigger, debug = captureDebug.get())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A still picture that cannot be decoded or read gives no date. The camera reads again.
                null
            }
            stillReading = false
            val now = SystemClock.elapsedRealtime()
            if (captureDebug.get()) read?.debug?.let { debugStill = it }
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

    val onFrame: (DateFrameResult) -> Unit = { frame ->
        val debug = frame.debug
        if (shouldCaptureDebug && debug != null) {
            debugFrame = debug
        }
        if (reading && !stillReading) {
            val now = SystemClock.elapsedRealtime()
            val confirmed = debouncer.read(frame.candidates, now)
            if (shouldCaptureDebug) {
                debugPending = debouncer.pendingCounts(now)
            }
            if (!canCapture) {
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
    SideEffect {
        frameHandler.set(onFrame)
        camera.isPaused = !reading || stillReading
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
        debugFrame?.let { logDateScanDebug(it, zoomRatio, debugPending, debouncer.requiredConfirmations, gateState) }
    }
    LaunchedEffect(debugStill) { debugStill?.let(::logDateScanStill) }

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
                            debugStill = null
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
                        reading = reading && !stillReading,
                        texts = DATE_TEXTS,
                        windowHeightRatio = 0.3f,
                        overlay = { DateScanDebugOverlay(debugEnabled, debugFrame, Modifier.fillMaxSize()) },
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
                        val debugPanel = @Composable {
                            DateScanDebugPanel(
                                enabled = debugEnabled,
                                frozen = debugFrozen,
                                frame = debugFrame,
                                gateState = gateState,
                                liveText = liveText,
                                still = debugStill,
                                zoomRatio = zoomRatio,
                                pending = debugPending,
                                requiredConfirmations = debouncer.requiredConfirmations,
                                onToggleFreeze = { debugFrozen = !debugFrozen },
                            )
                        }
                        if (candidates == null) {
                            debugPanel()
                            if (access == CameraAccess.GRANTED && canCapture) {
                                DateCapture(
                                    reading = stillReading,
                                    onCapture = { gate.captureNow(CaptureTrigger.MANUAL)?.let(::capture) },
                                )
                            }
                            DateScanIdle(onEnter = { openPicker(initial = null, dateType = null) })
                        } else {
                            DateResult(
                                candidates = candidates,
                                photo = photo,
                                onUse = onUse,
                                onEdit = { initial, dateType -> openPicker(initial, dateType) },
                                onScanAgain = {
                                    result = null
                                    photo = null
                                    gate.onScanAgain(SystemClock.elapsedRealtime())
                                    gateState = gate.state
                                },
                            )
                            debugPanel()
                        }
                    }
                }
            },
        )
    }
}

/**
 * The button that takes a photo of the date in the window and reads it now. While the phone reads the photo, a
 * spinner and a text show in its place.
 */
@Composable
private fun DateCapture(reading: Boolean, onCapture: () -> Unit) {
    if (reading) {
        Row(
            Modifier.heightIn(min = 48.dp).testTag("date_reading"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandSpinner(size = 24.dp)
            Text(
                stringResource(R.string.date_scan_reading),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    } else {
        Button(onCapture, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("date_capture")) {
            Icon(painterResource(R.drawable.ic_camera), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.action_read_date))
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
