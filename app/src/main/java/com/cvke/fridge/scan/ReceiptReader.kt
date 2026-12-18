// Read one in-memory receipt photo and return only the candidate purchases.
package com.cvke.fridge.scan

import android.graphics.Bitmap
import android.util.Size
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.tan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

private const val MAX_SIDE = 2560

internal fun receiptCamera() = ScanCamera<Unit>(reader = null, resolution = Size(MAX_SIDE, 1920), stillCapture = true)

internal suspend fun ScanCamera<*>.readReceipt(): List<ReceiptItem> = withContext(Dispatchers.Default) {
    val still = captureStill() ?: return@withContext emptyList()
    var image: Bitmap? = null
    try {
        ensureActive()
        val source = StillSource.open(still) ?: return@withContext emptyList()
        image = try {
            source.decode(NormalizedRect.FULL, MAX_SIDE, rotate = false)
        } finally {
            source.close()
        }
    } finally {
        if (image !== still.bitmap) still.bitmap?.recycle()
    }
    val text = recognize(image ?: return@withContext emptyList(), still.rotationDegrees) ?: return@withContext emptyList()
    ensureActive()
    val rows = receiptRows(text.toRecognizedBoxes(), text.receiptSlope()) { ensureActive() }
    ReceiptParser.read(rows) { ensureActive() }
}

private suspend fun recognize(image: Bitmap, rotation: Int): Text? {
    var reader: TextRecognizer? = null
    return awaitReceiptRead(release = {
        try {
            reader?.close()
        } finally {
            image.recycle()
        }
    }) { complete ->
        val input = InputImage.fromBitmap(image, rotation)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        reader = recognizer
        recognizer.process(input).addOnCompleteListener(Dispatchers.Default.asExecutor()) { task ->
            complete(if (task.isSuccessful) task.result else null)
        }
    }
}

internal suspend fun <T> awaitReceiptRead(
    release: () -> Unit,
    start: ((T?) -> Unit) -> Unit,
): T? = suspendCancellableCoroutine { continuation ->
    val waiting = AtomicReference(continuation)
    val finished = AtomicBoolean()
    continuation.invokeOnCancellation { waiting.set(null) }
    fun finish(result: Result<T?>) {
        if (!finished.compareAndSet(false, true)) return
        val outcome = try {
            release()
            result
        } catch (failure: Exception) {
            Result.failure(failure)
        }
        waiting.getAndSet(null)?.resumeWith(outcome)
    }
    try {
        if (continuation.isActive) start { finish(Result.success(it)) } else finish(Result.success(null))
    } catch (failure: Exception) {
        finish(Result.failure(failure))
    }
}

private fun Text.receiptSlope(): Float {
    val angles = textBlocks.flatMap { block ->
        block.lines.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            line.angle.takeIf { box.width() >= 3 * box.height() && it in -10f..10f }
        }
    }.sorted()
    if (angles.size < 3) return 0f
    return tan(Math.toRadians(angles[angles.size / 2].toDouble())).toFloat()
}

internal fun receiptRows(boxes: List<RecognizedBox>, slope: Float = 0f, checkActive: () -> Unit = {}): List<String> {
    fun RecognizedBox.level() = centerY - slope * centerX
    val parts = boxes.filter { it.hasBounds && it.text.isNotBlank() }.sortedBy { it.level() }
    if (parts.isEmpty()) return boxes.map { it.text }
    val rows = ArrayList<String>()
    val row = ArrayList<RecognizedBox>()
    fun finishRow() {
        row.sortBy { it.left }
        rows.add(row.joinToString(" ") { it.text })
        row.clear()
    }
    for (part in parts) {
        checkActive()
        val first = row.firstOrNull()
        if (first != null && part.level() - first.level() > minOf(first.height, part.height) * 2f / 3f) finishRow()
        row.add(part)
    }
    finishRow()
    return rows
}
