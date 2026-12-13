package com.cvke.fridge.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.viewfinder.compose.MutableCoordinateTransformer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.lookup.Barcodes
import com.cvke.fridge.lookup.LookupFailure
import com.cvke.fridge.lookup.ScanSource
import com.cvke.fridge.lookup.Scanned
import com.cvke.fridge.lookup.ScannedCode
import com.cvke.fridge.scan.BarcodeFrameReader
import com.cvke.fridge.scan.CameraStatus
import com.cvke.fridge.scan.CameraUiState
import com.cvke.fridge.scan.ScanCamera
import com.cvke.fridge.scan.ScanDebouncer
import com.cvke.fridge.scan.ScanRead
import com.cvke.fridge.scan.ScanWindowSpec
import com.cvke.fridge.scan.deviceToday
import com.cvke.fridge.scan.scannedCode
import com.cvke.fridge.ui.theme.BrandSpinner
import android.util.Size as PixelSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** What a scanner can do with the camera. */
private enum class CameraAccess {
    /** The device has no camera. */
    NONE,

    /** The app did not ask for the camera yet. The screen explains the permission before Android asks. */
    ASK,

    /** The person did not allow the camera. The app can ask again. */
    DENIED,

    /** The person did not allow the camera, and Android does not ask again. Only the settings of the app can change it. */
    BLOCKED,
    GRANTED,
}

/**
 * The barcode scanner. The camera reads the barcode, and the app looks up the product. The add form then opens with
 * the values of the lookup. The person can also type the barcode, or add the food by hand. These two buttons are
 * always there, so the scanner works with no camera and with no permission.
 *
 * Before Android asks for the camera, the screen explains why the app needs it. When the camera is off, the screen
 * says so, with the action that turns it on. The panel below the camera says what leaves the phone: the barcode
 * number goes to Open Food Facts, and nothing else.
 *
 * A read gives a short vibration, and screen readers hear the lookup. One package gives one scan
 * ([ScanDebouncer]). During a lookup and after a failed lookup the camera does not read.
 *
 * The snackbar is at the bottom of the camera area, above the panel. After "Save and scan next", the message "… added"
 * with "Undo" then does not cover the buttons of the panel, and "Undo" stays available.
 *
 * A GS1 2D barcode can also give the printed date ([com.cvke.fridge.lookup.Gs1]). The add form then opens with that
 * date.
 *
 * @param readsWithoutCamera The reads that do not come from the camera ([ScanRead]). The app has none.
 */
