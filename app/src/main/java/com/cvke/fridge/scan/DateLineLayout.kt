package com.cvke.fridge.scan

import kotlin.math.abs

/** One line box from the text recogniser, in the pixels of the image that the recogniser read. */
data class RecognizedBox(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val hasBounds: Boolean get() = right > left && bottom > top
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/** A recognised line box in normalized [0..1] coordinates of the upright full camera frame, for debug display. */
data class NormalizedBox(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val inBand: Boolean,
)

/**
 * Turns the raw text boxes of ML Kit into visual lines for [com.cvke.fridge.inventory.PrintedDates].
 *
 * Industrial inkjet dates (such as `2027   JA   10` across a curved bottle or mold ridge) are often split by OCR into
 * separate horizontal boxes on the same visual row, or separated from their label by stray dot noise (`•`). This layout
 * step filters boxes to the scan band, drops punctuation-only noise, and merges fragments that lie on the same visual
 * row from left to right.
 */
object DateLineLayout {
    data class Result(
        val mergedLines: List<String>,
        val rawOutOfBand: List<String>,
        val boxes: List<NormalizedBox>,
    )

    /** Reads lines whose centres are in [band]. A line with no bounds still counts. */
    fun extract(
        boxes: List<RecognizedBox>,
        width: Int,
        height: Int,
        band: NormalizedRect = NormalizedRect.BAND,
    ): Result {
        if (boxes.isEmpty() || width <= 0 || height <= 0) return Result(emptyList(), emptyList(), emptyList())
        val inBand = ArrayList<RecognizedBox>()
        val outside = ArrayList<String>()
        val normalized = ArrayList<NormalizedBox>(boxes.size)
        for (box in boxes.sortedWith(compareBy({ it.top }, { it.left }))) {
            if (box.text.isEmpty()) continue
            val inside = !box.hasBounds || band.contains(box.centerX / width, box.centerY / height)
            if (inside) inBand += box else outside += box.text
            if (box.hasBounds) {
                normalized += NormalizedBox(
                    text = box.text,
                    left = (box.left.toFloat() / width).coerceIn(0f, 1f),
                    top = (box.top.toFloat() / height).coerceIn(0f, 1f),
                    right = (box.right.toFloat() / width).coerceIn(0f, 1f),
                    bottom = (box.bottom.toFloat() / height).coerceIn(0f, 1f),
                    inBand = inside,
                )
            }
        }
        return Result(mergeVisualRows(inBand), outside, normalized)
    }

    /**
     * Groups boxes that share the same horizontal row, even when tilted slightly across a curved package, and joins
     * each row from left to right. Isolated punctuation or dot speckles are dropped so they do not separate a date from
     * the label line above it.
     */
    internal fun mergeVisualRows(boxes: List<RecognizedBox>): List<String> {
        val meaningful = boxes.filter { box -> box.text.any { it.isLetterOrDigit() } }
        if (meaningful.isEmpty()) return emptyList()

        // Sort left-to-right so each fragment compares against the rightmost neighbor of existing rows, which follows
        // gentle tilt across curved bottles without merging stacked lines.
        val leftToRight = meaningful.sortedWith(compareBy({ it.left }, { it.top }))
        val rows = ArrayList<MutableList<RecognizedBox>>()

        for (box in leftToRight) {
            if (!box.hasBounds) {
                rows += mutableListOf(box)
                continue
            }
            var bestRow: MutableList<RecognizedBox>? = null
            var bestDeltaY = Float.MAX_VALUE
            for (row in rows) {
                val neighbor = row.last()
                if (!neighbor.hasBounds) continue
                if (sameVisualRow(neighbor, box)) {
                    val deltaY = abs(box.centerY - neighbor.centerY)
                    if (deltaY < bestDeltaY) {
                        bestDeltaY = deltaY
                        bestRow = row
                    }
                }
            }
            if (bestRow != null) {
                bestRow += box
            } else {
                rows += mutableListOf(box)
            }
        }

        return rows
            .sortedBy { row -> row.map { it.centerY }.average() }
            .map { row -> row.joinToString(" ") { it.text } }
    }

    private fun sameVisualRow(left: RecognizedBox, right: RecognizedBox): Boolean {
        val minH = minOf(left.height, right.height).toFloat()
        val minW = minOf(left.width, right.width).toFloat()
        val horizontalOverlap = minOf(left.right, right.right) - maxOf(left.left, right.left)
        if (horizontalOverlap >= minW * 0.4f) return false
        val verticalOverlap = minOf(left.bottom, right.bottom) - maxOf(left.top, right.top)
        val centerDeltaY = abs(right.centerY - left.centerY)
        return verticalOverlap >= minH * 0.35f || centerDeltaY <= minH * 0.5f
    }
}
