// Decode still images for the scanners and find printed dates on a package.
package com.cvke.fridge.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import androidx.core.graphics.scale
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.inventory.DateCandidate
import com.cvke.fridge.inventory.DateOrder
import com.cvke.fridge.inventory.PrintedDates
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

class CapturedStill(
    val jpeg: ByteArray?,
    val bitmap: Bitmap?,
    val bufferWidth: Int,
    val bufferHeight: Int,
    val crop: PixelRect,
    val rotationDegrees: Int,
)

data class StillPassDebug(
    val label: String,
    val width: Int,
    val height: Int,
    val lines: List<String>,
    val candidates: Int,
    val millis: Long,
)

data class StillDebugSummary(
    val trigger: CaptureTrigger,
    val stillWidth: Int,
    val stillHeight: Int,
    val cropWidth: Int,
    val cropHeight: Int,
    val passes: List<StillPassDebug>,
    val winningPass: String?,
    val totalMillis: Long,
    val candidates: List<DateCandidate>,
    val crop: Bitmap?,
    val enhancedPreview: Bitmap?,
)

data class StillReadResult(
    val candidates: List<DateCandidate>,
    val previewCrop: Bitmap?,
    val debug: StillDebugSummary?,
)

class StillDateReader(
    private val order: () -> DateOrder,
    private val today: () -> CalendarDate = ::deviceToday,
) {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    @Volatile
    private var closed = false

    suspend fun read(still: CapturedStill, window: NormalizedRect, trigger: CaptureTrigger, debug: Boolean): StillReadResult =
        withContext(Dispatchers.Default) {
            val start = SystemClock.elapsedRealtime()
            val passes = if (debug) ArrayList<StillPassDebug>() else null
            val (cropWidth, cropHeight) = ScanGeometry.uprightSize(still.crop.width, still.crop.height, still.rotationDegrees)
            val source = StillSource.open(still)
            var preview: Bitmap? = null
            var enhancedPreview: Bitmap? = null
            var winner: String? = null
            var candidates = emptyList<DateCandidate>()
            var original: Bitmap? = null

            suspend fun runPass(label: String, bitmap: Bitmap): Boolean {
                ensureActive()
                val passStart = SystemClock.elapsedRealtime()
                val lines = DateLineLayout.mergeVisualRows(recognize(bitmap))
                candidates = if (lines.isEmpty()) emptyList() else PrintedDates.read(lines, today(), order())
                passes?.add(StillPassDebug(label, bitmap.width, bitmap.height, lines, candidates.size, SystemClock.elapsedRealtime() - passStart))
                if (candidates.isEmpty()) return false
                winner = label
                return true
            }

            suspend fun trackEnhanced(label: String, bitmap: Bitmap?): Boolean {
                if (bitmap == null) return false
                if (!debug) return bitmap.useRecycled { runPass(label, it) }
                enhancedPreview?.recycle()
                enhancedPreview = bitmap
                return runPass(label, bitmap)
            }

            try {
                val strip = window.expand(horizontal = 0.04f, vertical = 0.35f)
                original = source?.decode(strip, maxSide = MAX_ORIGINAL_SIDE)
                if (original != null) {
                    preview = scaledCopy(original, PREVIEW_MAX_WIDTH)
                    runPass("Original", original)
                }

                if (winner == null && source != null) {
                    ensureActive()
                    val wide = window.expand(horizontal = 0.08f, vertical = 1.0f)
                    val contrast = source.decode(wide, MAX_ORIGINAL_SIDE)?.useRecycled { enhance(it, EnhancePreset.LOCAL_CONTRAST) }
                    trackEnhanced("Wide contrast", contrast)
                }

                if (winner == null && source != null) {
                    ensureActive()
                    val halfHeight = (window.width + 0.04f) * cropWidth / 2f / cropHeight
                    val square = NormalizedRect(
                        left = (window.left - 0.02f).coerceIn(0f, 1f),
                        top = (window.centerY - halfHeight).coerceIn(0f, 1f),
                        right = (window.right + 0.02f).coerceIn(0f, 1f),
                        bottom = (window.centerY + halfHeight).coerceIn(0f, 1f),
                    )
                    source.decode(square, MAX_ROTATED_SIDE)?.useRecycled { upright ->
                        for (degrees in listOf(90, 270)) {
                            ensureActive()
                            upright.rotated(degrees).useRecycled { turned ->
                                if (runPass("Turned ${degrees}°", turned)) {
                                    preview?.recycle()
                                    preview = scaledCopy(turned, PREVIEW_MAX_WIDTH)
                                }
                            }
                            if (winner != null) break
                        }
                    }
                }

                if (winner == null && original != null) {
                    for (preset in listOf(EnhancePreset.DOT_MEDIUM, EnhancePreset.DOT_WIDE, EnhancePreset.LIGHT_ON_DARK)) {
                        ensureActive()
                        if (trackEnhanced(preset.label, enhance(original, preset))) break
                    }
                }
            } catch (cancelled: CancellationException) {
                preview?.recycle()
                enhancedPreview?.recycle()
                throw cancelled
            } finally {
                original?.recycle()
                source?.close()
            }
            StillReadResult(
                candidates = candidates,
                previewCrop = preview,
                debug = if (debug) {
                    val (stillWidth, stillHeight) = ScanGeometry.uprightSize(still.bufferWidth, still.bufferHeight, still.rotationDegrees)
                    StillDebugSummary(
                        trigger = trigger,
                        stillWidth = stillWidth,
                        stillHeight = stillHeight,
                        cropWidth = cropWidth,
                        cropHeight = cropHeight,
                        passes = passes.orEmpty(),
                        winningPass = winner,
                        totalMillis = SystemClock.elapsedRealtime() - start,
                        candidates = candidates,
                        crop = preview,
                        enhancedPreview = enhancedPreview,
                    )
                } else {
                    null
                },
            )
        }

    fun close() {
        closed = true
        recognizer.close()
    }

    private suspend fun recognize(bitmap: Bitmap): List<RecognizedBox> {
        if (closed) return emptyList()
        return try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().toRecognizedBoxes()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }

    private companion object {
        const val MAX_ORIGINAL_SIDE = 3_200

        const val MAX_ROTATED_SIDE = 2_000

        const val PREVIEW_MAX_WIDTH = 720

        fun enhance(bitmap: Bitmap, preset: EnhancePreset): Bitmap? =
            DotMatrixEnhancer.enhanceArgb(bitmap.width, bitmap.height, preset) { y, row ->
                bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            }?.toBitmap()

        fun scaledCopy(bitmap: Bitmap, maxWidth: Int): Bitmap {
            if (bitmap.width <= maxWidth) return bitmap.copy(Bitmap.Config.ARGB_8888, false)
            val height = (bitmap.height.toFloat() * maxWidth / bitmap.width).roundToInt().coerceAtLeast(1)
            return bitmap.scale(maxWidth, height)
        }
    }
}

