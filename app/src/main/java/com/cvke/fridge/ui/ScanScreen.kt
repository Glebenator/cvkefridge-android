// Manage scanner access and camera previews and show barcode lookup results.
package com.cvke.fridge.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.util.Size as PixelSize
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import com.cvke.fridge.scan.cameraGranted
import com.cvke.fridge.scan.deviceToday
import com.cvke.fridge.scan.scannedCode
import com.cvke.fridge.ui.theme.BrandSpinner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

private enum class CameraAccess {
    NONE,

    ASK,

    DENIED,

    BLOCKED,
    GRANTED,
}

@Composable
fun ScanScreen(
    viewModel: FridgeViewModel,
    snackbar: SnackbarHostState,
    onOpenForm: (Scanned, productId: String?) -> Unit,
    onAddByHand: () -> Unit,
    onClose: () -> Unit,
    readsWithoutCamera: Flow<ScanRead> = emptyFlow(),
) {
    val lookup = viewModel.lookup.collectAsStateWithLifecycle().value
    var typing by rememberSaveable { mutableStateOf(false) }
    var lastKey by rememberSaveable { mutableStateOf<String?>(null) }
    val idle = lookup is LookupState.Idle && !typing

    LaunchedEffect(lookup) {
        if (lookup is LookupState.Done) {
            viewModel.lookupShown(lookup.id)
            onOpenForm(lookup.scanned, lookup.productId)
        }
    }
    fun lookUp(code: ScannedCode, again: Boolean = false) {
        lastKey = code.key
        viewModel.lookUp(code, again)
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
            is LookupState.Looking -> ScannerProgress(stringResource(R.string.lookup_looking, lookup.code.barcode), textTag = "lookup_looking") {
                TextButton(viewModel::cancelLookup, Modifier.testTag("lookup_cancel")) { Text(stringResource(R.string.action_cancel)) }
            }
            is LookupState.Failed -> Failed(
                lookup,
                onScanAgain = viewModel::cancelLookup,
                onTryAgain = { lookUp(lookup.code, again = true) },
                onEnterByHand = {
                    viewModel.cancelLookup()
                    onOpenForm(Scanned(lookup.code.barcode, ScanSource.NOT_LOOKED_UP).withDate(lookup.code), null)
                },
            )
            LookupState.Idle, is LookupState.Done -> Idle({ typing = true }, onAddByHand)
        }
    }
}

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
    cameraControls: @Composable (CameraUiState) -> Unit = {},
    panel: @Composable (CameraUiState) -> Unit,
) {
    val state by camera.state.collectAsStateWithLifecycle()
    val (access, requestCamera) = rememberCameraAccess(state.status)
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
                if (state.hasTorch) {
                    val torchOn = state.torchOn
                    IconButton(onClick = { camera.setTorch(!torchOn) }, Modifier.testTag("torch")) {
                        Icon(
                            painterResource(if (torchOn) R.drawable.ic_flashlight_off else R.drawable.ic_flashlight),
                            contentDescription = stringResource(if (torchOn) R.string.torch_off else R.string.torch_on),
                        )
                    }
                }
            }
        },
    ) { padding ->
        BoxWithConstraints(
            Modifier
                .padding(top = padding.calculateTopPadding())
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            val width = maxWidth
            val height = maxHeight
            val wide = width > height
            val cameraArea: @Composable BoxScope.() -> Unit = {
                if (granted) {
                    CameraView(camera, state.status, reading, config, overlay, hint, highlightWindow, onScanWindow)
                } else {
                    AccessMessage(access, requestCamera, config)
                }
                if (snackbar != null) {
                    NoticeHost(
                        snackbar,
                        Modifier
                            .align(Alignment.BottomCenter)
                            .then(if (wide) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) else Modifier)
                            .testTag("scan_snackbar"),
                    )
                }
            }
            val controls: @Composable (Modifier) -> Unit = { modifier ->
                Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(
                        Modifier
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                            .testTag(config.panelTag),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (granted) cameraControls(state)
                        panel(if (granted) state else CameraUiState())
                    }
                }
            }
            if (!granted && config.combineAccessAndPanel) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).testTag(config.panelTag)) {
                    AccessMessage(access, requestCamera, config) { panel(CameraUiState()) }
                }
            } else if (wide) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight(), content = cameraArea)
                    controls(Modifier.width(minOf(width * 0.45f, 420.dp)).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), content = cameraArea)
                    controls(Modifier.fillMaxWidth().heightIn(max = height * 0.6f))
                }
            }
        }
    }
}

