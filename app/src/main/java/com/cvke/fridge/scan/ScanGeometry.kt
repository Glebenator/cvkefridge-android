package com.cvke.fridge.scan

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A rectangle in fractions (0 to 1) of the width and the height of an image. */
data class NormalizedRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    /**
     * The rectangle with [horizontal] times its width added at the left and at the right, and [vertical] times its
     * height added at the top and at the bottom, in the image.
     */
    fun expand(horizontal: Float, vertical: Float): NormalizedRect = NormalizedRect(
        left = (left - width * horizontal).coerceIn(0f, 1f),
        top = (top - height * vertical).coerceIn(0f, 1f),
        right = (right + width * horizontal).coerceIn(0f, 1f),
        bottom = (bottom + height * vertical).coerceIn(0f, 1f),
    )

    /** The smallest rectangle that holds this rectangle and [other]. */
    fun union(other: NormalizedRect): NormalizedRect =
        NormalizedRect(min(left, other.left), min(top, other.top), max(right, other.right), max(bottom, other.bottom))

    companion object {
        val FULL = NormalizedRect(0f, 0f, 1f, 1f)

        /** The part of the picture to read when the viewfinder has no size yet. */
        val BAND = NormalizedRect(0.05f, 0.25f, 0.95f, 0.75f)
    }
}

/** A rectangle in the pixels of an image: from [left] and [top] (included) to [right] and [bottom] (not included). */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

/**
 * The scan window that the viewfinder shows, in the pixels of the viewfinder. The viewfinder fills its area with the
 * picture of the camera and cuts the edges that do not fit (fill centre).
 */
