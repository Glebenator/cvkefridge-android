package com.cvke.fridge.scan

import android.graphics.Bitmap
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.exp

/**
 * Image preprocessing presets for the passes of [StillDateReader] after the pass on the original picture finds no date.
 *
 * Industrial continuous-inkjet (CIJ) dates are printed as discrete dots with visible gaps on curved, glossy packaging.
 * Area-downscaling followed by a small Gaussian blur fuses the dots into continuous strokes, and local background
 * subtraction removes specular glare and curved-bottle shading.
 */
enum class EnhancePreset(
    val label: String,
    val targetWidth: Int,
    val blurSigma: Float,
    val contrastGain: Float,
    val invert: Boolean = false,
) {
    /** Medium dot-pitch fusion for dark ink on lighter packaging. */
    DOT_MEDIUM("Dot 400", targetWidth = 400, blurSigma = 1.9f, contrastGain = 3.5f),

    /** Stronger dot-pitch fusion for larger or close-up dot-matrix prints. */
    DOT_WIDE("Dot 320", targetWidth = 320, blurSigma = 1.9f, contrastGain = 3.5f),

    /** Inverted contrast for light/white inkjet prints on dark bottles or cans. */
    LIGHT_ON_DARK("Light-on-dark", targetWidth = 360, blurSigma = 1.8f, contrastGain = 3.5f, invert = true),

    /** Local contrast with no blur, for faint, glossy, or etched print: the strokes stay sharp. */
    LOCAL_CONTRAST("Contrast", targetWidth = 1280, blurSigma = 0f, contrastGain = 2.5f),
}

/** Enhanced grayscale image as packed ARGB_8888 pixels, ready for [Bitmap.createBitmap]. */
class EnhancedImage(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
) {
    fun toBitmap(): Bitmap = Bitmap.createBitmap(argbPixels, width, height, Bitmap.Config.ARGB_8888)
}

/**
 * Pure-Kotlin luminance preprocessing for dot-matrix and low-contrast expiry dates. Operates directly on the Y plane
 * of CameraX `YUV_420_888` frames (no external native CV libraries, no main-thread work).
 */
object DotMatrixEnhancer {
    /**
     * Crops [DateScanBand] from the upright view of a `YUV_420_888` Y-plane [buffer], rotates it upright according to
     * [rotationDegrees], downscales with area averaging, blurs to fuse dot-matrix gaps, and normalizes local contrast.
     */
    fun enhanceYPlaneBand(
        buffer: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        rawWidth: Int,
        rawHeight: Int,
        rotationDegrees: Int,
        preset: EnhancePreset,
    ): EnhancedImage? {
        if (rawWidth <= 0 || rawHeight <= 0 || rowStride <= 0 || pixelStride <= 0) return null
        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        val turned = normalizedRotation == 90 || normalizedRotation == 270
        val upW = if (turned) rawHeight else rawWidth
        val upH = if (turned) rawWidth else rawHeight

        val cropLeft = (upW * DateScanBand.MIN_X).toInt().coerceIn(0, upW - 1)
        val cropRight = (upW * DateScanBand.MAX_X).toInt().coerceIn(cropLeft + 1, upW)
        val cropTop = (upH * DateScanBand.MIN_Y).toInt().coerceIn(0, upH - 1)
        val cropBottom = (upH * DateScanBand.MAX_Y).toInt().coerceIn(cropTop + 1, upH)
        val cropW = cropRight - cropLeft
        val cropH = cropBottom - cropTop

        val dstW = minOf(cropW, preset.targetWidth).coerceAtLeast(1)
        val dstH = ((cropH.toLong() * dstW + cropW / 2) / cropW).toInt().coerceAtLeast(1)

        // Bulk-copy only the needed raw rows into a Kotlin ByteArray once to avoid per-pixel direct ByteBuffer JNI overhead.
        val (minRy, maxRyExclusive) = rawRowRange(
            cropLeft, cropTop, cropRight, cropBottom, rawWidth, rawHeight, normalizedRotation,
        )
        val startOffset = minRy * rowStride
        val lastNeededRow = (maxRyExclusive - 1).coerceAtLeast(minRy)
        val endOffset = (lastNeededRow * rowStride + (rawWidth - 1) * pixelStride + 1).coerceAtMost(buffer.limit())
        if (startOffset < 0 || endOffset <= startOffset) return null

        val rawBytes = ByteArray(endOffset - startOffset)
        val dup = buffer.duplicate()
        dup.position(startOffset)
        dup.get(rawBytes)

        val luma = FloatArray(dstW * dstH)
        for (dy in 0 until dstH) {
            val uy0 = cropTop + (dy * cropH) / dstH
            val uy1 = maxOf(uy0 + 1, cropTop + ((dy + 1) * cropH) / dstH).coerceAtMost(cropBottom)
            val dstRow = dy * dstW
            for (dx in 0 until dstW) {
                val ux0 = cropLeft + (dx * cropW) / dstW
                val ux1 = maxOf(ux0 + 1, cropLeft + ((dx + 1) * cropW) / dstW).coerceAtMost(cropRight)
                var sum = 0
                var count = 0
                for (uy in uy0 until uy1) {
                    for (ux in ux0 until ux1) {
                        val rx: Int
                        val ry: Int
                        when (normalizedRotation) {
                            90 -> {
                                rx = uy
                                ry = rawHeight - 1 - ux
                            }
                            180 -> {
                                rx = rawWidth - 1 - ux
                                ry = rawHeight - 1 - uy
                            }
                            270 -> {
                                rx = rawWidth - 1 - uy
                                ry = ux
                            }
                            else -> {
                                rx = ux
                                ry = uy
                            }
                        }
                        val idx = (ry - minRy) * rowStride + rx * pixelStride
                        if (idx in rawBytes.indices) {
                            sum += rawBytes[idx].toInt() and 0xFF
                            count++
                        }
                    }
                }
                luma[dstRow + dx] = if (count > 0) sum.toFloat() / count else 0f
            }
        }

        return enhanceDownscaled(luma, dstW, dstH, preset)
    }