@Composable
fun ScanScreen(
    lookup: LookupState,
    snackbar: SnackbarHostState,
    onLookUp: (ScannedCode, again: Boolean) -> Unit,
    onCancelLookup: () -> Unit,
    onLookupShown: (id: Long) -> Unit,
    onOpenForm: (Scanned, productId: String?) -> Unit,
    onAddByHand: () -> Unit,
    onClose: () -> Unit,
    readsWithoutCamera: Flow<ScanRead> = emptyFlow(),
) {
    var typing by rememberSaveable { mutableStateOf(false) }
    // The last read that the scanner looked up. When the scanner opens again, it ignores this read for a short time.
    var lastKey by rememberSaveable { mutableStateOf<String?>(null) }
    val idle = lookup is LookupState.Idle && !typing

    LaunchedEffect(lookup) {
        if (lookup is LookupState.Done) {
            onLookupShown(lookup.id)
            onOpenForm(lookup.scanned, lookup.productId)
        }
    }
    // "again" is true only for "Try again": that lookup sends a request also when the lookup pause is on.
    fun lookUp(code: ScannedCode, again: Boolean = false) {
        lastKey = code.key
        onLookUp(code, again)
    }

    val haptics = LocalHapticFeedback.current
    val debouncer = remember { ScanDebouncer() }
    LaunchedEffect(idle) { if (idle) debouncer.ignore(lastKey, SystemClock.elapsedRealtime()) }
    val onRead by rememberUpdatedState { codes: List<ScannedCode> ->
        for (code in codes) {
            if (!idle || debouncer.read(code.key, SystemClock.elapsedRealtime()) == null) continue
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            lookUp(code)
            break
        }
    }
    val camera = remember { ScanCamera(BarcodeFrameReader(), BARCODE_PICTURE) { onRead(it) } }
    LaunchedEffect(readsWithoutCamera) {
        readsWithoutCamera.collect { read ->
            if (read is ScanRead.Code) onRead(listOfNotNull(scannedCode(read.format, read.raw, deviceToday())))
        }
    }

    if (typing) {
        BarcodeDialog(
            onLookUp = { barcode ->
                typing = false
                lookUp(ScannedCode(barcode))
            },
            onDismiss = { typing = false },
        )
    }

    ScannerScaffold(camera, BARCODE_SCANNER, idle, onClose, snackbar = snackbar) {
        when (lookup) {
            is LookupState.Looking -> Looking(lookup.code.barcode, onCancelLookup)
            is LookupState.Failed -> Failed(
                lookup,
                onScanAgain = onCancelLookup,
                onTryAgain = { lookUp(lookup.code, again = true) },
                onEnterByHand = {
                    onCancelLookup()
                    onOpenForm(Scanned(lookup.code.barcode, ScanSource.NOT_LOOKED_UP).withDate(lookup.code), null)
                },
            )
            LookupState.Idle, is LookupState.Done -> Idle({ typing = true }, onAddByHand)
        }
    }
}

/** Both scanners share permission handling, camera controls, and a scrollable panel. */
@Composable
internal fun ScannerScaffold(
    camera: ScanCamera<*>,
    config: ScannerConfig,
    reading: Boolean,
    onClose: () -> Unit,
    snackbar: SnackbarHostState? = null,
    @StringRes hint: Int? = null,
    highlightWindow: Boolean = false,
    onScanWindow: ((ScanWindowSpec) -> Unit)? = null,
    actions: @Composable (CameraUiState) -> Unit = {},
    overlay: @Composable () -> Unit = {},
    panel: @Composable (CameraUiState) -> Unit,
) {
    val (access, requestCamera) = rememberCameraAccess()
    val state by camera.state.collectAsStateWithLifecycle()
    val granted = access == CameraAccess.GRANTED
    DisposableEffect(camera) { onDispose { camera.close() } }
    SideEffect { camera.isPaused = !reading }
    SubScreen(
        title = stringResource(config.title),
        onBack = onClose,
        snackbar = null,
        tag = config.screenTag,
        close = true,
        actions = {
            if (granted) {
                actions(state)
                if (state.hasTorch) TorchButton(camera, state.torchOn)
            }
        },
    ) { padding ->
        ScannerLayout(
            padding = padding,
            cameraArea = { wide ->
                if (granted) {
                    CameraView(camera, state.status, reading, config, overlay, hint, highlightWindow, onScanWindow)
                } else {
                    AccessMessage(access, requestCamera, config)
                }
                // Keep Undo above the panel and clear of the navigation bar on wide screens.
                if (snackbar != null) {
                    NoticeHost(
                        snackbar,
                        Modifier
                            .align(Alignment.BottomCenter)
                            .then(if (wide) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) else Modifier)
                            .testTag("scan_snackbar"),
                    )
                }
            },
            panel = { modifier ->
                Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(
                        Modifier
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                            .testTag(config.panelTag),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        panel(if (granted) state else CameraUiState())
                    }
                }
            },
        )
    }
}

/**
 * The layout of a scanner: the camera area, and the panel at the bottom edge, or at the end edge on a wide screen. The
 * panel keeps its content clear of the system bars.
 */
