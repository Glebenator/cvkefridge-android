package com.cvke.fridge.scan

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
    fun yPlaneRotationAndRowStridePlaceDarkMarkInTheExpectedUprightQuadrant() {
        // Test all 4 camera rotations with rowStride padding (rowStride > rawWidth).
        val rawW = 200
        val rawH = 120
        val rowStride = 224

        for (rotation in listOf(0, 90, 180, 270)) {
            val turned = rotation == 90 || rotation == 270
            val upW = if (turned) rawH else rawW
            val upH = if (turned) rawW else rawH
            val raw = ByteArray(rawH * rowStride) { 180.toByte() }

            // Paint a dark square in the upright upper-left inside the scan band (x: 20%..30%, y: 35%..45%).
            for (uy in (upH * 0.35f).toInt() until (upH * 0.45f).toInt()) {
                for (ux in (upW * 0.20f).toInt() until (upW * 0.30f).toInt()) {
                    val (rx, ry) = when (rotation) {
                        90 -> uy to (rawH - 1 - ux)
                        180 -> (rawW - 1 - ux) to (rawH - 1 - uy)
                        270 -> (rawW - 1 - uy) to ux
                        else -> ux to uy
                    }
                    raw[ry * rowStride + rx] = 20.toByte()
                }
            }

            val enhanced = DotMatrixEnhancer.enhanceYPlaneBand(
                buffer = ByteBuffer.wrap(raw),
                rowStride = rowStride,
                pixelStride = 1,
                rawWidth = rawW,
                rawHeight = rawH,
                rotationDegrees = rotation,
                preset = EnhancePreset.DOT_MEDIUM,
            )
            assertNotNull("Expected enhanced image for rotation $rotation", enhanced)
            enhanced!!
            // Inside the band (X: 5%..95%, Y: 25%..75%), upright (25%, 40%) maps to band (~22%, ~30%).
            val markX = (enhanced.width * 0.22f).toInt()
            val markY = (enhanced.height * 0.30f).toInt()
            val farX = (enhanced.width * 0.80f).toInt()
            val farY = (enhanced.height * 0.80f).toInt()
            val markGray = grayOf(enhanced.argbPixels[markY * enhanced.width + markX])
            val farGray = grayOf(enhanced.argbPixels[farY * enhanced.width + farX])
            assertTrue(
                "Rotation $rotation: expected mark ($markGray) much darker than background ($farGray)",
                markGray < farGray - 50,
            )
            assertEquals(true, enhanced.width <= EnhancePreset.DOT_MEDIUM.targetWidth)
        }
    }
}