    /**
     * Enhances a colour picture of [width] by [height] pixels with [preset]. [readRow] puts the ARGB pixels of one row
     * into its array, so the picture is read one row at a time with no copy of all its pixels.
     */
    fun enhanceArgb(width: Int, height: Int, preset: EnhancePreset, readRow: (y: Int, row: IntArray) -> Unit): EnhancedImage? {
        val (luma, dstW, dstH) = downscaleLuma(width, height, preset.targetWidth, readRow) ?: return null
        return enhanceDownscaled(luma, dstW, dstH, preset)
    }

    /**
     * The luminance of a colour picture of [width] by [height] pixels, with area averaging to at most [targetWidth]
     * pixels wide. [readRow] puts the ARGB pixels of one row into its array.
     */
    internal fun downscaleLuma(
        width: Int,
        height: Int,
        targetWidth: Int,
        readRow: (y: Int, row: IntArray) -> Unit,
    ): Triple<FloatArray, Int, Int>? {
        if (width <= 0 || height <= 0 || targetWidth <= 0) return null
        val dstW = minOf(width, targetWidth)
        val dstH = ((height.toLong() * dstW + width / 2) / width).toInt().coerceAtLeast(1)
        val sums = FloatArray(dstW * dstH)
        val counts = IntArray(dstW * dstH)
        val row = IntArray(width)
        val column = IntArray(width) { x -> (x.toLong() * dstW / width).toInt().coerceAtMost(dstW - 1) }
        for (y in 0 until height) {
            readRow(y, row)
            val dy = (y.toLong() * dstH / height).toInt().coerceAtMost(dstH - 1)
            val base = dy * dstW
            for (x in 0 until width) {
                val argb = row[x]
                val r = (argb shr 16) and 0xFF
                val g = (argb shr 8) and 0xFF
                val b = argb and 0xFF
                val index = base + column[x]
                sums[index] += 0.299f * r + 0.587f * g + 0.114f * b
                counts[index]++
            }
        }
        for (i in sums.indices) if (counts[i] > 0) sums[i] /= counts[i]
        return Triple(sums, dstW, dstH)
    }