@Composable
private fun ScannerLayout(
    padding: PaddingValues,
    cameraArea: @Composable BoxScope.(wide: Boolean) -> Unit,
    panel: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(
        Modifier
            .padding(top = padding.calculateTopPadding())
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        val width = maxWidth
        val height = maxHeight
        val wide = width > height
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight()) { cameraArea(true) }
                panel(Modifier.width(minOf(width * 0.45f, 420.dp)).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { cameraArea(false) }
                panel(Modifier.fillMaxWidth().heightIn(max = height * 0.6f))
            }
        }
    }
}

/** The button that turns the light of the camera on and off. */
@Composable
private fun TorchButton(camera: ScanCamera<*>, torchOn: Boolean) {
    IconButton(onClick = { camera.setTorch(!torchOn) }, Modifier.testTag("torch")) {
        Icon(
            painterResource(if (torchOn) R.drawable.ic_flashlight_off else R.drawable.ic_flashlight),
            contentDescription = stringResource(if (torchOn) R.string.torch_off else R.string.torch_on),
        )
    }
}

/** The scan window height is a fraction of its width. A barcode is taller than a line of text. */
internal class ScannerConfig(
    @param:StringRes val title: Int,
    val screenTag: String,
    val panelTag: String,
    val windowHeightRatio: Float,
    @param:StringRes val askTitle: Int,
    @param:StringRes val deniedBody: Int,
    @param:StringRes val noneBody: Int,
    @param:StringRes val failedBody: Int,
    @param:StringRes val hint: Int,
    @param:StringRes val slowHint: Int,
    @param:StringRes val description: Int,
)

private val BARCODE_SCANNER = ScannerConfig(
    title = R.string.scan_title,
    screenTag = "scan_screen",
    panelTag = "scan_panel",
    windowHeightRatio = 0.55f,
    askTitle = R.string.camera_ask_title,
    deniedBody = R.string.camera_denied_body,
    noneBody = R.string.camera_none_body,
    failedBody = R.string.camera_failed_body,
    hint = R.string.scan_hint,
    slowHint = R.string.scan_hint_slow,
    description = R.string.scan_camera_description,
)

/** A picture of about 1280 x 720 pixels is sufficient for a barcode, and the reader stays fast. */
private val BARCODE_PICTURE = PixelSize(1280, 720)

/**
 * The camera access of a scanner, and the function that asks Android for it. The access is read again each time the
 * screen comes back, for example from the settings of the app.
 */
@Composable
private fun rememberCameraAccess(): Pair<CameraAccess, () -> Unit> {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val hasCamera = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    fun isGranted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    fun mayAskAgain() = activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true

    var granted by remember { mutableStateOf(isGranted()) }
    // True after the person did not allow the camera: in an earlier session (Android then permits a second
    // question), or in the question of this screen.
    var refused by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        if (!allowed) {
            refused = true
            blocked = !mayAskAgain()
        }
    }
    LifecycleResumeEffect(Unit) {
        granted = isGranted()
        if (granted) blocked = false
        if (mayAskAgain()) refused = true
        onPauseOrDispose {}
    }
    val access = when {
        !hasCamera -> CameraAccess.NONE
        granted -> CameraAccess.GRANTED
        blocked -> CameraAccess.BLOCKED
        refused -> CameraAccess.DENIED
        else -> CameraAccess.ASK
    }
    return access to { launcher.launch(Manifest.permission.CAMERA) }
}

/**
 * The picture of the camera with the scan window. A tap focuses the camera on that point. After some seconds with no
 * read, the hint below the window says what helps.
 *
 * @param hint A hint in the place of the hints of [texts], or null.
 * @param highlightWindow True to show a stronger frame on the scan window, for example while the text in it is stable.
 * @param onScanWindow Gets the scan window in the pixels of the camera area, each time the area changes its size.
 */