internal class ScannerConfig(
    @param:StringRes val title: Int,
    val screenTag: String,
    val panelTag: String,
    val windowHeightRatio: Float?,
    @param:StringRes val askTitle: Int,
    @param:StringRes val deniedBody: Int,
    @param:StringRes val noneBody: Int,
    @param:StringRes val failedBody: Int,
    @param:StringRes val hint: Int,
    @param:StringRes val slowHint: Int,
    @param:StringRes val description: Int,
    @param:StringRes val askBody: Int = R.string.camera_ask_body,
    val combineAccessAndPanel: Boolean = false,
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

private val BARCODE_PICTURE = PixelSize(1280, 720)

@Composable
private fun rememberCameraAccess(status: CameraStatus): Pair<CameraAccess, () -> Unit> {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val hasCamera = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    fun mayAskAgain() = activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true

    var granted by remember { mutableStateOf(context.cameraGranted()) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    fun refresh(denied: Boolean = false) {
        val before = granted
        granted = context.cameraGranted()
        val rationale = mayAskAgain()
        refused = !granted && (refused || denied || before || rationale)
        blocked = !granted && !rationale && (blocked || denied)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        asking = false
        refresh(denied = !allowed)
    }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose {}
    }
    LaunchedEffect(status) { if (status == CameraStatus.FAILED) refresh() }
    val access = when {
        !hasCamera -> CameraAccess.NONE
        granted -> CameraAccess.GRANTED
        blocked -> CameraAccess.BLOCKED
        refused -> CameraAccess.DENIED
        else -> CameraAccess.ASK
    }
    return access to {
        refresh()
        if (!asking && !blocked && !granted && hasCamera) {
            asking = true
            try {
                launcher.launch(Manifest.permission.CAMERA)
            } catch (_: SecurityException) {
                asking = false
                refresh(denied = true)
            }
        }
    }
}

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
        Message(R.drawable.ic_camera_off, R.string.camera_failed_title, texts.failedBody, "camera_failed")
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
    val windowModifier = if (windowHeightRatio == null) {
        Modifier.onSizeChanged { camera.setViewport(it.width, it.height) }
    } else if (onScanWindow == null) {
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
        if (windowHeightRatio != null) ScanWindow(windowHeightRatio, highlightWindow)
        overlay()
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

private val SCAN_WINDOW_MAX_WIDTH = 340.dp

private fun scanWindowRect(width: Float, height: Float, heightRatio: Float, maxWidth: Float): Rect {
    val windowWidth = minOf(width * 0.8f, maxWidth)
    val windowHeight = minOf(windowWidth * heightRatio, height * 0.5f)
    return Rect((width - windowWidth) / 2, (height - windowHeight) / 2, (width + windowWidth) / 2, (height + windowHeight) / 2)
}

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

@Composable
private fun AccessMessage(access: CameraAccess, onAllow: () -> Unit, texts: ScannerConfig, controls: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current
    var noSettings by remember(access) { mutableStateOf(false) }
    when (access) {
        CameraAccess.ASK -> Message(
            R.drawable.ic_camera, texts.askTitle, texts.askBody, "camera_ask",
            "camera_allow", R.string.camera_allow, controls, onAllow,
        )
        CameraAccess.DENIED -> Message(
            R.drawable.ic_camera_off, R.string.camera_denied_title, texts.deniedBody, "camera_denied",
            "camera_allow", R.string.camera_allow, controls, onAllow,
        )
        CameraAccess.BLOCKED -> if (noSettings) {
            Message(R.drawable.ic_camera_off, R.string.camera_denied_title, R.string.camera_settings_unavailable, "camera_blocked", controls = controls)
        } else Message(
            R.drawable.ic_camera_off, R.string.camera_denied_title, R.string.camera_blocked_body, "camera_blocked",
            "camera_settings", R.string.camera_open_settings, controls,
        ) {
            try {
                openAppSettings(context)
            } catch (_: ActivityNotFoundException) {
                noSettings = true
            } catch (_: SecurityException) {
                noSettings = true
            }
        }
        CameraAccess.NONE -> Message(R.drawable.ic_camera_off, R.string.camera_none_title, texts.noneBody, "camera_none", controls = controls)
        CameraAccess.GRANTED -> Unit
    }
}

@Composable
private fun Message(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    @StringRes body: Int,
    tag: String,
    actionTag: String? = null,
    @StringRes actionLabel: Int? = null,
    controls: (@Composable () -> Unit)? = null,
    onAction: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().background(scheme.surface).verticalScroll(rememberScrollState()).padding(24.dp).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(48.dp), tint = scheme.primary)
        Text(
            stringResource(title),
            Modifier.semantics { heading() },
            color = scheme.onSurface,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(body),
            Modifier.widthIn(max = 480.dp),
            color = scheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        if (onAction != null) {
            Button(onAction, Modifier.testTag(checkNotNull(actionTag))) { Text(stringResource(checkNotNull(actionLabel))) }
        }
        if (controls != null) {
            Column(Modifier.widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { controls() }
        }
    }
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
            ButtonLabel(R.drawable.ic_keyboard, stringResource(R.string.action_type_barcode))
        }
        OutlinedButton(onAddByHand, Modifier.testTag("scan_add_by_hand")) {
            ButtonLabel(R.drawable.ic_pencil_plus, stringResource(R.string.action_add_by_hand))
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
internal fun ScannerActionRow(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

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
    ScannerActionRow {
        TextButton(onScanAgain, Modifier.testTag("scan_again")) { Text(stringResource(R.string.action_scan_again)) }
        OutlinedButton(onEnterByHand, Modifier.testTag("enter_by_hand")) { Text(stringResource(R.string.action_enter_by_hand)) }
        Button(onTryAgain, Modifier.testTag("lookup_try_again")) { Text(stringResource(R.string.action_try_again)) }
    }
}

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

private const val SLOW_HINT_MILLIS = 10_000L