    /** Applies Gaussian dot-fusion blur and local background contrast normalization to a downscaled luma buffer. */
    internal fun enhanceDownscaled(
        luma: FloatArray,
        width: Int,
        height: Int,
        preset: EnhancePreset,
    ): EnhancedImage {
        val size = width * height
        val tmp = FloatArray(size)
        val blurred = FloatArray(size)
        val bg = FloatArray(size)

        gaussianBlurSeparable(luma, tmp, blurred, width, height, preset.blurSigma)
        val boxRadius = maxOf(10, width / 20)
        boxBlurSeparable(blurred, tmp, bg, width, height, boxRadius)

        val pixels = IntArray(size)
        val sign = if (preset.invert) -1f else 1f
        val gain = preset.contrastGain
        for (i in 0 until size) {
            val diff = blurred[i] - bg[i]
            val v = (225f + sign * diff * gain).toInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return EnhancedImage(width, height, pixels)
    }

    private fun rawRowRange(
        cropLeft: Int,
        cropTop: Int,
        cropRight: Int,
        cropBottom: Int,
        rawWidth: Int,
        rawHeight: Int,
        rotationDegrees: Int,
    ): Pair<Int, Int> = when (rotationDegrees) {
        90 -> (rawHeight - cropRight).coerceIn(0, rawHeight - 1) to (rawHeight - cropLeft).coerceIn(1, rawHeight)
        180 -> (rawHeight - cropBottom).coerceIn(0, rawHeight - 1) to (rawHeight - cropTop).coerceIn(1, rawHeight)
        270 -> cropLeft.coerceIn(0, rawHeight - 1) to cropRight.coerceIn(1, rawHeight)
        else -> cropTop.coerceIn(0, rawHeight - 1) to cropBottom.coerceIn(1, rawHeight)
    }

    private fun gaussianBlurSeparable(
        src: FloatArray,
        tmp: FloatArray,
        dst: FloatArray,
        width: Int,
        height: Int,
        sigma: Float,
    ) {
        if (sigma <= 0.1f) {
            src.copyInto(dst)
            return
        }
        val radius = ceil(2.5f * sigma).toInt().coerceAtLeast(1)
        val kernel = FloatArray(radius * 2 + 1)
        val invTwoSigmaSq = 1f / (2f * sigma * sigma)
        var weightSum = 0f
        for (i in -radius..radius) {
            val w = exp(-(i * i) * invTwoSigmaSq)
            kernel[i + radius] = w
            weightSum += w
        }
        for (i in kernel.indices) kernel[i] /= weightSum

        val lastX = width - 1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var acc = 0f
                for (k in -radius..radius) {
                    val sx = (x + k).coerceIn(0, lastX)
                    acc += src[row + sx] * kernel[k + radius]
                }
                tmp[row + x] = acc
            }
        }

        val lastY = height - 1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var acc = 0f
                for (k in -radius..radius) {
                    val sy = (y + k).coerceIn(0, lastY)
                    acc += tmp[sy * width + x] * kernel[k + radius]
                }
                dst[row + x] = acc
            }
        }
    }

    private fun boxBlurSeparable(
        src: FloatArray,
        tmp: FloatArray,
        dst: FloatArray,
        width: Int,
        height: Int,
        radius: Int,
    ) {
        val window = radius * 2 + 1
        val invWindow = 1f / window
        val lastX = width - 1
        for (y in 0 until height) {
            val row = y * width
            var sum = src[row] * (radius + 1)
            for (k in 1..radius) {
                sum += src[row + k.coerceAtMost(lastX)]
            }
            for (x in 0 until width) {
                tmp[row + x] = sum * invWindow
                val outX = (x - radius).coerceAtLeast(0)
                val inX = (x + radius + 1).coerceAtMost(lastX)
                sum += src[row + inX] - src[row + outX]
            }
        }

        val lastY = height - 1
        for (x in 0 until width) {
            var sum = tmp[x] * (radius + 1)
            for (k in 1..radius) {
                sum += tmp[k.coerceAtMost(lastY) * width + x]
            }
            for (y in 0 until height) {
                dst[y * width + x] = sum * invWindow
                val outY = (y - radius).coerceAtLeast(0)
                val inY = (y + radius + 1).coerceAtMost(lastY)
                sum += tmp[inY * width + x] - tmp[outY * width + x]
            }
        }
    }
}
