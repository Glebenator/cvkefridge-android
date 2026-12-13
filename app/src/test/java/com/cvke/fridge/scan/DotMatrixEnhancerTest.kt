package com.cvke.fridge.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DotMatrixEnhancerTest {
    private fun grayOf(argb: Int): Int = argb and 0xFF

    @Test
    fun darkDotsBridgeGapsIntoContinuousDarkStrokeWhileBrightGlareIsSuppressed() {
        val width = 120
        val height = 60
        // Uniform mid-yellow background (luma 160), a horizontal row of discrete dark dots spaced 4px apart,
        // and a bright vertical specular highlight (luma 245) crossing nearby.
        val luma = FloatArray(width * height) { 160f }
        val strokeY = 30
        for (x in 20..100 step 4) {
            luma[strokeY * width + x] = 20f
            luma[(strokeY + 1) * width + x] = 20f
        }
        // Bright glare column at x = 62 (between dots).
        for (y in 0 until height) {
            luma[y * width + 62] = 245f
        }

        val result = DotMatrixEnhancer.enhanceDownscaled(luma, width, height, EnhancePreset.DOT_MEDIUM)

        // Gap pixel between dots (x=30, dot at 28 and 32) becomes clearly darker than the flat background (~225).
        val bgPixel = grayOf(result.argbPixels[5 * width + 5])
        val gapPixel = grayOf(result.argbPixels[strokeY * width + 30])
        val glarePixel = grayOf(result.argbPixels[10 * width + 62])
        assertTrue("Expected flat background near 225, was $bgPixel", bgPixel in 210..240)
        assertTrue("Expected gap between dots ($gapPixel) to darken well below background ($bgPixel)", gapPixel < bgPixel - 20)
        assertTrue("Expected bright glare ($glarePixel) to stay light (>= 225)", glarePixel >= 225)
    }

    @Test
    fun lightOnDarkPresetInvertsBrightInkDotsIntoDarkStrokesOnLightBackground() {
        val width = 120
        val height = 60
        val luma = FloatArray(width * height) { 35f }
        for (x in 20..100 step 4) {
            for (dy in 0..1) {
                for (dx in 0..1) {
                    luma[(30 + dy) * width + (x + dx)] = 230f
                }
            }
        }

        val result = DotMatrixEnhancer.enhanceDownscaled(luma, width, height, EnhancePreset.LIGHT_ON_DARK)

        val bgPixel = grayOf(result.argbPixels[5 * width + 5])
        val dotPixel = grayOf(result.argbPixels[30 * width + 32])
        val gapPixel = grayOf(result.argbPixels[30 * width + 34])
        assertTrue("Expected light background (~225), was $bgPixel", bgPixel in 210..240)
        assertTrue("Expected inverted bright dot ($dotPixel) to become dark (< 140)", dotPixel < 140)
        assertTrue("Expected gap between inverted dots ($gapPixel) to bridge darker than background ($bgPixel)", gapPixel < bgPixel - 40)
    }

    @Test
    fun aColourPictureGivesItsLuminanceWithAreaAveragingReadOneRowAtATime() {
        // Four columns: white, black, red, blue. The picture is 8 pixels wide and goes to 4.
        val colours = intArrayOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFF0000.toInt(), 0xFF0000FF.toInt())
        var rowsRead = 0
        val (luma, width, height) = checkNotNull(
            DotMatrixEnhancer.downscaleLuma(8, 4, targetWidth = 4) { _, row ->
                rowsRead++
                for (x in row.indices) row[x] = colours[x / 2]
            },
        )
        assertEquals(4, width)
        assertEquals(2, height)
        assertEquals(4, rowsRead)
        assertEquals(255f, luma[0], 0.5f)
        assertEquals(0f, luma[1], 0.5f)
        assertEquals(0.299f * 255, luma[2], 0.5f)
        assertEquals(0.114f * 255, luma[3], 0.5f)
    }

    @Test
    fun localContrastKeepsAThinDarkStrokeSharpWithNoBlur() {
        val width = 200
        val height = 80
        val result = checkNotNull(
            DotMatrixEnhancer.enhanceArgb(width, height, EnhancePreset.LOCAL_CONTRAST) { y, row ->
                // A faint grey stroke one pixel high on a light background.
                val value = if (y == 40) 150 else 170
                row.fill((0xFF shl 24) or (value shl 16) or (value shl 8) or value)
            },
        )
        val stroke = grayOf(result.argbPixels[40 * width + 100])
        val above = grayOf(result.argbPixels[38 * width + 100])
        assertTrue("Expected the faint stroke ($stroke) to be much darker than the background ($above)", stroke < above - 40)
        assertTrue("Expected no blur next to the stroke ($above)", above >= 215)
    }
}
