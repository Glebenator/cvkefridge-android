package com.cvke.fridge.scan

import android.content.Context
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
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import android.util.Size as PixelSize
import java.util.TimeZone
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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
    /** Reads the [image]. The task runs on the threads of ML Kit. */
    fun read(image: InputImage): Task<T>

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
    private val closed = AtomicBoolean(false)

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
        bound.cameraInfo.cameraState.observe(owner, observer)
        try {
            awaitCancellation()
        } finally {
            bound.cameraInfo.cameraState.removeObserver(observer)
            provider.unbind(preview, analysis)
            camera = null
            _surfaceRequest.value = null
            _torchOn.value = false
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

    /** Focuses the camera on a point of the preview surface, in the pixels of [SurfaceRequest.getResolution]. */
    fun focus(x: Float, y: Float) {
        val control = camera?.cameraControl ?: return
        val point = meteringPoints?.createPoint(x, y) ?: return
        control.startFocusAndMetering(FocusMeteringAction.Builder(point).setAutoCancelDuration(3, TimeUnit.SECONDS).build())
    }

    /** Stops the reader. Call it one time, when the scanner goes away. */
    fun close() {
        closed.set(true)
        paused.set(true)
        analysis.clearAnalyzer()
        reader.close()
        analysisThread.shutdown()
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun analyze(proxy: ImageProxy) {
        val image = proxy.image
        if (closed.get() || paused.get() || image == null) {
            proxy.close()
            return
        }
        val task = try {
            reader.read(InputImage.fromMediaImage(image, proxy.imageInfo.rotationDegrees))
        } catch (_: Exception) {
            proxy.close()
            return
        }
        task
            .addOnSuccessListener { result -> if (!closed.get() && !paused.get()) onRead(result) }
            // The next picture comes when this one is closed. Run directly on the completion thread.
            .addOnCompleteListener(Runnable::run) { proxy.close() }
    }
}

private val framePostExecutor: Executor = Dispatchers.Default.asExecutor()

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

    override fun read(image: InputImage): Task<List<ScannedCode>> =
        scanner.process(image).continueWith(framePostExecutor) { task -> task.result.mapNotNull { it.scannedCode(today()) } }

    override fun close() = scanner.close()
}

/**
 * The date reader of the date scanner, for the Latin alphabet. It reads the lines of text near the middle of the
 * picture, where the scan window is, and finds the printed date candidates off the main thread.
 */
class DateFrameReader(
    private val order: () -> DateOrder,
    private val today: () -> CalendarDate = ::deviceToday,
) : FrameReader<List<DateCandidate>> {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override fun read(image: InputImage): Task<List<DateCandidate>> {
        val turned = image.rotationDegrees % 180 != 0
        val width = if (turned) image.height else image.width
        val height = if (turned) image.width else image.height
        return recognizer.process(image).continueWith(framePostExecutor) { task ->
            val lines = linesNearTheMiddle(task.result, width, height)
            if (lines.isEmpty()) emptyList() else PrintedDates.read(lines, today(), order())
        }
    }

    override fun close() = recognizer.close()

    private fun linesNearTheMiddle(text: Text, width: Int, height: Int): List<String> =
        text.textBlocks.asSequence()
            .flatMap { it.lines }
            .filter { line ->
                val box = line.boundingBox ?: return@filter true
                box.centerY() in (height * 0.2f).toInt()..(height * 0.8f).toInt() && box.centerX() in 0..width
            }
            .sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
            .map { it.text }
            .toList()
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