data class ScanWindowSpec(
    val viewWidth: Float,
    val viewHeight: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/**
 * The positions of the scan window in the pictures of the camera. A picture of CameraX has a buffer with a turn
 * ([rotationDegrees], clockwise, to make it upright) and a crop rectangle in the buffer: the part that the viewfinder
 * shows when the preview, the reader, and the still capture share one view port.
 */
object ScanGeometry {
    /** The scan window in fractions of the upright crop, before or after the viewfinder gets its size. */
    fun windowInCrop(spec: ScanWindowSpec?, crop: PixelRect, rotationDegrees: Int): NormalizedRect {
        if (spec == null) return NormalizedRect.BAND
        val (width, height) = uprightSize(crop.width, crop.height, rotationDegrees)
        return windowInImage(spec, width, height)
    }

    /** The scan window of [spec] in fractions of an upright picture of [imageWidth] by [imageHeight] pixels. */
    fun windowInImage(spec: ScanWindowSpec, imageWidth: Int, imageHeight: Int): NormalizedRect {
        if (imageWidth <= 0 || imageHeight <= 0 || spec.viewWidth <= 0f || spec.viewHeight <= 0f) return NormalizedRect.BAND
        val scale = max(spec.viewWidth / imageWidth, spec.viewHeight / imageHeight)
        val offsetX = (spec.viewWidth - imageWidth * scale) / 2f
        val offsetY = (spec.viewHeight - imageHeight * scale) / 2f
        fun x(value: Float) = ((value - offsetX) / scale / imageWidth).coerceIn(0f, 1f)
        fun y(value: Float) = ((value - offsetY) / scale / imageHeight).coerceIn(0f, 1f)
        val rect = NormalizedRect(x(spec.left), y(spec.top), x(spec.right), y(spec.bottom))
        return if (rect.width <= 0f || rect.height <= 0f) NormalizedRect.BAND else rect
    }

    /** The width and the height of a buffer of [width] by [height] pixels after the turn of [rotationDegrees]. */
    fun uprightSize(width: Int, height: Int, rotationDegrees: Int): Pair<Int, Int> =
        if (turned(rotationDegrees)) height to width else width to height

    /**
     * The pixels of the buffer for [rect], a rectangle in fractions of the upright [crop]. The result is in the
     * [crop], and holds each pixel that the rectangle touches.
     */
    fun cropToBuffer(rect: NormalizedRect, crop: PixelRect, rotationDegrees: Int): PixelRect {
        val (uprightWidth, uprightHeight) = uprightSize(crop.width, crop.height, rotationDegrees)
        val x0 = rect.left * uprightWidth
        val x1 = rect.right * uprightWidth
        val y0 = rect.top * uprightHeight
        val y1 = rect.bottom * uprightHeight
        val cw = crop.width.toFloat()
        val ch = crop.height.toFloat()
        // Each corner of the upright rectangle, in the buffer of the crop.
        fun map(x: Float, y: Float): Pair<Float, Float> = when (normalized(rotationDegrees)) {
            90 -> y to ch - x
            180 -> cw - x to ch - y
            270 -> cw - y to x
            else -> x to y
        }
        val (ax, ay) = map(x0, y0)
        val (bx, by) = map(x1, y1)
        return PixelRect(
            left = (crop.left + floor(min(ax, bx)).toInt()).coerceIn(crop.left, crop.right),
            top = (crop.top + floor(min(ay, by)).toInt()).coerceIn(crop.top, crop.bottom),
            right = (crop.left + ceil(max(ax, bx)).toInt()).coerceIn(crop.left, crop.right),
            bottom = (crop.top + ceil(max(ay, by)).toInt()).coerceIn(crop.top, crop.bottom),
        )
    }

    /** The pixels [rect] of a buffer of [bufferWidth] by [bufferHeight], in fractions of the upright buffer. */
    fun bufferToUpright(rect: PixelRect, bufferWidth: Int, bufferHeight: Int, rotationDegrees: Int): NormalizedRect {
        if (bufferWidth <= 0 || bufferHeight <= 0) return NormalizedRect.FULL
        val w = bufferWidth.toFloat()
        val h = bufferHeight.toFloat()
        fun map(x: Float, y: Float): Pair<Float, Float> = when (normalized(rotationDegrees)) {
            90 -> h - y to x
            180 -> w - x to h - y
            270 -> y to w - x
            else -> x to y
        }
        val (ax, ay) = map(rect.left.toFloat(), rect.top.toFloat())
        val (bx, by) = map(rect.right.toFloat(), rect.bottom.toFloat())
        val (uprightWidth, uprightHeight) = uprightSize(bufferWidth, bufferHeight, rotationDegrees)
        return NormalizedRect(
            left = (min(ax, bx) / uprightWidth).coerceIn(0f, 1f),
            top = (min(ay, by) / uprightHeight).coerceIn(0f, 1f),
            right = (max(ax, bx) / uprightWidth).coerceIn(0f, 1f),
            bottom = (max(ay, by) / uprightHeight).coerceIn(0f, 1f),
        )
    }

    private fun normalized(rotationDegrees: Int) = ((rotationDegrees % 360) + 360) % 360

    private fun turned(rotationDegrees: Int) = normalized(rotationDegrees).let { it == 90 || it == 270 }
}

/**
 * The sharpness of a part of a luminance plane: the mean absolute Laplacian of the pixels. Text in focus has sharp
 * edges and a high value; a blurred picture has a low value. The value also goes up with the contrast of the text, so
 * the auto capture compares it with the values of the frames before it.
 */
object Sharpness {
    /**
     * The sharpness of [rect] in a plane with [rowStride] bytes for each row and [pixelStride] bytes for each pixel.
     * At most about [maxSamples] pixels are used, at equal steps, so that the value takes less than one millisecond.
     */
    fun score(plane: ByteBuffer, rowStride: Int, pixelStride: Int, rect: PixelRect, maxSamples: Int = 40_000): Float {
        if (rect.width < 3 || rect.height < 3 || rowStride <= 0 || pixelStride <= 0) return 0f
        val step = max(1, ceil(sqrt(rect.width.toDouble() * rect.height / maxSamples)).toInt())
        val limit = plane.limit()
        fun luma(x: Int, y: Int): Int {
            val index = y * rowStride + x * pixelStride
            return if (index in 0 until limit) plane.get(index).toInt() and 0xFF else 0
        }
        var sum = 0L
        var count = 0
        var y = rect.top + 1
        while (y < rect.bottom - 1) {
            var x = rect.left + 1
            while (x < rect.right - 1) {
                val laplacian = 4 * luma(x, y) - luma(x - 1, y) - luma(x + 1, y) - luma(x, y - 1) - luma(x, y + 1)
                sum += abs(laplacian)
                count++
                x += step
            }
            y += step
        }
        return if (count == 0) 0f else sum.toFloat() / count
    }
}
