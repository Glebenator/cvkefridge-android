package com.cvke.fridge.scan

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The place of the scan window in the pictures of the camera, and the sharpness of a part of a picture. */
class ScanGeometryTest {
    private fun assertRect(expected: NormalizedRect, actual: NormalizedRect) {
        assertEquals(expected.left, actual.left, 0.002f)
        assertEquals(expected.top, actual.top, 0.002f)
        assertEquals(expected.right, actual.right, 0.002f)
        assertEquals(expected.bottom, actual.bottom, 0.002f)
    }

    @Test
    fun theWindowOfAViewfinderWithTheAspectOfThePictureHasTheSameFractions() {
        val spec = ScanWindowSpec(1000f, 2000f, left = 100f, top = 850f, right = 900f, bottom = 1150f)
        assertRect(NormalizedRect(0.1f, 0.425f, 0.9f, 0.575f), ScanGeometry.windowInImage(spec, 500, 1000))
    }

    @Test
    fun aViewfinderThatCutsTheEdgesOfThePictureMovesTheWindowInTheFullPicture() {
        // A 1000 x 1000 view shows the middle of a 1000 x 2000 picture (fill centre): the top and bottom quarters are cut.
        val spec = ScanWindowSpec(1000f, 1000f, left = 100f, top = 400f, right = 900f, bottom = 600f)
        assertRect(NormalizedRect(0.1f, 0.45f, 0.9f, 0.55f), ScanGeometry.windowInImage(spec, 1000, 2000))
    }

    @Test
    fun aRectangleOfTheUprightCropGoesToTheBufferAndBackForEachTurn() {
        val bufferWidth = 400
        val bufferHeight = 300
        val crop = PixelRect(40, 30, 360, 270)
        val region = NormalizedRect(0.1f, 0.2f, 0.5f, 0.4f)
        for (rotation in listOf(0, 90, 180, 270)) {
            val pixels = ScanGeometry.cropToBuffer(region, crop, rotation)
            assertTrue("$rotation: $pixels is in the crop", pixels.left >= crop.left && pixels.right <= crop.right)
            assertTrue("$rotation: $pixels is in the crop", pixels.top >= crop.top && pixels.bottom <= crop.bottom)
            val upright = ScanGeometry.bufferToUpright(pixels, bufferWidth, bufferHeight, rotation)
            val visible = ScanGeometry.bufferToUpright(crop, bufferWidth, bufferHeight, rotation)
            // The region in fractions of the visible crop, from the fractions of the full upright buffer.
            val inCrop = NormalizedRect(
                (upright.left - visible.left) / visible.width,
                (upright.top - visible.top) / visible.height,
                (upright.right - visible.left) / visible.width,
                (upright.bottom - visible.top) / visible.height,
            )
            assertRect(region, inCrop)
        }
    }

    @Test
    fun aTurnOfNinetyDegreesPutsTheTopOfTheUprightPictureAtTheLeftOfTheBuffer() {
        // The upright top strip of a buffer of 400 x 300 turned 90 degrees is the left column strip of the buffer.
        val pixels = ScanGeometry.cropToBuffer(NormalizedRect(0f, 0f, 1f, 0.25f), PixelRect(0, 0, 400, 300), 90)
        assertEquals(PixelRect(0, 0, 100, 300), pixels)
        val turned = ScanGeometry.cropToBuffer(NormalizedRect(0f, 0f, 1f, 0.25f), PixelRect(0, 0, 400, 300), 270)
        assertEquals(PixelRect(300, 0, 400, 300), turned)
    }

    @Test
    fun sharpEdgesHaveAHigherScoreThanASoftGradient() {
        val width = 200
        val height = 100
        val rowStride = 208
        val sharp = ByteArray(rowStride * height) { i -> if ((i % rowStride / 4) % 2 == 0) 20 else 230.toByte() }
        val soft = ByteArray(rowStride * height) { i -> (60 + (i % rowStride) / 2).toByte() }
        val rect = PixelRect(0, 0, width, height)
        val sharpScore = Sharpness.score(ByteBuffer.wrap(sharp), rowStride, 1, rect)
        val softScore = Sharpness.score(ByteBuffer.wrap(soft), rowStride, 1, rect)
        assertTrue("sharp $sharpScore > 10 x soft $softScore", sharpScore > softScore * 10 && sharpScore > 20f)
        assertEquals(0f, Sharpness.score(ByteBuffer.wrap(sharp), rowStride, 1, PixelRect(0, 0, 2, 2)), 0f)
    }
}
