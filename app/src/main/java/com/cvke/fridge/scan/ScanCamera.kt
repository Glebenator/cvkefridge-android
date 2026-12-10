package com.cvke.fridge.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.os.SystemClock
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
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
import com.google.android.gms.tasks.Tasks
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    /** Stops the reader. */
    fun close()
}

/**
 * The camera of a scanner: the preview, and a [FrameReader] that reads the pictures. The pictures stay in memory for the
 * time of one read. The app does not keep them, and does not send them. Each result of the reader goes to [onRead], on
 * the main thread, while the camera is not [isPaused].
 *
 * Call [run] in a coroutine while the scanner is on the screen, and [close] when the scanner goes away.
 *
 * @param resolution The size of the pictures for the reader. A larger picture shows smaller text, and the reader is
 *   slower.
 */
class ScanCamera<T>(private val reader: FrameReader<T>, resolution: PixelSize, private val onRead: (T) -> Unit) {
    private val preview = Preview.Builder().build()

    private val analysis = ImageAnalysis.Builder()
        .setResolutionSelector(
            ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(resolution, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build(),
        )
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()

    private val analysisThread: ExecutorService = Executors.newSingleThreadExecutor()
    private val paused = AtomicBoolean(false)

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
        val bound = try {
            val selector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA).first(provider::hasCamera)
            provider.bindToLifecycle(owner, selector, preview, analysis)
        } catch (_: Exception) {
            // No camera that CameraX can use, or the camera cannot be bound.
            _status.value = CameraStatus.FAILED
            return@withContext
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
            provider.unbind(preview, analysis)
            camera = null
            _surfaceRequest.value = null
            _torchOn.value = false
            _zoomRatio.value = 1f
            _maxZoomRatio.value = 1f
            minZoomRatio = 1f
            _status.value = CameraStatus.STARTING
        }
    }

    /**
     * The rotation of the display, a [android.view.Surface] rotation value. A turn of the display by 180 degrees does
     * not make the activity again, so the screen gives the new rotation to the preview and to the reader.
     */
    fun setTargetRotation(rotation: Int) {
        preview.targetRotation = rotation
        analysis.targetRotation = rotation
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
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun analyze(proxy: ImageProxy) {
        val image = proxy.image
        if (paused.get() || image == null) {
            proxy.close()
            return
        }
        reader.read(image, proxy.imageInfo.rotationDegrees)
            .addOnSuccessListener { result -> if (!paused.get()) onRead(result) }
            // The next picture comes when this one is closed.
            .addOnCompleteListener { proxy.close() }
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

/** Result of reading one camera frame on the date scanner, with optional debug telemetry in debug builds. */
data class DateFrameResult(
    val candidates: List<DateCandidate>,
    val debug: DateScanDebugFrame? = null,
)

/** Diagnostic snapshot of one processed frame for the debug build inspector. Null when debug inspection is off. */
data class DateScanDebugFrame(
    val frameNumber: Int,
    val frameWidth: Int,
    val frameHeight: Int,
    val durationMillis: Long,
    val passLabel: String,
    val rawInBandLines: List<String>,
    val mergedLines: List<String>,
    val outOfBandLines: List<String>,
    val fallbackPassLabel: String?,
    val fallbackMergedLines: List<String>,
    val boxes: List<NormalizedBox>,
    val candidates: List<DateCandidate>,
    val enhancedPreview: Bitmap?,
)

/**
 * The text recogniser and date parser of the date scanner, for the Latin alphabet.
 *
 * Pass 1 reads the raw camera frame directly (fast path for crisp solid print), filters text to [DateScanBand], and
 * merges fragments on the same visual row. When Pass 1 finds no dates, Pass 2 crops the scan band from the Y plane,
 * applies dot-matrix smoothing and local contrast normalization ([DotMatrixEnhancer]), and runs ML Kit again off the
 * main thread.
 */
class DateFrameReader(
    private val order: () -> DateOrder,
    private val today: () -> CalendarDate = ::deviceToday,
    private val captureDebug: () -> Boolean = { false },
) : FrameReader<DateFrameResult> {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val parseExecutor = Dispatchers.Default.asExecutor()
    private val closed = AtomicBoolean(false)
    private val frameCounter = AtomicInteger(0)
    private val presetIndex = AtomicInteger(0)
    private val stickyPreset = AtomicReference<EnhancePreset?>(null)

    override fun read(image: Image, rotationDegrees: Int): Task<DateFrameResult> {
        val startNanos = SystemClock.elapsedRealtimeNanos()
        val frameNum = frameCounter.incrementAndGet()
        val debug = captureDebug()
        val turned = rotationDegrees % 180 != 0
        val width = if (turned) image.height else image.width
        val height = if (turned) image.width else image.height
        val rawInput = InputImage.fromMediaImage(image, rotationDegrees)

        return recognizer.process(rawInput).continueWithTask(parseExecutor) { pass1Task ->
            val pass1Layout = extractLayout(pass1Task.result, width, height, filterToBand = true)
            val currentToday = today()
            val currentOrder = order()
            val pass1Candidates = if (pass1Layout.mergedLines.isEmpty()) {
                emptyList()
            } else {
                PrintedDates.read(pass1Layout.mergedLines, currentToday, currentOrder)
            }
            if (pass1Candidates.isNotEmpty() || closed.get()) {
                stickyPreset.set(null)
                val elapsedMs = (SystemClock.elapsedRealtimeNanos() - startNanos) / 1_000_000L
                return@continueWithTask Tasks.forResult(
                    DateFrameResult(
                        candidates = pass1Candidates,
                        debug = if (debug) {
                            DateScanDebugFrame(
                                frameNumber = frameNum,
                                frameWidth = width,
                                frameHeight = height,
                                durationMillis = elapsedMs,
                                passLabel = "Raw",
                                rawInBandLines = pass1Layout.rawInBand,
                                mergedLines = pass1Layout.mergedLines,
                                outOfBandLines = pass1Layout.rawOutOfBand,
                                fallbackPassLabel = null,
                                fallbackMergedLines = emptyList(),
                                boxes = pass1Layout.boxes,
                                candidates = pass1Candidates,
                                enhancedPreview = null,
                            )
                        } else {
                            null
                        },
                    ),
                )
            }

            val preset = nextPreset()
            val enhanced = enhanceScanBand(image, rotationDegrees, preset)
            if (enhanced == null) {
                val elapsedMs = (SystemClock.elapsedRealtimeNanos() - startNanos) / 1_000_000L
                return@continueWithTask Tasks.forResult(
                    DateFrameResult(
                        candidates = emptyList(),
                        debug = if (debug) {
                            DateScanDebugFrame(
                                frameNumber = frameNum,
                                frameWidth = width,
                                frameHeight = height,
                                durationMillis = elapsedMs,
                                passLabel = "Raw",
                                rawInBandLines = pass1Layout.rawInBand,
                                mergedLines = pass1Layout.mergedLines,
                                outOfBandLines = pass1Layout.rawOutOfBand,
                                fallbackPassLabel = null,
                                fallbackMergedLines = emptyList(),
                                boxes = pass1Layout.boxes,
                                candidates = emptyList(),
                                enhancedPreview = null,
                            )
                        } else {
                            null
                        },
                    ),
                )
            }

            val bitmap = enhanced.toBitmap()
            recognizer.process(InputImage.fromBitmap(bitmap, 0)).continueWith(parseExecutor) { pass2Task ->
                val pass2Layout = extractLayout(
                    text = pass2Task.result,
                    width = enhanced.width,
                    height = enhanced.height,
                    filterToBand = false,
                    bandOffsetX = DateScanBand.MIN_X,
                    bandOffsetY = DateScanBand.MIN_Y,
                    bandScaleX = DateScanBand.MAX_X - DateScanBand.MIN_X,
                    bandScaleY = DateScanBand.MAX_Y - DateScanBand.MIN_Y,
                )
                val pass2Candidates = if (pass2Layout.mergedLines.isEmpty()) {
                    emptyList()
                } else {
                    PrintedDates.read(pass2Layout.mergedLines, currentToday, currentOrder)
                }
                stickyPreset.set(if (pass2Candidates.isNotEmpty()) preset else null)
                val elapsedMs = (SystemClock.elapsedRealtimeNanos() - startNanos) / 1_000_000L
                val preview = if (debug) bitmap else null
                if (!debug) bitmap.recycle()
                val debugBoxes = when {
                    pass2Candidates.isNotEmpty() -> pass2Layout.boxes
                    pass2Layout.boxes.isNotEmpty() && pass1Layout.rawInBand.isEmpty() -> pass2Layout.boxes
                    else -> pass1Layout.boxes
                }
                DateFrameResult(
                    candidates = pass2Candidates,
                    debug = if (debug) {
                        DateScanDebugFrame(
                            frameNumber = frameNum,
                            frameWidth = width,
                            frameHeight = height,
                            durationMillis = elapsedMs,
                            passLabel = if (pass2Candidates.isNotEmpty()) preset.label else "Raw + ${preset.label}",
                            rawInBandLines = pass1Layout.rawInBand,
                            mergedLines = pass1Layout.mergedLines,
                            outOfBandLines = pass1Layout.rawOutOfBand,
                            fallbackPassLabel = preset.label,
                            fallbackMergedLines = pass2Layout.mergedLines,
                            boxes = debugBoxes,
                            candidates = pass2Candidates,
                            enhancedPreview = preview,
                        )
                    } else {
                        null
                    },
                )
            }
        }
    }

    override fun close() {
        closed.set(true)
        recognizer.close()
    }

    private fun nextPreset(): EnhancePreset {
        stickyPreset.get()?.let { return it }
        val index = presetIndex.getAndIncrement()
        return PRESET_CYCLE[Math.floorMod(index, PRESET_CYCLE.size)]
    }

    private fun enhanceScanBand(image: Image, rotationDegrees: Int, preset: EnhancePreset): EnhancedImage? {
        if (image.format != ImageFormat.YUV_420_888 || image.planes.isEmpty()) return null
        val yPlane = image.planes[0]
        return DotMatrixEnhancer.enhanceYPlaneBand(
            buffer = yPlane.buffer,
            rowStride = yPlane.rowStride,
            pixelStride = yPlane.pixelStride,
            rawWidth = image.width,
            rawHeight = image.height,
            rotationDegrees = rotationDegrees,
            preset = preset,
        )
    }

    private fun extractLayout(
        text: Text,
        width: Int,
        height: Int,
        filterToBand: Boolean,
        bandOffsetX: Float = 0f,
        bandOffsetY: Float = 0f,
        bandScaleX: Float = 1f,
        bandScaleY: Float = 1f,
    ): DateLineLayout.Result {
        val boxes = text.textBlocks.flatMap { block ->
            block.lines.map { line ->
                val rect = line.boundingBox
                RecognizedBox(
                    text = line.text,
                    left = rect?.left ?: 0,
                    top = rect?.top ?: 0,
                    right = rect?.right ?: 0,
                    bottom = rect?.bottom ?: 0,
                )
            }
        }
        return DateLineLayout.extract(
            boxes = boxes,
            width = width,
            height = height,
            filterToBand = filterToBand,
            bandOffsetX = bandOffsetX,
            bandOffsetY = bandOffsetY,
            bandScaleX = bandScaleX,
            bandScaleY = bandScaleY,
        )
    }

    private companion object {
        private val PRESET_CYCLE = listOf(
            EnhancePreset.DOT_MEDIUM,
            EnhancePreset.DOT_WIDE,
            EnhancePreset.DOT_MEDIUM,
            EnhancePreset.DOT_WIDE,
            EnhancePreset.LIGHT_ON_DARK,
        )
    }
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
