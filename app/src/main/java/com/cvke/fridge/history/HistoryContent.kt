// Prepare the history of used and discarded food and its totals.
package com.cvke.fridge.history

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome

data class HistoryLine(
    val changeId: String,
    val batchId: String,
    val productId: String,
    val name: String,
    val category: Category,
    val unit: MeasureUnit?,
    val quantity: Long,
    val outcome: Outcome,
    val date: CalendarDate,
)

enum class HistoryFilter {
    ALL,
    USED,
    THROWN_AWAY;

    fun accepts(outcome: Outcome): Boolean = when (this) {
        ALL -> true
        USED -> outcome == Outcome.USED
        THROWN_AWAY -> outcome == Outcome.THROWN_AWAY
    }
}

enum class DayName { TODAY, YESTERDAY, DATE }

sealed interface HistoryItem {
    val key: String

    data class Day(val date: CalendarDate, val name: DayName) : HistoryItem {
        override val key: String get() = "day-${date.text}"
    }

    data class Entry(val line: HistoryLine, val day: DayName) : HistoryItem {
        override val key: String get() = line.changeId
    }
}

enum class HistoryPeriod {
    THIS_MONTH,
    LAST_MONTH,
    ALL;

    fun contains(date: CalendarDate, today: CalendarDate): Boolean = when (this) {
        THIS_MONTH -> date.year == today.year && date.month == today.month
        LAST_MONTH -> {
            val year = if (today.month == 1) today.year - 1 else today.year
            val month = if (today.month == 1) 12 else today.month - 1
            date.year == year && date.month == month
        }
        ALL -> true
    }
}

data class QuantityTotal(val unit: MeasureUnit?, val quantity: Long)

data class OutcomeTotal(val batchCount: Int, val quantities: List<QuantityTotal>)

data class ThrownAwayProduct(val productId: String, val name: String, val category: Category, val batchCount: Int)

data class HistorySummary(val used: OutcomeTotal, val thrownAway: OutcomeTotal, val mostThrownAway: List<ThrownAwayProduct>) {
    val isEmpty: Boolean
        get() = used.batchCount == 0 && thrownAway.batchCount == 0
}

data class HistoryContent(
    val lines: List<HistoryLine>,
    private val items: Map<HistoryFilter, List<HistoryItem>>,
    private val summaries: Map<HistoryPeriod, HistorySummary>,
) {
    fun items(filter: HistoryFilter): List<HistoryItem> = items.getValue(filter)

    fun summary(period: HistoryPeriod): HistorySummary = summaries.getValue(period)

    companion object {
        const val MOST_THROWN_AWAY = 3

        fun of(inventory: Inventory, today: CalendarDate): HistoryContent {
            val lines = lines(inventory)
            return HistoryContent(
                lines = lines,
                items = HistoryFilter.entries.associateWith { items(lines, it, today) },
                summaries = HistoryPeriod.entries.associateWith { summary(lines, it, today) },
            )
        }

        fun lines(inventory: Inventory): List<HistoryLine> {
            return inventory.history.asReversed().mapNotNull { entry ->
                val product = inventory.product(entry.productId) ?: return@mapNotNull null
                HistoryLine(
                    entry.changeId, entry.batchId, product.id, product.name, product.category, entry.unit,
                    entry.quantity, entry.outcome, entry.date,
                )
            }.sortedByDescending { it.date }
        }

        fun items(lines: List<HistoryLine>, filter: HistoryFilter, today: CalendarDate): List<HistoryItem> = buildList {
            var day: CalendarDate? = null
            for (line in lines) {
                if (!filter.accepts(line.outcome)) continue
                val name = dayName(line.date, today)
                if (line.date != day) add(HistoryItem.Day(line.date, name))
                add(HistoryItem.Entry(line, name))
                day = line.date
            }
        }

        fun dayName(date: CalendarDate, today: CalendarDate): DayName = when (today.daysUntil(date)) {
            0 -> DayName.TODAY
            -1 -> DayName.YESTERDAY
            else -> DayName.DATE
        }

        fun summary(lines: List<HistoryLine>, period: HistoryPeriod, today: CalendarDate): HistorySummary {
            val inPeriod = lines.filter { period.contains(it.date, today) }
            return HistorySummary(
                used = total(inPeriod, Outcome.USED),
                thrownAway = total(inPeriod, Outcome.THROWN_AWAY),
                mostThrownAway = mostThrownAway(inPeriod, MOST_THROWN_AWAY),
            )
        }

        fun total(lines: List<HistoryLine>, outcome: Outcome): OutcomeTotal {
            val matching = lines.filter { it.outcome == outcome }
            return OutcomeTotal(matching.distinctBy { it.batchId }.size, totals(matching))
        }

        fun totals(lines: List<HistoryLine>): List<QuantityTotal> = lines
            .groupBy { it.unit }
            .map { (unit, group) -> QuantityTotal(unit, group.sumOf { it.quantity }) }
            .sortedBy { it.unit?.ordinal ?: Int.MAX_VALUE }

        fun mostThrownAway(lines: List<HistoryLine>, limit: Int): List<ThrownAwayProduct> = lines
            .filter { it.outcome == Outcome.THROWN_AWAY }
            .groupBy { it.productId }
            .map { (id, group) ->
                val newest = group.maxBy { it.date }
                ThrownAwayProduct(id, newest.name, newest.category, group.distinctBy { it.batchId }.size) to newest.date
            }
            .sortedWith(
                compareByDescending<Pair<ThrownAwayProduct, CalendarDate>> { it.first.batchCount }
                    .thenByDescending { it.second }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.first.name }
                    .thenBy { it.first.productId },
            )
            .take(limit.coerceAtLeast(0))
            .map { it.first }
    }
}
