package com.cvke.fridge.ui

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.GoodUntil
import com.cvke.fridge.core.GoodUntilSource
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCalendarTest {
    private fun d(text: String) = checkNotNull(CalendarDate.parse(text))

    private fun batch(id: String, date: String, freshness: Freshness) = CalendarBatch(
        id = id,
        productId = "p-$id",
        name = "Food $id",
        category = Category.DAIRY,
        quantity = 1_000L,
        unit = null,
        areaName = "Fridge",
        goodUntil = GoodUntil(d(date), GoodUntilSource.PRINTED),
        daysLeft = when (freshness) {
            Freshness.EXPIRED -> -1
            Freshness.EXPIRING -> 1
            else -> 7
        },
        freshness = freshness,
    )

    @Test
    fun monthCellsAlignToLocaleFirstDayOfWeekAndCoverFullWeeks() {
        // December 2026 starts on a Tuesday (Dec 1) and has 31 days (ends on Thursday).
        val dec2026 = CalendarMonth(2026, 12)
        val today = d("2026-12-10")

        val sunStart = HomeCalendar.monthCells(dec2026, DayOfWeek.SUNDAY, today, emptyMap())
        assertEquals(35, sunStart.size)
        assertEquals(d("2026-11-29"), sunStart.first().date)
        assertFalse(sunStart.first().inMonth)
        assertEquals(d("2026-12-01"), sunStart[2].date)
        assertTrue(sunStart[2].inMonth)
        assertEquals(d("2027-01-02"), sunStart.last().date)
        assertFalse(sunStart.last().inMonth)
        assertEquals(1, sunStart.count { it.isToday })
        assertEquals(today, sunStart.single { it.isToday }.date)

        val monStart = HomeCalendar.monthCells(dec2026, DayOfWeek.MONDAY, today, emptyMap())
        assertEquals(35, monStart.size)
        assertEquals(d("2026-11-30"), monStart.first().date)
        assertEquals(d("2026-12-01"), monStart[1].date)
        assertEquals(d("2027-01-03"), monStart.last().date)
    }

    @Test
    fun weekCellsReturnSevenDaysContainingAnchor() {
        val anchor = d("2026-12-10") // Thursday
        val monWeek = HomeCalendar.weekCells(anchor, DayOfWeek.MONDAY, anchor, emptyMap())
        assertEquals(7, monWeek.size)
        assertEquals(d("2026-12-07"), monWeek.first().date)
        assertEquals(d("2026-12-13"), monWeek.last().date)
        assertTrue(monWeek[3].isToday)
    }

    @Test
    fun monthArithmeticCrossesYearBoundaries() {
        assertEquals(CalendarMonth(2027, 1), CalendarMonth(2026, 12).plusMonths(1))
        assertEquals(CalendarMonth(2025, 12), CalendarMonth(2026, 1).plusMonths(-1))
    }

    @Test
    fun dotFreshnessesOrderMostUrgentFirstAndCapAtThree() {
        val date = d("2026-12-10")
        val cell = CalendarDayCell(
            date = date,
            inMonth = true,
            isToday = true,
            batches = listOf(
                batch("1", "2026-12-10", Freshness.FRESH),
                batch("2", "2026-12-10", Freshness.EXPIRED),
                batch("3", "2026-12-10", Freshness.EXPIRING),
                batch("4", "2026-12-10", Freshness.EXPIRED),
            ),
        )
        assertEquals(listOf(Freshness.EXPIRED, Freshness.EXPIRED, Freshness.EXPIRING), cell.dotFreshnesses)
    }

    @Test
    fun nextScheduledDateFindsEarliestDateStrictlyAfterAnchor() {
        val scheduled = mapOf(
            d("2026-12-09") to listOf(batch("1", "2026-12-09", Freshness.EXPIRED)),
            d("2026-12-10") to listOf(batch("2", "2026-12-10", Freshness.EXPIRING)),
            d("2026-12-15") to listOf(batch("3", "2026-12-15", Freshness.FRESH)),
            d("2026-12-12") to listOf(batch("4", "2026-12-12", Freshness.EXPIRING)),
        )
        assertEquals(d("2026-12-12"), HomeCalendar.nextScheduledDate(d("2026-12-10"), scheduled))
        assertEquals(d("2026-12-15"), HomeCalendar.nextScheduledDate(d("2026-12-12"), scheduled))
        assertNull(HomeCalendar.nextScheduledDate(d("2026-12-15"), scheduled))
    }
}
