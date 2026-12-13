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
import java.util.concurrent.atomic.AtomicBoolean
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

/**
 * A still picture of the camera, in memory only: the JPEG bytes of the camera, or a bitmap for another format. The app
 * writes no file, and keeps the picture only for the time of one read.
 *
 * @property bufferWidth The width of the picture as the camera gives it, before the turn.
 * @property crop The part of the picture that the viewfinder shows, in the pixels of the picture before the turn.
 * @property rotationDegrees The clockwise turn that makes the picture upright.
 */
class CapturedStill(
    val jpeg: ByteArray?,
    val bitmap: Bitmap?,
    val bufferWidth: Int,
    val bufferHeight: Int,
    val crop: PixelRect,
    val rotationDegrees: Int,
)

/** One pass of the still reader, for the debug inspector. */
data class StillPassDebug(
    val label: String,
    val width: Int,
    val height: Int,
    val lines: List<String>,
    val candidates: Int,
    val millis: Long,
)

/** What the still reader did with the last still picture, for the debug inspector. */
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

/**
 * The result of a still read.
 *
 * @property previewCrop A small picture of the read strip, for the person to compare with the package. Null when the
 *   still could not be decoded. The scanner keeps it in memory only, while it shows the result.
 */
data class StillReadResult(
    val candidates: List<DateCandidate>,
    val previewCrop: Bitmap?,
    val debug: StillDebugSummary?,
)

/**
 * Stage 2 of the date scanner: reads the printed date in a still picture of high resolution. The passes go from fast
 * and plain to slow and special, and the read stops at the first pass that finds a date:
 *
 * 1. The original colour strip around the scan window, at full resolution, upright. Best for sharp print, thermal
 *    labels, and cartons.
 * 2. A taller and wider strip with local contrast and no blur. For faint, glossy, or etched print, and for label words
 *    above or below the window.
 * 3. A square around the window, turned 90 and 270 degrees. For dates that go up or down on cans and bottle necks.
 * 4. The dot-matrix presets of [DotMatrixEnhancer] on the strip of pass 1. Only when no other pass found a date, so
 *    they help inkjet dates and do not change the read of sharp print.
 *
 * Each pass joins the text boxes of one row ([DateLineLayout.mergeVisualRows]) and finds the dates ([PrintedDates]).
 * The read runs on [Dispatchers.Default].
 */
class StillDateReader(
    private val order: () -> DateOrder,
    private val today: () -> CalendarDate = ::deviceToday,
) {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val closed = AtomicBoolean(false)

    /**
     * Reads [still] around [window], a rectangle in fractions of the upright crop of the still. With [debug], the
     * result has a [StillDebugSummary].
     */
    suspend fun read(still: CapturedStill, window: NormalizedRect, trigger: CaptureTrigger, debug: Boolean): StillReadResult =
        withContext(Dispatchers.Default) {
            val start = SystemClock.elapsedRealtime()
            val passes = if (debug) ArrayList<StillPassDebug>() else null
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
                    val (width, height) = ScanGeometry.uprightSize(still.crop.width, still.crop.height, still.rotationDegrees)
                    val halfHeight = (window.width + 0.04f) * width / 2f / height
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
                    val (cropWidth, cropHeight) = ScanGeometry.uprightSize(still.crop.width, still.crop.height, still.rotationDegrees)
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

    /** Stops the text recogniser. Call it one time, when the scanner goes away. */
    fun close() {
        closed.set(true)
        recognizer.close()
    }

    /** A failed read gives no text. Cancellation still stops the remaining passes. */
    private suspend fun recognize(bitmap: Bitmap): List<RecognizedBox> {
        if (closed.get()) return emptyList()
        return try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().toRecognizedBoxes()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }

    private companion object {
        /** The longest side of a decoded strip. A strip of a 12 MP still is smaller, so it keeps its full resolution. */
        const val MAX_ORIGINAL_SIDE = 3_200

        /** The longest side of the square of pass 3. */
        const val MAX_ROTATED_SIDE = 2_000

        /** The width of the picture of the read strip on the result panel. */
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

/** Decodes the parts of a [CapturedStill], upright, with no decode of the full picture for a JPEG. */
private class StillSource private constructor(
    private val still: CapturedStill,
    private val decoder: BitmapRegionDecoder?,
) {
    private val bounds: PixelRect = decoder?.let { PixelRect(0, 0, it.width, it.height) }
        ?: still.bitmap?.let { PixelRect(0, 0, it.width, it.height) }
        ?: PixelRect(0, 0, 0, 0)

    /** The crop of the still in the decoded picture. A crop out of the picture means the camera already cut it. */
    private val crop: PixelRect = still.crop.let { crop ->
        if (crop.isEmpty || crop.left < 0 || crop.top < 0 || crop.right > bounds.right || crop.bottom > bounds.bottom) bounds else crop
    }

    /** [region], in fractions of the upright crop, as an upright bitmap with a longest side of at most [maxSide]. */
    fun decode(region: NormalizedRect, maxSide: Int): Bitmap? {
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
                if (sample == 1) cut else cut.scale(rect.width / sample, rect.height / sample).also { cut.recycle() }
            }
        } catch (_: IllegalArgumentException) {
            null
        } ?: return null
        if (still.rotationDegrees % 360 == 0) return raw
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

/** Waits for the result of a task of ML Kit with no block of the thread. */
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
