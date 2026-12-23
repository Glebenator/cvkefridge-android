// Prepare inventory lists and totals for Home and My Fridge.
package com.cvke.fridge.ui

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.GoodUntil
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.core.UseFirst
import java.util.EnumSet

internal interface AgendaBatch {
    val id: String
    val productId: String
    val name: String
    val category: Category
    val quantity: Long
    val unit: MeasureUnit?
    val goodUntil: GoodUntil
    val daysLeft: Int
    val freshness: Freshness
    val dateType: DateType?
    val areaName: String? get() = null
}

data class AttentionBatch(
    override val id: String,
    override val productId: String,
    override val name: String,
    override val category: Category,
    override val quantity: Long,
    override val unit: MeasureUnit?,
    override val goodUntil: GoodUntil,
    override val daysLeft: Int,
    override val freshness: Freshness,
    override val dateType: DateType? = null,
    override val areaName: String? = null,
) : AgendaBatch

data class CalendarBatch(
    override val id: String,
    override val productId: String,
    override val name: String,
    override val category: Category,
    override val quantity: Long,
    override val unit: MeasureUnit?,
    override val areaName: String,
    override val goodUntil: GoodUntil,
    override val daysLeft: Int,
    override val freshness: Freshness,
    override val dateType: DateType? = null,
) : AgendaBatch

data class AreaSummary(val id: String, val name: String, val foodCount: Int, val kind: StorageKind)

data class RowBatch(val batch: Batch, val goodUntil: GoodUntil?, val daysLeft: Int?) {
    val freshness = Freshness.of(daysLeft)
    val estimated get() = goodUntil?.source?.isEstimate == true
}

@ConsistentCopyVisibility
data class FoodRow private constructor(
    val productId: String,
    val name: String,
    val category: Category,
    val unit: MeasureUnit?,
    val areaId: String,
    val areaName: String,
    val batches: List<RowBatch>,
    val note: String?,
    val key: String,
    private val totals: BatchTotals,
) {
    constructor(
        productId: String,
        name: String,
        category: Category,
        unit: MeasureUnit?,
        areaId: String,
        areaName: String,
        batches: List<RowBatch>,
        note: String?,
    ) : this(productId, name, category, unit, areaId, areaName, batches, note, "$productId/$areaId", totalsInUseOrder(batches) {})

    internal fun withBatches(matches: List<RowBatch>, checkActive: () -> Unit): FoodRow =
        copy(batches = matches, totals = totalsInUseOrder(matches, checkActive))

    val batchIds get() = totals.ids
    val quantity get() = totals.quantity
    val firstQuantity get() = batches.first().batch.quantity
    val dateAdded get() = totals.dateAdded
    val goodUntil get() = batches.first().goodUntil
    val daysLeft = batches.first().daysLeft
    val freshness get() = batches.first().freshness
    val batchFreshness get() = totals.freshness
    internal val hasEstimate get() = totals.hasEstimate
    val dateCount get() = totals.dateCount
    val undatedCount get() = totals.undatedCount
    val openedDateCounted get() = totals.openedDateCounted
}

private data class BatchTotals(
    val ids: List<String>,
    val quantity: Long,
    val dateAdded: CalendarDate,
    val freshness: Set<Freshness>,
    val dateCount: Int,
    val undatedCount: Int,
    val openedDateCounted: Boolean,
    val hasEstimate: Boolean,
)

private fun totalsInUseOrder(batches: List<RowBatch>, checkActive: () -> Unit): BatchTotals {
    val ids = ArrayList<String>(batches.size)
    val freshness = EnumSet.noneOf(Freshness::class.java)
    var quantity = 0L
    var added = batches.first().batch.dateAdded
    var previous: CalendarDate? = null
    var dateCount = 0
    var undatedCount = 0
    var opened = false
    var estimated = false
    for (i in batches.indices) {
        if (i > 0 && i % 64 == 0) checkActive()
        val row = batches[i]
        val batch = row.batch
        ids.add(batch.id)
        quantity += batch.quantity
        if (dateOrder.compare(added, batch.dateAdded) < 0) added = batch.dateAdded
        freshness.add(row.freshness)
        if (row.estimated) estimated = true
        val date = row.goodUntil?.date
        if (date == null) undatedCount++ else if (date != previous) dateCount++
        previous = date
        when (row.goodUntil?.source) {
            GoodUntilSource.OPENED, GoodUntilSource.FROZEN, GoodUntilSource.THAWED -> opened = true
            else -> Unit
        }
    }
    return BatchTotals(ids, quantity, added, freshness, dateCount, undatedCount, opened, estimated)
}

private val dateOrder = Comparator<CalendarDate> { a, b ->
    when {
        a.year != b.year -> a.year.compareTo(b.year)
        a.month != b.month -> a.month.compareTo(b.month)
        else -> a.day.compareTo(b.day)
    }
}

enum class SortKey(val ascendingFirst: Boolean) {
    NAME(true),
    EXPIRY(true),
    DATE_ADDED(false),
    QUANTITY(false),
    CATEGORY(true),
}

