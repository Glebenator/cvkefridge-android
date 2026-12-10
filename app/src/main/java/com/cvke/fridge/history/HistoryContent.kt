package com.cvke.fridge.history

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.HistoryEntry
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.Product

/**
 * One use or one throw away of a batch, as the history shows it: the history entry of the core with the name, the
 * category, and the unit of its product now.
 *
 * @property changeId The change of the entry. It is different for each entry.
 * @property quantity The quantity that was taken, in thousandths.
 */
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

/** The entries that the list of the history shows. */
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

/** How the list names a day: "Today", "Yesterday", or the date. */
enum class DayName { TODAY, YESTERDAY, DATE }

/** One row of the list of the history: the header of a day, or one entry of that day. */
sealed interface HistoryItem {
    /** A key that is different for each row of the list. */
    val key: String

    data class Day(val date: CalendarDate, val name: DayName) : HistoryItem {
        override val key: String get() = "day-${date.text}"
    }

    /** One entry. [day] is the name of its day, for screen readers. */
    data class Entry(val line: HistoryLine, val day: DayName) : HistoryItem {
        override val key: String get() = line.changeId
    }
}

/**
 * The time of the summary: a calendar month in the time zone of the device, or all of the history. The months follow
 * the calendar, so that two summaries do not count the same entry.
 */
enum class HistoryPeriod {
    THIS_MONTH,
    LAST_MONTH,
    ALL;