@Composable
private fun CameraView(
    camera: ScanCamera<*>,
    status: CameraStatus,
    reading: Boolean,
    texts: ScannerConfig,
    overlay: @Composable () -> Unit,
    @StringRes hint: Int?,
    highlightWindow: Boolean,
    onScanWindow: ((ScanWindowSpec) -> Unit)?,
) {
    val windowHeightRatio = texts.windowHeightRatio
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val updatedOnScanWindow by rememberUpdatedState(onScanWindow)
    LaunchedEffect(camera, owner) { camera.run(context.applicationContext, owner) }
    DisplayRotation(camera::setTargetRotation)
    val request by camera.surfaceRequest.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme

    if (status == CameraStatus.FAILED) {
        Message(R.drawable.ic_camera_off, stringResource(R.string.camera_failed_title), stringResource(texts.failedBody), "camera_failed")
        return
    }
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(status, reading) {
        slow = false
        if (status == CameraStatus.RUNNING && reading) {
            delay(SLOW_HINT_MILLIS)
            slow = true
        }
    }
    val description = stringResource(texts.description)
    val windowModifier = if (onScanWindow == null) {
        Modifier
    } else {
        Modifier.onSizeChanged { size ->
            val width = size.width.toFloat()
            val height = size.height.toFloat()
            val window = scanWindowRect(width, height, windowHeightRatio, with(density) { SCAN_WINDOW_MAX_WIDTH.toPx() })
            updatedOnScanWindow?.invoke(ScanWindowSpec(width, height, window.left, window.top, window.right, window.bottom))
        }
    }
    Box(Modifier.fillMaxSize().background(scheme.scrim).semantics { contentDescription = description }.testTag("camera").then(windowModifier)) {
        request?.let { surface ->
            val transformer = remember { MutableCoordinateTransformer() }
            CameraXViewfinder(
                surfaceRequest = surface,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(camera, transformer) {
                        detectTapGestures { tap ->
                            val point = with(transformer) { tap.transform() }
                            camera.focus(point.x, point.y)
                        }
                    }
                    .pointerInput(camera) {
                        detectTransformGestures { _, _, zoom, _ ->
                            if (zoom != 1f) camera.zoomBy(zoom)
                        }
                    },
                coordinateTransformer = transformer,
            )
        }
        ScanWindow(windowHeightRatio, highlightWindow)
        overlay()
        // While the reader does not read (a lookup, or a date to confirm), the hint has nothing to say.
        if (reading) Surface(
            Modifier.align(Alignment.BottomCenter).padding(16.dp).widthIn(max = 480.dp),
            shape = MaterialTheme.shapes.large,
            color = scheme.inverseSurface,
            contentColor = scheme.inverseOnSurface,
        ) {
            Text(
                stringResource(hint ?: if (slow) texts.slowHint else texts.hint),
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("scan_hint"),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Gives the rotation of the display to [onRotation] now and after each change, also a turn by 180 degrees. */
@Composable
private fun DisplayRotation(onRotation: (Int) -> Unit) {
    val view = LocalView.current
    val update by rememberUpdatedState(onRotation)
    DisposableEffect(view) {
        val displays = checkNotNull(view.context.getSystemService(DisplayManager::class.java))
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit

            override fun onDisplayRemoved(displayId: Int) = Unit

            override fun onDisplayChanged(displayId: Int) {
                val display = view.display ?: return
                if (display.displayId == displayId) update(display.rotation)
            }
        }
        view.display?.let { update(it.rotation) }
        displays.registerDisplayListener(listener, null)
        onDispose { displays.unregisterDisplayListener(listener) }
    }
}

/** The largest width of the scan window. */
private val SCAN_WINDOW_MAX_WIDTH = 340.dp

/** The scan window in the middle of a camera area of [width] by [height] pixels. */
private fun scanWindowRect(width: Float, height: Float, heightRatio: Float, maxWidth: Float): Rect {
    val windowWidth = minOf(width * 0.8f, maxWidth)
    val windowHeight = minOf(windowWidth * heightRatio, height * 0.5f)
    return Rect((width - windowWidth) / 2, (height - windowHeight) / 2, (width + windowWidth) / 2, (height + windowHeight) / 2)
}

/**
 * The window in the middle of the camera picture: the picture outside it is darker, and the window has a frame. With
 * [highlight], the frame is wider and has the primary colour.
 */
@Composable
private fun ScanWindow(heightRatio: Float, highlight: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxSize()) {
        val rect = scanWindowRect(size.width, size.height, heightRatio, SCAN_WINDOW_MAX_WIDTH.toPx())
        val radius = CornerRadius(16.dp.toPx())
        val outside = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            addRoundRect(RoundRect(rect, radius))
        }
        drawPath(outside, scheme.scrim.copy(alpha = 0.45f))
        drawRoundRect(
            color = if (highlight) scheme.primary else scheme.primaryContainer,
            topLeft = rect.topLeft,
            size = rect.size,
            cornerRadius = radius,
            style = Stroke((if (highlight) 4.dp else 3.dp).toPx()),
        )
    }
}

/** The explanation of the camera permission, or the reason why the camera is off, with the action that helps. */
@Composable
private fun AccessMessage(access: CameraAccess, onAllow: () -> Unit, texts: ScannerConfig) {
    val context = LocalContext.current
    when (access) {
        CameraAccess.ASK, CameraAccess.DENIED -> {
            val ask = access == CameraAccess.ASK
            Message(
                if (ask) R.drawable.ic_camera else R.drawable.ic_camera_off,
                stringResource(if (ask) texts.askTitle else R.string.camera_denied_title),
                stringResource(if (ask) R.string.camera_ask_body else texts.deniedBody),
                if (ask) "camera_ask" else "camera_denied",
            ) {
                Button(onAllow, Modifier.testTag("camera_allow")) { Text(stringResource(R.string.camera_allow)) }
            }
        }
        CameraAccess.BLOCKED -> Message(R.drawable.ic_camera_off, stringResource(R.string.camera_denied_title), stringResource(R.string.camera_blocked_body), "camera_blocked") {
            Button(
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                },
                Modifier.testTag("camera_settings"),
            ) { Text(stringResource(R.string.camera_open_settings)) }
        }
        CameraAccess.NONE -> Message(R.drawable.ic_camera_off, stringResource(R.string.camera_none_title), stringResource(texts.noneBody), "camera_none")
        CameraAccess.GRANTED -> Unit
    }
}