data class HomeCounts(val expired: Int, val expiring: Int, val due: Int, val undated: Int) {
    companion object {
        fun of(foods: List<FoodRow>): HomeCounts {
            val past = HashSet<String>()
            val soon = HashSet<String>()
            val missing = HashSet<String>()
            for (food in foods) {
                val statuses = food.batchFreshness
                if (Freshness.EXPIRED in statuses) past.add(food.productId)
                if (Freshness.EXPIRING in statuses) soon.add(food.productId)
                if (Freshness.NO_EXPIRY_DATE in statuses) missing.add(food.productId)
            }
            val expired = past.size
            past.addAll(soon)
            return HomeCounts(expired, soon.size, past.size, missing.size)
        }
    }
}

data class InventoryContent(
    val attention: List<AttentionBatch>,
    val expiredCount: Int,
    val expiringCount: Int,
    val areas: List<AreaSummary>,
    val foods: List<FoodRow>,
    val foodCount: Int,
    val sample: Boolean,
    val scheduled: Map<CalendarDate, List<CalendarBatch>> = emptyMap(),
    val nextDate: CalendarBatch? = null,
) {
    val home = HomeCounts.of(foods)

    fun filtered(filter: FoodFilter, categoryLabels: Map<Category, String> = emptyMap()): FilteredFoods =
        FoodSelection(this, filter).search(filter.query, categoryLabels)

    companion object {
        const val ATTENTION_COUNT = 5

        fun of(inventory: Inventory, today: CalendarDate, foods: FoodTable, sample: Boolean = false): InventoryContent {
            val products = inventory.products.associateBy { it.id }
            val dates = inventory.goodUntilDates(foods)
            val areas = inventory.storageAreas.sortedWith(areaOrder)
            val areaNames = areas.associate { it.id to it.name }
            val active = inventory.activeBatches.filter { it.productId in products && it.storageAreaId in areaNames }

            val useFirst = UseFirst.order(active, dates::of)
            val dated = useFirst.mapNotNull { batch ->
                val goodUntil = dates.of(batch) ?: return@mapNotNull null
                val product = products.getValue(batch.productId)
                val daysLeft = today.daysUntil(goodUntil.date)
                CalendarBatch(
                    batch.id, product.id, product.name, product.category, batch.quantity, product.unit,
                    areaNames.getValue(batch.storageAreaId), goodUntil, daysLeft, Freshness.of(daysLeft), batch.dateType,
                )
            }
            val attention = dated.filter { it.freshness == Freshness.EXPIRED || it.freshness == Freshness.EXPIRING }

            val areaIndex = areas.withIndex().associate { (index, area) -> area.id to index }
            val rows = useFirst.groupBy { it.productId to it.storageAreaId }.map { (key, batches) ->
                val product = products.getValue(key.first)
                FoodRow(
                    productId = product.id,
                    name = product.name,
                    category = product.category,
                    unit = product.unit,
                    areaId = key.second,
                    areaName = areaNames.getValue(key.second),
                    batches = batches.map { batch ->
                        val date = dates.of(batch)
                        RowBatch(batch, date, Freshness.daysLeft(today, date?.date))
                    },
                    note = product.note,
                )
            }.sortedWith(
                compareBy<FoodRow> { areaIndex.getValue(it.areaId) }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.key },
            )

            return InventoryContent(
                nextDate = if (attention.isEmpty()) dated.firstOrNull() else null,
                attention = attention.asSequence().distinctBy { it.productId }.take(ATTENTION_COUNT).map {
                    AttentionBatch(it.id, it.productId, it.name, it.category, it.quantity, it.unit, it.goodUntil, it.daysLeft, it.freshness, it.dateType, it.areaName)
                }.toList(),
                expiredCount = attention.count { it.freshness == Freshness.EXPIRED },
                expiringCount = attention.count { it.freshness == Freshness.EXPIRING },
                areas = areas.map { area -> AreaSummary(area.id, area.name, rows.count { it.areaId == area.id }, area.kind) },
                foods = rows,
                foodCount = active.map { it.productId }.distinct().size,
                sample = sample,
                scheduled = dated.groupBy { it.goodUntil.date }.mapValues { (_, day) -> day.sortedWith(calendarBatchOrder) },
            )
        }

        fun sort(foods: List<FoodRow>, key: SortKey, ascending: Boolean): List<FoodRow> = foods.sortedWith(order(key, ascending))

        internal fun order(key: SortKey, ascending: Boolean): Comparator<FoodRow> {
            fun <T : Comparable<T>> direction(order: Comparator<T> = naturalOrder()): Comparator<T> =
                if (ascending) order else order.reversed()
            return when (key) {
                SortKey.NAME -> compareBy(direction(String.CASE_INSENSITIVE_ORDER)) { it.name }
                SortKey.CATEGORY -> compareBy(direction<String>()) { it.category.key }
                SortKey.QUANTITY -> compareBy(direction<Long>()) { it.quantity }
                SortKey.DATE_ADDED -> compareBy(direction(dateOrder)) { it.dateAdded }
                SortKey.EXPIRY -> compareBy(nullsLast(direction<Int>())) { it.daysLeft }
            }
        }

        private val calendarBatchOrder = compareBy<CalendarBatch, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id }

        private val areaOrder: Comparator<StorageArea> = compareBy<StorageArea> {
            when (it.id) {
                StorageArea.fridge.id -> 0
                StorageArea.freezer.id -> 1
                else -> 2
            }
        }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id }
    }
}