    /** True when the [date] is in the period, for the date [today]. */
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

/**
 * The sum of quantities in one unit. A sum never adds two units: 1 l and 500 g are two sums.
 *
 * @property unit The unit, or null for the products that have no unit.
 * @property quantity In thousandths.
 */
data class QuantityTotal(val unit: MeasureUnit?, val quantity: Long)

/**
 * What one outcome came to in a period.
 *
 * @property batchCount The number of batches with an entry of the outcome. A batch with two entries counts one time.
 *   A batch that was partly used and partly thrown away counts for each of the two outcomes.
 * @property quantities The quantities of the entries, one sum for each unit, in the order of the units.
 */
data class OutcomeTotal(val batchCount: Int, val quantities: List<QuantityTotal>)

/** A product, with the number of its batches that were thrown away in a period. */
data class ThrownAwayProduct(val productId: String, val name: String, val category: Category, val batchCount: Int)

/**
 * The summary of a period: what was used, what was thrown away, and the products that were thrown away most often.
 * It has counts and quantities only. The app does not calculate money or other values that it does not have.
 */
data class HistorySummary(val used: OutcomeTotal, val thrownAway: OutcomeTotal, val mostThrownAway: List<ThrownAwayProduct>) {
    /** True when nothing was used or thrown away in the period. */
    val isEmpty: Boolean
        get() = used.batchCount == 0 && thrownAway.batchCount == 0
}

/**
 * What the history shows, calculated from the inventory and the date of today. The history of the core has an entry
 * for each use and each throw away. A delete removes the entries of the deleted batch or product, and an undo removes
 * the entry of the undone change, so they are not here.
 *
 * The filtered rows and period summaries are computed on demand and cached, so writes that happen while the person is
 * on Home or My Fridge do not pay for rebuilding unused history views.
 *
 * @property lines All entries, the newest first: the later date first, and on one date the later change first.
 */
class HistoryContent private constructor(
    val lines: List<HistoryLine>,
    private val today: CalendarDate,
) {
    @Volatile
    private var allItems: List<HistoryItem>? = null

    @Volatile
    private var usedItems: List<HistoryItem>? = null

    @Volatile
    private var thrownAwayItems: List<HistoryItem>? = null

    @Volatile
    private var thisMonthSummary: HistorySummary? = null

    @Volatile
    private var lastMonthSummary: HistorySummary? = null

    @Volatile
    private var allSummary: HistorySummary? = null

    /** The rows of the list for the [filter]. */
    fun items(filter: HistoryFilter): List<HistoryItem> = when (filter) {
        HistoryFilter.ALL -> allItems ?: items(lines, filter, today).also { allItems = it }
        HistoryFilter.USED -> usedItems ?: items(lines, filter, today).also { usedItems = it }
        HistoryFilter.THROWN_AWAY -> thrownAwayItems ?: items(lines, filter, today).also { thrownAwayItems = it }
    }

    fun summary(period: HistoryPeriod): HistorySummary = when (period) {
        HistoryPeriod.THIS_MONTH -> thisMonthSummary ?: summary(lines, period, today).also { thisMonthSummary = it }
        HistoryPeriod.LAST_MONTH -> lastMonthSummary ?: summary(lines, period, today).also { lastMonthSummary = it }
        HistoryPeriod.ALL -> allSummary ?: summary(lines, period, today).also { allSummary = it }
    }

    /** Precomputes all filter lists and period summaries off the main thread so History opens with zero UI-thread work. */
    fun warmUp() {
        for (filter in HistoryFilter.entries) items(filter)
        for (period in HistoryPeriod.entries) summary(period)
    }

    /**
     * Fast incremental update when [newEntries] were appended to the end of `inventory.history` with non-decreasing
     * dates on or after the newest existing line, and no product metadata changed. Returns null if a full rebuild is
     * required.
     */
    fun appendEntries(newEntries: List<HistoryEntry>, inventory: Inventory, today: CalendarDate): HistoryContent? {
        if (newEntries.isEmpty()) return if (today == this.today) this else HistoryContent(lines, today)
        var floor = lines.firstOrNull()?.date
        for (i in newEntries.indices) {
            val date = newEntries[i].date
            if (floor != null && date < floor) return null
            floor = date
        }
        val next = ArrayList<HistoryLine>(lines.size + newEntries.size)
        for (i in newEntries.lastIndex downTo 0) {
            val entry = newEntries[i]
            val product = inventory.product(entry.productId) ?: continue
            next.add(
                HistoryLine(
                    changeId = entry.changeId,
                    batchId = entry.batchId,
                    productId = product.id,
                    name = product.name,
                    category = product.category,
                    unit = product.unit,
                    quantity = entry.quantity,
                    outcome = entry.outcome,
                    date = entry.date,
                ),
            )
        }
        next.addAll(lines)
        return HistoryContent(next, today)
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is HistoryContent && today == other.today && lines == other.lines)

    override fun hashCode(): Int = 31 * lines.hashCode() + today.hashCode()

    companion object {
        /** The largest number of products in the list of the products that were thrown away most often. */
        const val MOST_THROWN_AWAY = 3

        private val UNITS = MeasureUnit.entries
        private val NO_UNIT_SLOT = UNITS.size
        private val UNIT_SLOTS = UNITS.size + 1

        private class IndexedLine(val index: Int, val line: HistoryLine)

        private val indexedLineOrder = Comparator<IndexedLine> { a, b ->
            val cmp = b.line.date.compareTo(a.line.date)
            if (cmp != 0) cmp else b.index.compareTo(a.index)
        }

        private class ThrownAcc(
            val productId: String,
            var name: String,
            var category: Category,
            var newestDate: CalendarDate,
            val batches: HashSet<String>,
        )

        private val thrownAccOrder = Comparator<ThrownAcc> { a, b ->
            val countCmp = b.batches.size.compareTo(a.batches.size)
            if (countCmp != 0) return@Comparator countCmp
            val dateCmp = b.newestDate.compareTo(a.newestDate)
            if (dateCmp != 0) return@Comparator dateCmp
            val nameCmp = String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name)
            if (nameCmp != 0) return@Comparator nameCmp
            a.productId.compareTo(b.productId)
        }

        fun of(inventory: Inventory, today: CalendarDate): HistoryContent = HistoryContent(lines(inventory), today)

        /** The entries of the history with their products, the newest first. An entry with no product is not shown. */
        fun lines(inventory: Inventory): List<HistoryLine> {
            val history = inventory.history
            val size = history.size
            if (size == 0) return emptyList()

            val products = HashMap<String, Product>(inventory.products.size * 4 / 3 + 1)
            for (i in inventory.products.indices) {
                val p = inventory.products[i]
                products[p.id] = p
            }

            // Check if the replay history is already in non-decreasing date order (the common case).
            var monotonic = true
            var prevDate = history[0].date
            for (i in 1 until size) {
                val d = history[i].date
                if (d < prevDate) {
                    monotonic = false
                    break
                }
                prevDate = d
            }

            if (monotonic) {
                val result = ArrayList<HistoryLine>(size)
                for (i in size - 1 downTo 0) {
                    val entry = history[i]
                    val product = products[entry.productId] ?: continue
                    result.add(
                        HistoryLine(
                            changeId = entry.changeId,
                            batchId = entry.batchId,
                            productId = product.id,
                            name = product.name,
                            category = product.category,
                            unit = product.unit,
                            quantity = entry.quantity,
                            outcome = entry.outcome,
                            date = entry.date,
                        ),
                    )
                }
                return result
            }

            val indexed = ArrayList<IndexedLine>(size)
            for (i in 0 until size) {
                val entry = history[i]
                val product = products[entry.productId] ?: continue
                indexed.add(
                    IndexedLine(
                        i,
                        HistoryLine(
                            changeId = entry.changeId,
                            batchId = entry.batchId,
                            productId = product.id,
                            name = product.name,
                            category = product.category,
                            unit = product.unit,
                            quantity = entry.quantity,
                            outcome = entry.outcome,
                            date = entry.date,
                        ),
                    ),
                )
            }
            indexed.sortWith(indexedLineOrder)
            val result = ArrayList<HistoryLine>(indexed.size)
            for (i in indexed.indices) result.add(indexed[i].line)
            return result
        }

        /** The rows of the list: for each day with an entry for the [filter], its header and then its entries. */
        fun items(lines: List<HistoryLine>, filter: HistoryFilter, today: CalendarDate): List<HistoryItem> {
            if (lines.isEmpty()) return emptyList()
            val yesterday = today.plusDays(-1)
            val rows = ArrayList<HistoryItem>(lines.size + minOf(lines.size, 64))
            var day: CalendarDate? = null
            var currentName = DayName.DATE
            for (i in lines.indices) {
                val line = lines[i]
                if (!filter.accepts(line.outcome)) continue
                val date = line.date
                if (date != day) {
                    currentName = when {
                        date == today -> DayName.TODAY
                        date == yesterday -> DayName.YESTERDAY
                        else -> DayName.DATE
                    }
                    rows.add(HistoryItem.Day(date, currentName))
                    day = date
                }
                rows.add(HistoryItem.Entry(line, currentName))
            }
            return rows
        }

        /** "Today" and "Yesterday" for these two dates. A date after today, for example after a change of the clock, is a date. */
        fun dayName(date: CalendarDate, today: CalendarDate): DayName = when (today.daysUntil(date)) {
            0 -> DayName.TODAY
            -1 -> DayName.YESTERDAY
            else -> DayName.DATE
        }

        fun summary(lines: List<HistoryLine>, period: HistoryPeriod, today: CalendarDate): HistorySummary {
            val targetYear: Int
            val targetMonth: Int
            when (period) {
                HistoryPeriod.THIS_MONTH -> {
                    targetYear = today.year
                    targetMonth = today.month
                }
                HistoryPeriod.LAST_MONTH -> {
                    targetYear = if (today.month == 1) today.year - 1 else today.year
                    targetMonth = if (today.month == 1) 12 else today.month - 1
                }
                HistoryPeriod.ALL -> {
                    targetYear = -1
                    targetMonth = -1
                }
            }

            val usedBatches = HashSet<String>()
            val thrownBatches = HashSet<String>()
            val usedQty = LongArray(UNIT_SLOTS)
            val thrownQty = LongArray(UNIT_SLOTS)
            var usedMask = 0
            var thrownMask = 0
            val thrownProducts = HashMap<String, ThrownAcc>()

            for (i in lines.indices) {
                val line = lines[i]
                if (targetYear >= 0 && (line.date.year != targetYear || line.date.month != targetMonth)) continue
                val slot = line.unit?.ordinal ?: NO_UNIT_SLOT
                if (line.outcome == Outcome.USED) {
                    usedBatches.add(line.batchId)
                    usedQty[slot] += line.quantity
                    usedMask = usedMask or (1 shl slot)
                } else {
                    thrownBatches.add(line.batchId)
                    thrownQty[slot] += line.quantity
                    thrownMask = thrownMask or (1 shl slot)
                    val acc = thrownProducts[line.productId]
                    if (acc == null) {
                        val set = HashSet<String>(4).apply { add(line.batchId) }
                        thrownProducts[line.productId] = ThrownAcc(line.productId, line.name, line.category, line.date, set)
                    } else {
                        acc.batches.add(line.batchId)
                        if (line.date > acc.newestDate) {
                            acc.newestDate = line.date
                            acc.name = line.name
                            acc.category = line.category
                        }
                    }
                }
            }

            val most = topThrownAway(thrownProducts, MOST_THROWN_AWAY)
            return HistorySummary(
                used = OutcomeTotal(usedBatches.size, buildTotals(usedQty, usedMask)),
                thrownAway = OutcomeTotal(thrownBatches.size, buildTotals(thrownQty, thrownMask)),
                mostThrownAway = most,
            )
        }

        /** The batches and the quantities of the entries with the [outcome]. */
        fun total(lines: List<HistoryLine>, outcome: Outcome): OutcomeTotal {
            val batches = HashSet<String>()
            val qty = LongArray(UNIT_SLOTS)
            var mask = 0
            for (i in lines.indices) {
                val line = lines[i]
                if (line.outcome != outcome) continue
                batches.add(line.batchId)
                val slot = line.unit?.ordinal ?: NO_UNIT_SLOT
                qty[slot] += line.quantity
                mask = mask or (1 shl slot)
            }
            return OutcomeTotal(batches.size, buildTotals(qty, mask))
        }

        /** One sum for each unit, in the order of [MeasureUnit]. The sum of the products with no unit is last. */
        fun totals(lines: List<HistoryLine>): List<QuantityTotal> {
            val qty = LongArray(UNIT_SLOTS)
            var mask = 0
            for (i in lines.indices) {
                val line = lines[i]
                val slot = line.unit?.ordinal ?: NO_UNIT_SLOT
                qty[slot] += line.quantity
                mask = mask or (1 shl slot)
            }
            return buildTotals(qty, mask)
        }

        /**
         * The products with the most batches that were thrown away, not more than [limit]. With the same number, the
         * product that was thrown away last comes first, and then the name decides.
         */
        fun mostThrownAway(lines: List<HistoryLine>, limit: Int): List<ThrownAwayProduct> {
            if (limit <= 0 || lines.isEmpty()) return emptyList()
            val thrownProducts = HashMap<String, ThrownAcc>()
            for (i in lines.indices) {
                val line = lines[i]
                if (line.outcome != Outcome.THROWN_AWAY) continue
                val acc = thrownProducts[line.productId]
                if (acc == null) {
                    val set = HashSet<String>(4).apply { add(line.batchId) }
                    thrownProducts[line.productId] = ThrownAcc(line.productId, line.name, line.category, line.date, set)
                } else {
                    acc.batches.add(line.batchId)
                    if (line.date > acc.newestDate) {
                        acc.newestDate = line.date
                        acc.name = line.name
                        acc.category = line.category
                    }
                }
            }
            return topThrownAway(thrownProducts, limit)
        }

        private fun buildTotals(qty: LongArray, mask: Int): List<QuantityTotal> {
            if (mask == 0) return emptyList()
            val result = ArrayList<QuantityTotal>(Integer.bitCount(mask))
            for (slot in 0 until UNIT_SLOTS) {
                if ((mask and (1 shl slot)) != 0) {
                    val unit = if (slot == NO_UNIT_SLOT) null else UNITS[slot]
                    result.add(QuantityTotal(unit, qty[slot]))
                }
            }
            return result
        }

        private fun topThrownAway(thrownProducts: Map<String, ThrownAcc>, limit: Int): List<ThrownAwayProduct> {
            if (thrownProducts.isEmpty() || limit <= 0) return emptyList()
            val list = ArrayList<ThrownAcc>(thrownProducts.values)
            if (list.size > 1) list.sortWith(thrownAccOrder)
            val count = minOf(limit, list.size)
            val result = ArrayList<ThrownAwayProduct>(count)
            for (i in 0 until count) {
                val acc = list[i]
                result.add(ThrownAwayProduct(acc.productId, acc.name, acc.category, acc.batches.size))
            }
            return result
        }
    }
}