/** An icon, a title, a text, and an optional action, in the middle of the camera area. */
@Composable
private fun Message(@DrawableRes icon: Int, title: String, body: String, tag: String, action: @Composable () -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().background(scheme.surface).verticalScroll(rememberScrollState()).padding(24.dp).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(48.dp), tint = scheme.primary)
        Text(
            title,
            Modifier.semantics { heading() },
            color = scheme.onSurface,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(body, Modifier.widthIn(max = 480.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        action()
    }
}

@Composable
internal fun ScannerButtonLabel(@DrawableRes icon: Int, @StringRes label: Int) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    Text(stringResource(label))
}

@Composable
internal fun ScannerPrivacyNote(@StringRes text: Int, tag: String) {
    val scheme = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(painterResource(R.drawable.ic_info), contentDescription = null, tint = scheme.onSurfaceVariant)
        Text(
            stringResource(text),
            Modifier.testTag(tag),
            color = scheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun Idle(onTypeBarcode: () -> Unit, onAddByHand: () -> Unit) {
    ScannerPrivacyNote(R.string.scan_privacy, "scan_privacy")
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onTypeBarcode, Modifier.testTag("type_barcode")) {
            ScannerButtonLabel(R.drawable.ic_keyboard, R.string.action_type_barcode)
        }
        OutlinedButton(onAddByHand, Modifier.testTag("scan_add_by_hand")) {
            ScannerButtonLabel(R.drawable.ic_pencil_plus, R.string.action_add_by_hand)
        }
    }
}

