package com.cvke.fridge.ui

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Freshness
import java.time.DayOfWeek
import java.time.LocalDate

/** A calendar year and month (month 1..12) displayed by the Home calendar. */
data class CalendarMonth(val year: Int, val month: Int) {
    /** Shifts this month forward or backward by [delta] months. */
    fun plusMonths(delta: Int): CalendarMonth {
        val total = year * 12 + (month - 1) + delta
        val nextYear = Math.floorDiv(total, 12)
        val nextMonth = Math.floorMod(total, 12) + 1
        return CalendarMonth(nextYear, nextMonth)
    }

    /** The first day of this month. */
    fun firstDay(): CalendarDate = checkNotNull(CalendarDate.of(year, month, 1))

    /** The number of days in this month. */
    fun lengthOfMonth(): Int = LocalDate.of(year, month, 1).lengthOfMonth()

    companion object {
        fun of(date: CalendarDate): CalendarMonth = CalendarMonth(date.year, date.month)
    }
}

/**
 * One day cell in the Home expiry calendar.
 *
 * @property inMonth True when the date belongs to the displayed month (always true in week view).
 * @property batches Active batches whose good-until date falls on [date], sorted consistently.
 */
data class CalendarDayCell(
    val date: CalendarDate,
    val inMonth: Boolean,
    val isToday: Boolean,
    val batches: List<CalendarBatch>,
) {
    /** Up to 3 freshness indicator dots ordered by urgency (expired, expiring, fresh). */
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

/** Pure grid and navigation calculations for the Home expiry calendar. */
object HomeCalendar {
    /** The seven days of the week starting with [firstDayOfWeek]. */
    fun weekdayOrder(firstDayOfWeek: DayOfWeek): List<DayOfWeek> =
        List(7) { offset -> firstDayOfWeek.plus(offset.toLong()) }

    /**
     * Full week rows covering [month], aligned to [firstDayOfWeek]. Always returns a multiple of 7 cells (28, 35, or
     * 42) so the grid renders complete weeks.
     */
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
        return List(totalCells) { index ->
            val local = start.plusDays(index.toLong())
            val date = checkNotNull(CalendarDate.of(local.year, local.monthValue, local.dayOfMonth))
            CalendarDayCell(
                date = date,
                inMonth = local.year == month.year && local.monthValue == month.month,
                isToday = date == today,
                batches = scheduled[date].orEmpty(),
            )
        }
    }

    /** The seven day cells of the week containing [anchor], aligned to [firstDayOfWeek]. */
    fun weekCells(
        anchor: CalendarDate,
        firstDayOfWeek: DayOfWeek,
        today: CalendarDate,
        scheduled: Map<CalendarDate, List<CalendarBatch>>,
    ): List<CalendarDayCell> {
        val localAnchor = LocalDate.of(anchor.year, anchor.month, anchor.day)
        val offset = Math.floorMod(localAnchor.dayOfWeek.value - firstDayOfWeek.value, 7)
        val start = localAnchor.minusDays(offset.toLong())
        return List(7) { index ->
            val local = start.plusDays(index.toLong())
            val date = checkNotNull(CalendarDate.of(local.year, local.monthValue, local.dayOfMonth))
            CalendarDayCell(
                date = date,
                inMonth = true,
                isToday = date == today,
                batches = scheduled[date].orEmpty(),
            )
        }
    }

    /** The earliest date strictly after [after] that has at least one scheduled batch, or null if none. */
    fun nextScheduledDate(after: CalendarDate, scheduled: Map<CalendarDate, List<CalendarBatch>>): CalendarDate? {
        var earliest: CalendarDate? = null
        for ((date, batches) in scheduled) {
            if (batches.isEmpty() || date <= after) continue
            if (earliest == null || date < earliest) earliest = date
        }
        return earliest
    }
}