private inline fun <T> Bitmap.useRecycled(block: (Bitmap) -> T): T = try {
    block(this)
} finally {
    recycle()
}

private fun Bitmap.rotated(degrees: Int): Bitmap =
    Bitmap.createBitmap(this, 0, 0, width, height, Matrix().apply { postRotate(degrees.toFloat()) }, false)

internal class StillSource private constructor(
    private val still: CapturedStill,
    private val decoder: BitmapRegionDecoder?,
) {
    private val bounds: PixelRect = decoder?.let { PixelRect(0, 0, it.width, it.height) }
        ?: still.bitmap?.let { PixelRect(0, 0, it.width, it.height) }
        ?: PixelRect(0, 0, 0, 0)

    private val crop: PixelRect = still.crop.let { crop ->
        if (crop.isEmpty || crop.left < 0 || crop.top < 0 || crop.right > bounds.right || crop.bottom > bounds.bottom) bounds else crop
    }

    fun decode(region: NormalizedRect, maxSide: Int, rotate: Boolean = true): Bitmap? {
        val rect = ScanGeometry.cropToBuffer(region, crop, still.rotationDegrees)
        if (rect.isEmpty) return null
        var sample = 1
        while (max(rect.width, rect.height) / sample > maxSide) sample *= 2
        val raw = try {
            if (decoder != null) {
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                decoder.decodeRegion(Rect(rect.left, rect.top, rect.right, rect.bottom), options)
            } else {
                val bitmap = still.bitmap ?: return null
                val cut = Bitmap.createBitmap(bitmap, rect.left, rect.top, rect.width, rect.height)
                if (sample == 1) cut else cut.scale(rect.width / sample, rect.height / sample).also {
                    if (cut !== bitmap) cut.recycle()
                }
            }
        } catch (_: IllegalArgumentException) {
            null
        } ?: return null
        if (!rotate || still.rotationDegrees % 360 == 0) return raw
        val upright = raw.rotated(still.rotationDegrees)
        if (upright !== raw) raw.recycle()
        return upright
    }

    fun close() {
        decoder?.recycle()
    }

    companion object {
        fun open(still: CapturedStill): StillSource? {
            val jpeg = still.jpeg
            if (jpeg == null) return still.bitmap?.let { StillSource(still, null) }
            val decoder = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    BitmapRegionDecoder.newInstance(jpeg, 0, jpeg.size)
                } else {
                    @Suppress("DEPRECATION")
                    BitmapRegionDecoder.newInstance(jpeg, 0, jpeg.size, false)
                }
            } catch (_: IOException) {
                null
            } ?: return null
            return StillSource(still, decoder)
        }
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener(Dispatchers.Default.asExecutor()) { task ->
        val error = task.exception
        when {
            error != null -> continuation.resumeWithException(error)
            task.isCanceled -> continuation.cancel()
            else -> continuation.resume(task.result)
        }
    }
}
