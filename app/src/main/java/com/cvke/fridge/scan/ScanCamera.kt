package com.cvke.fridge.scan

import android.content.Context
import android.graphics.ImageFormat
import android.media.Image
import android.os.SystemClock
import android.util.Rational
import android.view.Surface
import androidx.camera.core.Camera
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
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.inventory.DateCandidate
import com.cvke.fridge.inventory.DateOrder
import com.cvke.fridge.inventory.PrintedDates
import com.cvke.fridge.lookup.Barcodes
import com.cvke.fridge.lookup.ScannedCode
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import android.util.Size as PixelSize
import java.util.TimeZone
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** What the camera of a scanner does. */
enum class CameraStatus {
    /** The camera opens, or it is closed while the app is not on the screen. */
    STARTING,

    /** The preview shows the picture of the camera, and the reader reads the pictures. */
    RUNNING,

    /** The camera cannot open, for example because another app uses it. */
    FAILED,
}

/**
 * Reads one picture of the camera: the barcode reader or the text recogniser of ML Kit, with the model in the app. The
 * models work with no connection and with no Google Play services.
 */
interface FrameReader<T> {
    /** Reads the camera [image] with the clockwise [rotationDegrees] needed to make it upright. */
    fun read(image: Image, rotationDegrees: Int): Task<T>

    /**
     * Reads the camera [image]. [crop] is the part of the image that the viewfinder shows, in the pixels of the image
     * before the turn. The default reader reads the full image.
     */
    fun read(image: Image, rotationDegrees: Int, crop: PixelRect): Task<T> = read(image, rotationDegrees)

    /** Stops the reader. */
    fun close()
}

/**
 * The camera of a scanner: the preview, and a [FrameReader] that reads the pictures. The pictures stay in memory for the
 * time of one read. The app does not keep them, and does not send them. Each result of the reader goes to [onRead], on
 * the main thread, while the camera is not [isPaused].
 *
 * With [stillCapture], the camera can also take a still picture of high resolution in memory ([captureStill]). The
 * preview, the reader, and the still capture then share one view port with the aspect ratio of the viewfinder
 * ([setViewport]), so the three show the same part of the scene. The camera opens after the first [setViewport].
 *
 * Call [run] in a coroutine while the scanner is on the screen, and [close] when the scanner goes away.
 *
 * @param resolution The size of the pictures for the reader. A larger picture shows smaller text, and the reader is
 *   slower.
 */
