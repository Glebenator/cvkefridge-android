package com.cvke.fridge.scan

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.inventory.DateCandidate
import com.cvke.fridge.inventory.DateKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DateScanDebouncerTest {
    private fun candidate(date: String, kind: DateKind = DateKind.UNKNOWN, labelWords: String? = null) = DateCandidate(
        date = checkNotNull(CalendarDate.parse(date)),
        kind = kind,
        text = date,
        labelWords = labelWords,
    )

    @Test
    fun twoLabelsOnOneDateStillNeedTwoFramesAndOfferBothChoices() {
        val reads = listOf(candidate("2027-03-14", DateKind.USE_BY), candidate("2027-03-14", DateKind.BEST_BEFORE))
        val debouncer = DateScanDebouncer()
        assertNull(debouncer.read(reads, 100))
        assertEquals(reads, debouncer.read(reads, 200))
    }

    @Test
    fun confirmsStableDateEvenWhenAStrayDateFlickersInTheFrame() {
        val debouncer = DateScanDebouncer()
        val real = candidate("2027-03-14", DateKind.USE_BY, "Use by")
        val stray = candidate("2027-01-01")
        assertNull(debouncer.read(listOf(real, stray), 100))
        assertEquals(listOf(real), debouncer.read(listOf(real), 400))
    }

    @Test
    fun preservesTheLabelWhenOneFrameReadsItAndTheOtherDoesNot() {
        val debouncer = DateScanDebouncer()
        val labeled = candidate("2027-03-14", DateKind.USE_BY, "Use by")
        val unlabeled = candidate("2027-03-14", DateKind.UNKNOWN)
        assertNull(debouncer.read(listOf(labeled), 100))
        assertEquals(listOf(labeled), debouncer.read(listOf(unlabeled), 400))

        val second = DateScanDebouncer()
        assertNull(second.read(listOf(unlabeled), 100))
        assertEquals(listOf(labeled), second.read(listOf(labeled), 400))
    }

    @Test
    fun confirmsBothDatesOfAnAmbiguousReadInOrder() {
        val debouncer = DateScanDebouncer()
        val pair = listOf(candidate("2027-04-03", DateKind.USE_BY, "USE BY"), candidate("2027-03-04", DateKind.USE_BY, "USE BY"))
        assertNull(debouncer.read(pair, 100))
        assertEquals(pair, debouncer.read(pair, 300))
    }

    @Test
    fun ignoresRecentResultUnlessAnUnlabeledDateGainsALabel() {
        val debouncer = DateScanDebouncer()
        val unlabeled = candidate("2027-03-14", DateKind.UNKNOWN)
        val labeled = candidate("2027-03-14", DateKind.USE_BY, "Use by")
        debouncer.ignore(listOf(unlabeled), 1_000)
        // Still ignored while unlabeled.
        assertNull(debouncer.read(listOf(unlabeled), 1_200))
        assertNull(debouncer.read(listOf(unlabeled), 1_400))
        // Immediately allowed if the camera now catches its label.
        assertNull(debouncer.read(listOf(labeled), 1_600))
        assertEquals(listOf(labeled), debouncer.read(listOf(labeled), 1_800))
    }

    @Test
    fun expiresOldSingleReadsOutsideTheWindow() {
        val debouncer = DateScanDebouncer(windowMillis = 2_000)
        val c = candidate("2027-03-14")
        assertNull(debouncer.read(listOf(c), 100))
        assertNull(debouncer.read(listOf(c), 2_200))
        assertEquals(listOf(c), debouncer.read(listOf(c), 2_500))
    }
}
