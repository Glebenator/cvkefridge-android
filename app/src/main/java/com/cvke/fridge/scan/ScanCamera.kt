// Connect the scanner preview to live analysis or a single photo in memory.
package com.cvke.fridge.scan

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.media.Image
import android.os.SystemClock
import android.util.Rational
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.ZoomState
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.inventory.DateCandidate
import com.cvke.fridge.inventory.DateOrder
import com.cvke.fridge.inventory.PrintedDates
import com.cvke.fridge.lookup.ScannedCode
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import android.util.Size as PixelSize
import java.util.TimeZone
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

internal fun Context.cameraGranted() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

enum class CameraStatus {
    STARTING,

    RUNNING,

    FAILED,
}

data class CameraUiState(
    val status: CameraStatus = CameraStatus.STARTING,
    val hasTorch: Boolean = false,
    val torchOn: Boolean = false,
    val zoomRatio: Float = 1f,
    val maxZoomRatio: Float = 1f,
    val canCapture: Boolean = false,
)

interface FrameReader<T> {
    fun read(image: Image, rotationDegrees: Int, crop: PixelRect): Task<T>

    fun close()
}

class ScanCamera<T>(
    private val reader: FrameReader<T>?,
    resolution: PixelSize,
    stillCapture: Boolean = false,
    private val onRead: ScanCamera<T>.(T) -> Unit = {},
) {
    private val preview = Preview.Builder().build()

    private val analysis = if (reader == null) null else ImageAnalysis.Builder()
        .setResolutionSelector(
            ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(resolution, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build(),
        )
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()

    private val capture: ImageCapture? = if (stillCapture) {
        val builder = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
        if (reader == null) {
            val strategy = ResolutionStrategy(resolution, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
            builder.setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(strategy).build())
        }
        builder.build()
    } else {
        null
    }

    private val analysisThread: ExecutorService? = if (reader == null) null else Executors.newSingleThreadExecutor()

    private val viewport = MutableStateFlow<Pair<Int, Int>?>(null)

    @Volatile
    private var displayRotation = Surface.ROTATION_0

    private val _surfaceRequest = MutableStateFlow<SurfaceRequest?>(null)

    val surfaceRequest: StateFlow<SurfaceRequest?> = _surfaceRequest.asStateFlow()

    private val _state = MutableStateFlow(CameraUiState())
    val state: StateFlow<CameraUiState> = _state.asStateFlow()

    private var minZoomRatio = 1f
    private var camera: Camera? = null
    private var application: Context? = null
    private var meteringPoints: SurfaceOrientedMeteringPointFactory? = null

    init {
        preview.setSurfaceProvider { request ->
            _surfaceRequest.value = request
            meteringPoints = SurfaceOrientedMeteringPointFactory(request.resolution.width.toFloat(), request.resolution.height.toFloat())
        }
        if (analysisThread != null) analysis?.setAnalyzer(analysisThread, ::analyze)
    }

    @Volatile
    var isPaused = false

    private fun allowed(): Boolean {
        if (application?.cameraGranted() == true) return true
        _state.value = CameraUiState(status = CameraStatus.FAILED)
        return false
    }

    suspend fun run(context: Context, owner: LifecycleOwner): Unit = withContext(Dispatchers.Main.immediate) {
        application = context.applicationContext
        _state.value = CameraUiState()
        if (!allowed()) return@withContext
        val provider = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _state.update { it.copy(status = CameraStatus.FAILED) }
            return@withContext
        }
        if (capture == null) {
            bindAndWait(provider, owner, null)
        } else {
            viewport.filterNotNull().distinctUntilChanged(::similarAspect).collectLatest { size -> bindAndWait(provider, owner, size) }
        }
    }

    private suspend fun bindAndWait(provider: ProcessCameraProvider, owner: LifecycleOwner, viewportSize: Pair<Int, Int>?) {
        if (!allowed()) return
        val selector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA).firstOrNull { camera ->
            runCatching { provider.hasCamera(camera) }.getOrDefault(false)
        }
        val bound = selector?.let { bind(provider, owner, it, viewportSize) }
        if (bound == null) {
            _state.update { it.copy(status = CameraStatus.FAILED) }
            return
        }
        camera = bound
        _state.update { it.copy(hasTorch = bound.cameraInfo.hasFlashUnit()) }
        val observer = Observer<CameraState> { state ->
            val status = when {
                state.error != null -> CameraStatus.FAILED
                state.type == CameraState.Type.OPEN -> CameraStatus.RUNNING
                else -> CameraStatus.STARTING
            }
            _state.update { it.copy(status = status) }
        }
        val zoomObserver = Observer<ZoomState> { state ->
            minZoomRatio = state.minZoomRatio
            _state.update { it.copy(zoomRatio = state.zoomRatio, maxZoomRatio = state.maxZoomRatio) }
        }
        try {
            bound.cameraInfo.cameraState.observe(owner, observer)
            bound.cameraInfo.zoomState.observe(owner, zoomObserver)
            awaitCancellation()
        } finally {
            bound.cameraInfo.cameraState.removeObserver(observer)
            bound.cameraInfo.zoomState.removeObserver(zoomObserver)
            provider.unbind(*listOfNotNull(preview, analysis, capture).toTypedArray())
            camera = null
            _surfaceRequest.value = null
            minZoomRatio = 1f
            _state.value = CameraUiState()
        }
    }

    private fun bind(provider: ProcessCameraProvider, owner: LifecycleOwner, selector: CameraSelector, viewportSize: Pair<Int, Int>?): Camera? {
        val capture = capture
        if (capture == null || viewportSize == null) {
            return runCatching { provider.bindToLifecycle(owner, selector, preview, checkNotNull(analysis)) }.getOrNull()
        }
        val port = ViewPort.Builder(Rational(viewportSize.first, viewportSize.second), displayRotation)
            .setScaleType(ViewPort.FILL_CENTER)
            .build()
        val options = if (analysis == null) listOf(listOf(preview, capture))
        else listOf(listOf(preview, analysis, capture), listOf(preview, capture), listOf(preview, analysis))
        for (useCases in options) {
            if (!allowed()) return null
            val group = UseCaseGroup.Builder().setViewPort(port).apply { useCases.forEach(::addUseCase) }.build()
            runCatching { provider.bindToLifecycle(owner, selector, group) }
                .onSuccess { bound ->
                    _state.update { it.copy(canCapture = capture in useCases) }
                    return bound
                }
                .onFailure { provider.unbind(*useCases.toTypedArray()) }
        }
        return null
    }

    fun setViewport(width: Int, height: Int) {
        if (width > 0 && height > 0) viewport.value = width to height
    }

    fun setTargetRotation(rotation: Int) {
        displayRotation = rotation
        preview.targetRotation = rotation
        analysis?.targetRotation = rotation
        capture?.targetRotation = rotation
    }

    suspend fun captureStill(): CapturedStill? = suspendCancellableCoroutine { continuation ->
        Dispatchers.Main.immediate.asExecutor().execute {
            if (!continuation.isActive) return@execute
            val capture = capture
            if (capture == null || !state.value.canCapture || !allowed()) {
                continuation.resume(null)
                return@execute
            }
            val callback = object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val still = try {
                        if (continuation.isActive && allowed()) image.toCapturedStill() else null
                    } catch (_: Exception) {
                        null
                    } finally {
                        image.close()
                    }
                    continuation.resume(still) { _, unused, _ -> unused?.bitmap?.recycle() }
                }

                override fun onError(exception: ImageCaptureException) {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
            try {
                capture.takePicture(Dispatchers.Default.asExecutor(), callback)
            } catch (_: RuntimeException) {
                _state.value = CameraUiState(status = CameraStatus.FAILED)
                if (continuation.isActive) continuation.resume(null)
            }
        }
    }

    private inline fun controlCamera(operation: (CameraControl) -> Unit) {
        val control = camera?.cameraControl ?: return
        if (!allowed()) return
        try {
            operation(control)
        } catch (_: SecurityException) {
            _state.value = CameraUiState(status = CameraStatus.FAILED)
        }
    }

    fun setTorch(on: Boolean) = controlCamera { control ->
        if (!state.value.hasTorch) return@controlCamera
        control.enableTorch(on)
        _state.update { it.copy(torchOn = on) }
    }

    fun setZoom(ratio: Float) = controlCamera { control ->
        val target = ratio.coerceIn(minZoomRatio, state.value.maxZoomRatio)
        control.setZoomRatio(target)
    }

    fun zoomBy(scaleFactor: Float) {
        setZoom(state.value.zoomRatio * scaleFactor)
    }

    fun focus(x: Float, y: Float) = controlCamera { control ->
        val point = meteringPoints?.createPoint(x, y) ?: return@controlCamera
        control.startFocusAndMetering(FocusMeteringAction.Builder(point).setAutoCancelDuration(3, TimeUnit.SECONDS).build())
    }

    fun close() {
        isPaused = true
        analysis?.clearAnalyzer()
        reader?.close()
        analysisThread?.shutdown()
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun analyze(proxy: ImageProxy) {
        val result = try {
            val image = proxy.image
            if (isPaused || image == null || reader == null) null
            else reader.read(image, proxy.imageInfo.rotationDegrees, proxy.cropRect.toPixelRect())
        } catch (_: Exception) {
            null
        }
        if (result == null) {
            proxy.close()
            return
        }
        result.addOnCompleteListener { task ->
            proxy.close()
            if (!isPaused && task.isSuccessful) onRead(task.result)
        }
    }

    private companion object {
        fun similarAspect(a: Pair<Int, Int>, b: Pair<Int, Int>): Boolean {
            val first = a.first.toFloat() / a.second
            val second = b.first.toFloat() / b.second
            return abs(first - second) / maxOf(first, second) < ASPECT_TOLERANCE
        }

        const val ASPECT_TOLERANCE = 0.25f
    }
}

