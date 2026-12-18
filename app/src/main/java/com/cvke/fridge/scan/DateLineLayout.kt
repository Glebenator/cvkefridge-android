// Group nearby text on a package to find printed dates.
package com.cvke.fridge.scan

import kotlin.math.abs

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

data class NormalizedBox(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val inBand: Boolean,
)

object DateLineLayout {
    data class Result(
        val mergedLines: List<String>,
        val rawOutOfBand: List<String>,
        val boxes: List<NormalizedBox>,
    )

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

    internal fun mergeVisualRows(boxes: List<RecognizedBox>): List<String> {
        val meaningful = boxes.filter { box -> box.text.any { it.isLetterOrDigit() } }
        if (meaningful.isEmpty()) return emptyList()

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