class ScanCamera<T>(
    private val reader: FrameReader<T>,
    resolution: PixelSize,
    stillCapture: Boolean = false,
    private val onRead: (T) -> Unit,
) {
    private val preview = Preview.Builder().build()

    private val analysis = ImageAnalysis.Builder()
        .setResolutionSelector(
            ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(resolution, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build(),
        )
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()

    private val capture: ImageCapture? = if (stillCapture) {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
    } else {
        null
    }

    private val analysisThread: ExecutorService = Executors.newSingleThreadExecutor()
    private val stillThread: ExecutorService? = if (stillCapture) Executors.newSingleThreadExecutor() else null
    private val paused = AtomicBoolean(false)

    /** The aspect ratio of the viewfinder, as its width and height in pixels. */
    private val viewport = MutableStateFlow<Pair<Int, Int>?>(null)

    @Volatile
    private var displayRotation = Surface.ROTATION_0

    private val _surfaceRequest = MutableStateFlow<SurfaceRequest?>(null)

    /** The request of the preview for a surface. The viewfinder shows the preview on it. */
    val surfaceRequest: StateFlow<SurfaceRequest?> = _surfaceRequest.asStateFlow()

    private val _status = MutableStateFlow(CameraStatus.STARTING)
    val status: StateFlow<CameraStatus> = _status.asStateFlow()

    private val _hasTorch = MutableStateFlow(false)

    /** True when the camera has a flash that can stay on as a light. */
    val hasTorch: StateFlow<Boolean> = _hasTorch.asStateFlow()

    private val _torchOn = MutableStateFlow(false)
    val torchOn: StateFlow<Boolean> = _torchOn.asStateFlow()

    private val _zoomRatio = MutableStateFlow(1f)

    /** The current camera zoom ratio, starting at 1x. */
    val zoomRatio: StateFlow<Float> = _zoomRatio.asStateFlow()

    private val _maxZoomRatio = MutableStateFlow(1f)

    /** The largest zoom ratio the camera supports. */
    val maxZoomRatio: StateFlow<Float> = _maxZoomRatio.asStateFlow()

    private val _canCapture = MutableStateFlow(false)

    /** True when the camera is open with the still capture ([captureStill]). */
    val canCapture: StateFlow<Boolean> = _canCapture.asStateFlow()

    private var minZoomRatio = 1f
    private var camera: Camera? = null
    private var meteringPoints: SurfaceOrientedMeteringPointFactory? = null

    init {
        preview.setSurfaceProvider { request ->
            _surfaceRequest.value = request
            meteringPoints = SurfaceOrientedMeteringPointFactory(request.resolution.width.toFloat(), request.resolution.height.toFloat())
        }
        analysis.setAnalyzer(analysisThread, ::analyze)
    }

    /** True while the scanner does not want reads, for example during a lookup. The reader then does no work. */
    var isPaused: Boolean
        get() = paused.get()
        set(value) = paused.set(value)

    /**
     * Opens the back camera for the [owner], or the front camera when the device has no back camera, and keeps it
     * open until the coroutine is cancelled. The camera closes by itself while the [owner] is stopped. CameraX binds
     * the camera on the main thread only, so the function runs there, also when the caller resumes on another thread.
     *
     * With still capture, the camera opens again when the aspect ratio of the viewfinder changes much, for example in
     * a window of a different shape.
     */
    suspend fun run(context: Context, owner: LifecycleOwner): Unit = withContext(Dispatchers.Main.immediate) {
        val provider = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _status.value = CameraStatus.FAILED
            return@withContext
        }
        if (capture == null) {
            bindAndWait(provider, owner, null)
        } else {
            viewport.filterNotNull().distinctUntilChanged(::similarAspect).collectLatest { size -> bindAndWait(provider, owner, size) }
        }
    }

    /** Binds the use cases, with a view port of [viewportSize] for still capture, until the coroutine is cancelled. */
    private suspend fun bindAndWait(provider: ProcessCameraProvider, owner: LifecycleOwner, viewportSize: Pair<Int, Int>?) {
        val selector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA).firstOrNull { camera ->
            try {
                provider.hasCamera(camera)
            } catch (_: Exception) {
                false
            }
        }
        val bound = selector?.let { bind(provider, owner, it, viewportSize) }
        if (bound == null) {
            // No camera that CameraX can use, or the camera cannot be bound.
            _status.value = CameraStatus.FAILED
            return
        }
        camera = bound
        _hasTorch.value = bound.cameraInfo.hasFlashUnit()
        val observer = Observer<CameraState> { state ->
            _status.value = when {
                state.error != null -> CameraStatus.FAILED
                state.type == CameraState.Type.OPEN -> CameraStatus.RUNNING
                else -> CameraStatus.STARTING
            }
        }
        val zoomObserver = Observer<ZoomState> { state ->
            minZoomRatio = state.minZoomRatio
            _maxZoomRatio.value = state.maxZoomRatio
            _zoomRatio.value = state.zoomRatio
        }
        bound.cameraInfo.cameraState.observe(owner, observer)
        bound.cameraInfo.zoomState.observe(owner, zoomObserver)
        try {
            awaitCancellation()
        } finally {
            bound.cameraInfo.cameraState.removeObserver(observer)
            bound.cameraInfo.zoomState.removeObserver(zoomObserver)
            provider.unbind(*listOfNotNull(preview, analysis, capture).toTypedArray())
            camera = null
            _canCapture.value = false
            _surfaceRequest.value = null
            _torchOn.value = false
            _zoomRatio.value = 1f
            _maxZoomRatio.value = 1f
            minZoomRatio = 1f
            _status.value = CameraStatus.STARTING
        }
    }

    /**
     * Binds the use cases. With still capture, the preview, the reader, and the capture share a view port. When the
     * camera cannot give the three at the same time, the capture with the preview comes first (the capture button
     * still works), then the reader with the preview.
     */
    private fun bind(provider: ProcessCameraProvider, owner: LifecycleOwner, selector: CameraSelector, viewportSize: Pair<Int, Int>?): Camera? {
        val capture = capture
        if (capture == null || viewportSize == null) {
            return try {
                provider.bindToLifecycle(owner, selector, preview, analysis)
            } catch (_: Exception) {
                null
            }
        }
        val port = ViewPort.Builder(Rational(viewportSize.first, viewportSize.second), displayRotation)
            .setScaleType(ViewPort.FILL_CENTER)
            .build()
        for (useCases in listOf(listOf(preview, analysis, capture), listOf(preview, capture), listOf(preview, analysis))) {
            val group = UseCaseGroup.Builder().setViewPort(port).apply { useCases.forEach(::addUseCase) }.build()
            try {
                val bound = provider.bindToLifecycle(owner, selector, group)
                _canCapture.value = capture in useCases
                return bound
            } catch (_: Exception) {
                provider.unbind(preview, analysis, capture)
            }
        }
        return null
    }

    /**
     * The size of the viewfinder in pixels. With still capture, the view port takes its aspect ratio, so that the
     * reader and the still picture see what the viewfinder shows.
     */
    fun setViewport(width: Int, height: Int) {
        if (width > 0 && height > 0) viewport.value = width to height
    }

    /**
     * The rotation of the display, a [android.view.Surface] rotation value. A turn of the display by 180 degrees does
     * not make the activity again, so the screen gives the new rotation to the preview and to the reader.
     */
    fun setTargetRotation(rotation: Int) {
        displayRotation = rotation
        preview.targetRotation = rotation
        analysis.targetRotation = rotation
        capture?.targetRotation = rotation
    }

    /**
     * Takes a still picture of high resolution, in memory: the app writes no file. The result is null when the camera
     * has no still capture, or when the capture fails.
     */
    suspend fun captureStill(): CapturedStill? = withContext(Dispatchers.Main.immediate) {
        val capture = capture
        val executor = stillThread
        if (capture == null || executor == null || !_canCapture.value) return@withContext null
        suspendCancellableCoroutine { continuation ->
            capture.takePicture(
                executor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val still = try {
                            image.toCapturedStill()
                        } catch (_: Exception) {
                            null
                        } finally {
                            image.close()
                        }
                        if (continuation.isActive) continuation.resume(still)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (continuation.isActive) continuation.resume(null)
                    }
                },
            )
        }
    }

    /** Turns the light of the camera on or off. */
    fun setTorch(on: Boolean) {
        val control = camera?.cameraControl ?: return
        if (!_hasTorch.value) return
        control.enableTorch(on)
        _torchOn.value = on
    }

    /** Sets the camera zoom ratio, clamped to the limits of the camera. */
    fun setZoom(ratio: Float) {
        val control = camera?.cameraControl ?: return
        val target = ratio.coerceIn(minZoomRatio, _maxZoomRatio.value)
        control.setZoomRatio(target)
    }

    /** Scales the current camera zoom ratio by [scaleFactor]. */
    fun zoomBy(scaleFactor: Float) {
        setZoom(_zoomRatio.value * scaleFactor)
    }

    /** Focuses the camera on a point of the preview surface, in the pixels of [SurfaceRequest.getResolution]. */
    fun focus(x: Float, y: Float) {
        val control = camera?.cameraControl ?: return
        val point = meteringPoints?.createPoint(x, y) ?: return
        control.startFocusAndMetering(FocusMeteringAction.Builder(point).setAutoCancelDuration(3, TimeUnit.SECONDS).build())
    }

    /** Stops the reader. Call it one time, when the scanner goes away. */
    fun close() {
        analysis.clearAnalyzer()
        reader.close()
        analysisThread.shutdown()
        stillThread?.shutdown()
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun analyze(proxy: ImageProxy) {
        val image = proxy.image
        if (paused.get() || image == null) {
            proxy.close()
            return
        }
        val crop = proxy.cropRect.let { PixelRect(it.left, it.top, it.right, it.bottom) }
        reader.read(image, proxy.imageInfo.rotationDegrees, crop)
            .addOnSuccessListener { result -> if (!paused.get()) onRead(result) }
            // The next picture comes when this one is closed.
            .addOnCompleteListener { proxy.close() }
    }

    private companion object {
        /** True when two sizes of the viewfinder have nearly the same aspect ratio: no new view port is necessary. */
        fun similarAspect(a: Pair<Int, Int>, b: Pair<Int, Int>): Boolean {
            val first = a.first.toFloat() / a.second
            val second = b.first.toFloat() / b.second
            return abs(first - second) / maxOf(first, second) < ASPECT_TOLERANCE
        }

        /** The change of the aspect ratio that opens the camera again with a new view port. */
        const val ASPECT_TOLERANCE = 0.25f
    }
}