private fun Rect.toPixelRect() = PixelRect(left, top, right, bottom)

private fun ImageProxy.toCapturedStill(): CapturedStill {
    val crop = cropRect.toPixelRect()
    val rotation = imageInfo.rotationDegrees
    return if (format == ImageFormat.JPEG && planes.isNotEmpty()) {
        val buffer = planes[0].buffer.duplicate()
        buffer.rewind()
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        CapturedStill(jpeg = bytes, bitmap = null, bufferWidth = width, bufferHeight = height, crop = crop, rotationDegrees = rotation)
    } else {
        CapturedStill(jpeg = null, bitmap = toBitmap(), bufferWidth = width, bufferHeight = height, crop = crop, rotationDegrees = rotation)
    }
}

class BarcodeFrameReader(private val today: () -> CalendarDate = ::deviceToday) : FrameReader<List<ScannedCode>> {
    private val scanner = retailBarcodeReader()
    private val parseExecutor = Dispatchers.Default.asExecutor()

    override fun read(image: Image, rotationDegrees: Int, crop: PixelRect): Task<List<ScannedCode>> =
        scanner.process(InputImage.fromMediaImage(image, rotationDegrees))
            .continueWith(parseExecutor) { task -> task.result.mapNotNull { it.scannedCode(today()) } }