@Composable
internal fun ScannerProgress(
    text: String,
    modifier: Modifier = Modifier,
    textTag: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        BrandSpinner(size = 24.dp)
        Text(
            text,
            Modifier.weight(1f, fill = trailing != null).semantics { liveRegion = LiveRegionMode.Polite }
                .then(if (textTag == null) Modifier else Modifier.testTag(textTag)),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyLarge,
        )
        trailing?.invoke()
    }
}

@Composable
private fun Looking(barcode: String, onCancel: () -> Unit) {
    ScannerProgress(stringResource(R.string.lookup_looking, barcode), textTag = "lookup_looking") {
        TextButton(onCancel, Modifier.testTag("lookup_cancel")) { Text(stringResource(R.string.action_cancel)) }
    }
}

/** A failed lookup: what failed, and three ways to continue. The barcode stays for "Try again" and "Enter by hand". */
@Composable
private fun Failed(failed: LookupState.Failed, onScanAgain: () -> Unit, onTryAgain: () -> Unit, onEnterByHand: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val (icon, title, body) = when (failed.failure) {
        LookupFailure.NO_CONNECTION -> Triple(R.drawable.ic_wifi_off, R.string.lookup_no_connection_title, R.string.lookup_no_connection_body)
        LookupFailure.TIMEOUT -> Triple(R.drawable.ic_cloud_off, R.string.lookup_timeout_title, R.string.lookup_timeout_body)
        LookupFailure.BUSY -> Triple(R.drawable.ic_cloud_off, R.string.lookup_busy_title, R.string.lookup_busy_body)
        LookupFailure.SERVER -> Triple(R.drawable.ic_cloud_off, R.string.lookup_server_title, R.string.lookup_server_body)
    }
    Row(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("lookup_failed"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = scheme.error)
        Column {
            Text(stringResource(title), color = scheme.onSurface, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(body, failed.code.barcode), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onScanAgain, Modifier.testTag("scan_again")) { Text(stringResource(R.string.action_scan_again)) }
        OutlinedButton(onEnterByHand, Modifier.testTag("enter_by_hand")) { Text(stringResource(R.string.action_enter_by_hand)) }
        Button(onTryAgain, Modifier.testTag("lookup_try_again")) { Text(stringResource(R.string.action_try_again)) }
    }
}

/**
 * The dialog for a typed barcode. It accepts the digits with spaces or hyphens. "Look up" shows the problem of a text
 * that is not a barcode.
 */
@Composable
private fun BarcodeDialog(onLookUp: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var checked by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    val parsed = Barcodes.parseTyped(text)
    val error = (parsed as? Barcodes.Typed.Invalid)?.takeIf { checked }?.let {
        stringResource(
            when (it.problem) {
                Barcodes.Problem.NOT_A_BARCODE -> R.string.error_barcode_not_a_barcode
                Barcodes.Problem.WRONG_CHECK_DIGIT -> R.string.error_barcode_check_digit
            },
        )
    }
    fun confirm() {
        if (parsed is Barcodes.Typed.Valid) onLookUp(parsed.barcode) else checked = true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(::confirm, Modifier.testTag("barcode_look_up")) { Text(stringResource(R.string.action_look_up)) }
        },
        modifier = Modifier.testTag("barcode_dialog"),
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        title = { Text(stringResource(R.string.action_type_barcode)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    checked = false
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .semantics { if (error != null) error(error) }
                    .testTag("field_barcode"),
                label = { Text(stringResource(R.string.field_barcode)) },
                supportingText = {
                    if (error != null) Text(error, Modifier.testTag("error_barcode")) else Text(stringResource(R.string.barcode_help))
                },
                isError = error != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { confirm() }),
                singleLine = true,
            )
        },
    )
}

/** The time with no barcode after which the hint says what helps. */
private const val SLOW_HINT_MILLIS = 10_000L