/** The still picture of [this] proxy in memory: the JPEG bytes, or a bitmap for another format. */
private fun ImageProxy.toCapturedStill(): CapturedStill {
    val crop = cropRect.let { PixelRect(it.left, it.top, it.right, it.bottom) }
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

/**
 * The barcode reader of the scanner. It reads the barcodes of retail packages (EAN-13, EAN-8, UPC-A, UPC-E) and the
 * GS1 2D barcodes (GS1 DataMatrix, and a QR Code or a Data Matrix with a GS1 Digital Link URI). It gives each barcode
 * with a correct check digit in the form of [Barcodes], with the printed date of GS1 data ([Gs1]). A QR Code with no
 * GS1 data, for example a web link, gives nothing: the app does not open it.
 *
 * @param today The date of today, for the century of a GS1 date.
 */
class BarcodeFrameReader(private val today: () -> CalendarDate = ::deviceToday) : FrameReader<List<ScannedCode>> {
    private val scanner = retailBarcodeReader()
    private val parseExecutor = Dispatchers.Default.asExecutor()

    override fun read(image: Image, rotationDegrees: Int): Task<List<ScannedCode>> =
        scanner.process(InputImage.fromMediaImage(image, rotationDegrees))
            .continueWith(parseExecutor) { task -> task.result.mapNotNull { it.scannedCode(today()) } }

    override fun close() = scanner.close()
}

/**
 * The result of one live frame of the date scanner.
 *
 * @property candidates The dates in the text near the scan window.
 * @property observation What the auto capture needs from the frame ([AutoCaptureGate]).
 * @property debug The diagnostic data of the frame, in debug builds with the inspector on, else null.
 */
data class DateFrameResult(
    val candidates: List<DateCandidate>,
    val observation: LiveObservation? = null,
    val debug: DateScanDebugFrame? = null,
)

/**
 * Diagnostic snapshot of one live frame for the debug build inspector. The rectangles are in fractions of the upright
 * frame: [visible] is the part that the viewfinder shows, [window] is the scan window, and [band] is the part that the
 * date parser reads.
 */
data class DateScanDebugFrame(
    val frameNumber: Int,
    val frameWidth: Int,
    val frameHeight: Int,
    val durationMillis: Long,
    val sharpness: Float,
    val visible: NormalizedRect,
    val window: NormalizedRect,
    val band: NormalizedRect,
    val rawInBandLines: List<String>,
    val mergedLines: List<String>,
    val outOfBandLines: List<String>,
    val windowLines: List<String>,
    val boxes: List<NormalizedBox>,
    val candidates: List<DateCandidate>,
)

/**
 * Stage 1 of the date scanner: the fast live reader. It reads each frame one time with the text recogniser, with no
 * image processing, and gives the dates in the text near the scan window and what [AutoCaptureGate] needs: the text
 * in the scan window, its box, and the sharpness of the window ([Sharpness]). The slow passes are in
 * [StillDateReader], for a still picture only.
 *
 * @param window The scan window on the viewfinder, or null before the viewfinder has a size. With no window, the
 *   reader uses [DateScanBand].
 */
class DateFrameReader(
    private val order: () -> DateOrder,
    private val window: () -> ScanWindowSpec? = { null },
    private val today: () -> CalendarDate = ::deviceToday,
    private val captureDebug: () -> Boolean = { false },
) : FrameReader<DateFrameResult> {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val parseExecutor = Dispatchers.Default.asExecutor()
    private val frameCounter = AtomicInteger(0)

    override fun read(image: Image, rotationDegrees: Int): Task<DateFrameResult> =
        read(image, rotationDegrees, PixelRect(0, 0, image.width, image.height))

    override fun read(image: Image, rotationDegrees: Int, crop: PixelRect): Task<DateFrameResult> {
        val startNanos = SystemClock.elapsedRealtimeNanos()
        val frameNum = frameCounter.incrementAndGet()
        val debug = captureDebug()
        val (width, height) = ScanGeometry.uprightSize(image.width, image.height, rotationDegrees)
        val safeCrop = if (crop.isEmpty) PixelRect(0, 0, image.width, image.height) else crop
        val (cropWidth, cropHeight) = ScanGeometry.uprightSize(safeCrop.width, safeCrop.height, rotationDegrees)
        val windowInCrop = window()?.let { ScanGeometry.windowInImage(it, cropWidth, cropHeight) } ?: NormalizedRect.BAND
        val windowPixels = ScanGeometry.cropToBuffer(windowInCrop, safeCrop, rotationDegrees)
        val windowRect = ScanGeometry.bufferToUpright(windowPixels, image.width, image.height, rotationDegrees)
        val visible = ScanGeometry.bufferToUpright(safeCrop, image.width, image.height, rotationDegrees)
        // The label words of a date are often on the line above or below it.
        val band = windowRect.expand(horizontal = 0.03f, vertical = 0.5f)
        val gateWindow = windowRect.expand(horizontal = 0f, vertical = 0.15f)
        val sharpness = if (image.format == ImageFormat.YUV_420_888 && image.planes.isNotEmpty()) {
            val plane = image.planes[0]
            Sharpness.score(plane.buffer, plane.rowStride, plane.pixelStride, windowPixels)
        } else {
            0f
        }

        return recognizer.process(InputImage.fromMediaImage(image, rotationDegrees)).continueWith(parseExecutor) { task ->
            val boxes = task.result.textBlocks.flatMap { block ->
                block.lines.map { line ->
                    val rect = line.boundingBox
                    RecognizedBox(line.text, rect?.left ?: 0, rect?.top ?: 0, rect?.right ?: 0, rect?.bottom ?: 0)
                }
            }
            val layout = DateLineLayout.extract(boxes, width, height, filterToBand = true, band = band)
            val candidates = if (layout.mergedLines.isEmpty()) {
                emptyList()
            } else {
                PrintedDates.read(layout.mergedLines, today(), order())
            }
            val inWindow = boxes.filter { box ->
                box.text.any(Char::isLetterOrDigit) && box.right > box.left && box.bottom > box.top &&
                    gateWindow.contains(box.centerX / width, box.centerY / height)
            }
            val textBox = inWindow
                .map { NormalizedRect(it.left.toFloat() / width, it.top.toFloat() / height, it.right.toFloat() / width, it.bottom.toFloat() / height) }
                .reduceOrNull(NormalizedRect::union)
            val windowLines = DateLineLayout.mergeVisualRows(inWindow.map { it.copy(text = it.text.trim()) })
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
                        visible = visible,
                        window = windowRect,
                        band = band,
                        rawInBandLines = layout.rawInBand,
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

/** The barcode reader of ML Kit for the formats of retail packages and the GS1 2D barcodes. */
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

/** The barcode of a read of a retail format in the form of [Barcodes], or null for another format or a wrong check digit. */
internal fun Barcode.retailBarcode(): String? {
    val format = retailFormat(format) ?: return null
    return rawValue?.let { Barcodes.fromScan(format, it) }
}

/** The read of a retail barcode or of a GS1 2D barcode, or null for another code ([scannedCode]). */
internal fun Barcode.scannedCode(today: CalendarDate): ScannedCode? = scannedCode(format, rawValue, today)

/** The date of now in the time zone of the device. */
fun deviceToday(): CalendarDate {
    val now = System.currentTimeMillis()
    return checkNotNull(CalendarDate.ofInstant(now, TimeZone.getDefault().getOffset(now) / 1000)) { "The clock is out of range" }
}