    override fun close() = scanner.close()
}

data class DateFrameResult(
    val candidates: List<DateCandidate>,
    val observation: LiveObservation? = null,
    val debug: DateScanDebugFrame? = null,
)

data class DateScanDebugFrame(
    val frameNumber: Int,
    val frameWidth: Int,
    val frameHeight: Int,
    val durationMillis: Long,
    val sharpness: Float,
    val visible: NormalizedRect,
    val window: NormalizedRect,
    val band: NormalizedRect,
    val mergedLines: List<String>,
    val outOfBandLines: List<String>,
    val windowLines: List<String>,
    val boxes: List<NormalizedBox>,
    val candidates: List<DateCandidate>,
)

class DateFrameReader(
    private val order: () -> DateOrder,
    private val window: () -> ScanWindowSpec? = { null },
    private val today: () -> CalendarDate = ::deviceToday,
    private val captureDebug: () -> Boolean = { false },
) : FrameReader<DateFrameResult> {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val parseExecutor = Dispatchers.Default.asExecutor()
    private val frameCounter = AtomicInteger(0)

    override fun read(image: Image, rotationDegrees: Int, crop: PixelRect): Task<DateFrameResult> {
        val startNanos = SystemClock.elapsedRealtimeNanos()
        val frameNum = frameCounter.incrementAndGet()
        val debug = captureDebug()
        val (width, height) = ScanGeometry.uprightSize(image.width, image.height, rotationDegrees)
        val safeCrop = if (crop.isEmpty) PixelRect(0, 0, image.width, image.height) else crop
        val windowInCrop = ScanGeometry.windowInCrop(window(), safeCrop, rotationDegrees)
        val windowPixels = ScanGeometry.cropToBuffer(windowInCrop, safeCrop, rotationDegrees)
        val windowRect = ScanGeometry.bufferToUpright(windowPixels, image.width, image.height, rotationDegrees)
        val band = windowRect.expand(horizontal = 0.03f, vertical = 0.5f)
        val gateWindow = windowRect.expand(horizontal = 0f, vertical = 0.15f)
        val sharpness = if (image.format == ImageFormat.YUV_420_888 && image.planes.isNotEmpty()) {
            val plane = image.planes[0]
            Sharpness.score(plane.buffer, plane.rowStride, plane.pixelStride, windowPixels)
        } else {
            0f
        }

        return recognizer.process(InputImage.fromMediaImage(image, rotationDegrees)).continueWith(parseExecutor) { task ->
            val boxes = task.result.toRecognizedBoxes()
            val layout = DateLineLayout.extract(boxes, width, height, band)
            val candidates = if (layout.mergedLines.isEmpty()) {
                emptyList()
            } else {
                PrintedDates.read(layout.mergedLines, today(), order())
            }
            val inWindow = boxes.filter { box ->
                box.text.any(Char::isLetterOrDigit) && box.hasBounds &&
                    gateWindow.contains(box.centerX / width, box.centerY / height)
            }
            val textBox = inWindow
                .map { NormalizedRect(it.left.toFloat() / width, it.top.toFloat() / height, it.right.toFloat() / width, it.bottom.toFloat() / height) }
                .reduceOrNull(NormalizedRect::union)
            val windowLines = DateLineLayout.mergeVisualRows(inWindow)
            val observation = LiveObservation(windowLines, textBox, sharpness, hasDate = candidates.isNotEmpty())
            DateFrameResult(
                candidates = candidates,
                observation = observation,
                debug = if (debug) {
                    DateScanDebugFrame(
                        frameNumber = frameNum,
                        frameWidth = width,
                        frameHeight = height,
                        durationMillis = (SystemClock.elapsedRealtimeNanos() - startNanos) / 1_000_000L,
                        sharpness = sharpness,
                        visible = ScanGeometry.bufferToUpright(safeCrop, image.width, image.height, rotationDegrees),
                        window = windowRect,
                        band = band,
                        mergedLines = layout.mergedLines,
                        outOfBandLines = layout.rawOutOfBand,
                        windowLines = windowLines,
                        boxes = layout.boxes,
                        candidates = candidates,
                    )
                } else {
                    null
                },
            )
        }
    }

    override fun close() = recognizer.close()
}

internal fun retailBarcodeReader(): BarcodeScanner = BarcodeScanning.getClient(
    BarcodeScannerOptions.Builder()
        .setBarcodeFormats(
            Barcode.FORMAT_EAN_13,
            Barcode.FORMAT_EAN_8,
            Barcode.FORMAT_UPC_A,
            Barcode.FORMAT_UPC_E,
            Barcode.FORMAT_DATA_MATRIX,
            Barcode.FORMAT_QR_CODE,
        )
        .build(),
)

internal fun Text.toRecognizedBoxes(): List<RecognizedBox> = textBlocks.flatMap { block ->
    block.lines.map { line ->
        val rect = line.boundingBox
        RecognizedBox(line.text.trim(), rect?.left ?: 0, rect?.top ?: 0, rect?.right ?: 0, rect?.bottom ?: 0)
    }
}

internal fun Barcode.scannedCode(today: CalendarDate): ScannedCode? = scannedCode(format, rawValue, today)

fun deviceToday(): CalendarDate {
    val now = System.currentTimeMillis()
    return checkNotNull(CalendarDate.ofInstant(now, TimeZone.getDefault().getOffset(now) / 1000)) { "The clock is out of range" }
}
