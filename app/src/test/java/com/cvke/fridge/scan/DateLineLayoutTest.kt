package com.cvke.fridge.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DateLineLayoutTest {
    @Test
    fun mergesHorizontallySplitDateTokensOnSameVisualRowAndDropsDotNoise() {
        val boxes = listOf(
            RecognizedBox("BEST", left = 120, top = 400, right = 300, bottom = 470),
            RecognizedBox("BEFORE/MEILLEUR", left = 340, top = 385, right = 880, bottom = 455),
            RecognizedBox("•", left = 500, top = 480, right = 515, bottom = 495),
            RecognizedBox("2027", left = 120, top = 520, right = 340, bottom = 590),
            RecognizedBox("JA 10", left = 380, top = 505, right = 600, bottom = 575),
            RecognizedBox("23:46/22 A173204E", left = 120, top = 630, right = 820, bottom = 700),
        )

        val result = DateLineLayout.extract(boxes, width = 1000, height = 1000, filterToBand = true)

        assertEquals(
            listOf("BEST BEFORE/MEILLEUR", "2027 JA 10", "23:46/22 A173204E"),
            result.mergedLines,
        )
        assertEquals(6, result.rawInBand.size)
        assertTrue(result.rawOutOfBand.isEmpty())
    }

    @Test
    fun keepsStackedLinesSeparateEvenWhenHorizontallyAligned() {
        val boxes = listOf(
            RecognizedBox("BEST BEFORE", left = 200, top = 380, right = 650, bottom = 450),
            RecognizedBox("2027 JA 10", left = 200, top = 460, right = 600, bottom = 530),
        )

        val result = DateLineLayout.extract(boxes, width = 1000, height = 1000, filterToBand = true)

        assertEquals(listOf("BEST BEFORE", "2027 JA 10"), result.mergedLines)
    }

    @Test
    fun filtersOutOfBandBoxesAndMapsCroppedBandCoordinatesBackToFullFrame() {
        val fullBoxes = listOf(
            RecognizedBox("BRAND", left = 200, top = 50, right = 500, bottom = 120),
            RecognizedBox("2027 JA 10", left = 200, top = 450, right = 600, bottom = 520),
            RecognizedBox("500 g", left = 200, top = 850, right = 400, bottom = 920),
        )
        val pass1 = DateLineLayout.extract(fullBoxes, width = 1000, height = 1000, filterToBand = true)
        assertEquals(listOf("2027 JA 10"), pass1.mergedLines)
        assertEquals(listOf("BRAND", "500 g"), pass1.rawOutOfBand)

        val pass2 = DateLineLayout.extract(
            boxes = listOf(RecognizedBox("2027 JA 10", left = 100, top = 100, right = 300, bottom = 150)),
            width = 400,
            height = 200,
            filterToBand = false,
            bandOffsetX = DateScanBand.MIN_X,
            bandOffsetY = DateScanBand.MIN_Y,
            bandScaleX = DateScanBand.MAX_X - DateScanBand.MIN_X,
            bandScaleY = DateScanBand.MAX_Y - DateScanBand.MIN_Y,
        )
        val mapped = pass2.boxes.single()
        assertTrue(mapped.inBand)
        assertEquals(0.05f + 0.25f * 0.90f, mapped.left, 0.001f)
        assertEquals(0.25f + 0.50f * 0.50f, mapped.top, 0.001f)
    }

    @Test
    fun aScanWindowBandReplacesTheFixedBand() {
        val boxes = listOf(
            RecognizedBox("BEST BEFORE", left = 300, top = 120, right = 700, bottom = 160),
            RecognizedBox("13.03.27", left = 350, top = 180, right = 650, bottom = 220),
            RecognizedBox("500 g", left = 400, top = 600, right = 600, bottom = 640),
        )
        val band = NormalizedRect(0.2f, 0.1f, 0.8f, 0.25f)
        val result = DateLineLayout.extract(boxes, width = 1000, height = 1000, filterToBand = true, band = band)
        assertEquals(listOf("BEST BEFORE", "13.03.27"), result.mergedLines)
        assertEquals(listOf("500 g"), result.rawOutOfBand)
    }
}
