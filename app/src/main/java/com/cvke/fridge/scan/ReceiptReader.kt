// Read one in-memory receipt photo and return only the candidate purchases.
package com.cvke.fridge.scan

import android.graphics.Bitmap
import android.util.Size
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val MAX_SIDE = 2560

internal fun receiptCamera() = ScanCamera<Unit>(reader = null, resolution = Size(MAX_SIDE, 1920), stillCapture = true)

internal suspend fun ScanCamera<*>.readReceipt(): List<ReceiptItem> = withContext(Dispatchers.Default) {
    val still = captureStill() ?: return@withContext emptyList()
    val text = try {
        ensureActive()
        val source = StillSource.open(still) ?: return@withContext emptyList()
        val image = try {
            source.decode(NormalizedRect.FULL, MAX_SIDE, rotate = false)
        } finally {
            source.close()
        } ?: return@withContext emptyList()
        try {
            ensureActive()
            recognize(image, still.rotationDegrees)
        } finally {
            if (image !== still.bitmap) image.recycle()
        }
    } finally {
        still.bitmap?.recycle()
    } ?: return@withContext emptyList()
    ensureActive()
    val rows = receiptRows(text.toRecognizedBoxes()) { ensureActive() }
    ReceiptParser.read(rows) { ensureActive() }
}

private suspend fun recognize(image: Bitmap, rotation: Int): Text? {
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    try {
        val input = InputImage.fromBitmap(image, rotation)
        return suspendCoroutine { result ->
            recognizer.process(input).addOnCompleteListener(Dispatchers.Default.asExecutor()) { task ->
                result.resume(if (task.isSuccessful) task.result else null)
            }
        }
    } finally {
        recognizer.close()
    }
}

internal fun receiptRows(boxes: List<RecognizedBox>, checkActive: () -> Unit = {}): List<String> {
    val parts = boxes.filter { it.hasBounds && it.text.isNotBlank() }.sortedBy { it.centerY }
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
        if (first != null && part.centerY - first.centerY > minOf(first.height, part.height) * 0.5f) finishRow()
        row.add(part)
    }
    finishRow()
    return rows
}
