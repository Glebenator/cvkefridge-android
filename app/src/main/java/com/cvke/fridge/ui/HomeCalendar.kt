// Prepare the calendar dates and selection for the Home screen.
package com.cvke.fridge.ui

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Freshness
import java.time.DayOfWeek
import java.time.LocalDate

data class CalendarMonth(val year: Int, val month: Int) {
    fun plusMonths(delta: Int): CalendarMonth {
        val total = year * 12 + (month - 1) + delta
        val nextYear = Math.floorDiv(total, 12)
        val nextMonth = Math.floorMod(total, 12) + 1
        return CalendarMonth(nextYear, nextMonth)
    }

    fun firstDay(): CalendarDate = checkNotNull(CalendarDate.of(year, month, 1))

    companion object {
        fun of(date: CalendarDate): CalendarMonth = CalendarMonth(date.year, date.month)
    }
}

data class CalendarDayCell(
    val date: CalendarDate,
    val inMonth: Boolean,
    val isToday: Boolean,
    val batches: List<CalendarBatch>,
) {
    val dotFreshnesses: List<Freshness>
        get() = if (batches.isEmpty()) {
            emptyList()
        } else {
            batches
                .sortedBy { urgencyRank(it.freshness) }
                .take(MAX_DOTS)
                .map { it.freshness }
        }

    companion object {
        const val MAX_DOTS = 3

        private fun urgencyRank(freshness: Freshness): Int = when (freshness) {
            Freshness.EXPIRED -> 0
            Freshness.EXPIRING -> 1
            Freshness.FRESH -> 2
            Freshness.NO_EXPIRY_DATE -> 3
        }
    }
}

object HomeCalendar {
    fun weekdayOrder(firstDayOfWeek: DayOfWeek): List<DayOfWeek> =
        List(7) { offset -> firstDayOfWeek.plus(offset.toLong()) }

    fun monthCells(
        month: CalendarMonth,
        firstDayOfWeek: DayOfWeek,
        today: CalendarDate,
        scheduled: Map<CalendarDate, List<CalendarBatch>>,
    ): List<CalendarDayCell> {
        val first = LocalDate.of(month.year, month.month, 1)
        val leadingDays = Math.floorMod(first.dayOfWeek.value - firstDayOfWeek.value, 7)
        val daysInMonth = first.lengthOfMonth()
        val totalCells = ((leadingDays + daysInMonth + 6) / 7) * 7
        val start = first.minusDays(leadingDays.toLong())
        return cells(start, totalCells, today, scheduled, month)
    }

    fun weekCells(
        anchor: CalendarDate,
        firstDayOfWeek: DayOfWeek,
        today: CalendarDate,
        scheduled: Map<CalendarDate, List<CalendarBatch>>,
    ): List<CalendarDayCell> {
        val localAnchor = LocalDate.of(anchor.year, anchor.month, anchor.day)
        val offset = Math.floorMod(localAnchor.dayOfWeek.value - firstDayOfWeek.value, 7)
        val start = localAnchor.minusDays(offset.toLong())
        return cells(start, 7, today, scheduled)
    }

    private fun cells(
        start: LocalDate,
        count: Int,
        today: CalendarDate,
        scheduled: Map<CalendarDate, List<CalendarBatch>>,
        month: CalendarMonth? = null,
    ): List<CalendarDayCell> = List(count) { index ->
        val local = start.plusDays(index.toLong())
        val date = checkNotNull(CalendarDate.of(local.year, local.monthValue, local.dayOfMonth))
        CalendarDayCell(
            date = date,
            inMonth = month == null || (local.year == month.year && local.monthValue == month.month),
            isToday = date == today,
            batches = scheduled[date].orEmpty(),
        )
    }

    fun nextScheduledDate(after: CalendarDate, scheduled: Map<CalendarDate, List<CalendarBatch>>): CalendarDate? =
        scheduled.asSequence().filter { (date, batches) -> date > after && batches.isNotEmpty() }.minOfOrNull { it.key }
}
