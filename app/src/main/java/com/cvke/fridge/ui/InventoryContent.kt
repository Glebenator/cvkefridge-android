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
import com.cvke.fridge.reminder.ReminderRules
import kotlinx.serialization.Serializable

/** The data for one Home agenda card. Only the calendar agenda shows the storage area. */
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

/**
 * One expired or expiring batch on Home.
 *
 * @property quantity A whole number of thousandths.
 * @property goodUntil The good-until date of the batch and its source (rule 5.2 of the shared specification).
 */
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
) : AgendaBatch

/**
 * One active batch placed on a day of the Home expiry calendar.
 *
 * @property quantity A whole number of thousandths.
 * @property areaName The name of the storage area of the batch.
 * @property goodUntil The good-until date of the batch and its source (rule 5.2 of the shared specification).
 */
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

/** A storage area, with the number of foods in it. The number is 0 for a storage area with no food. */
data class AreaSummary(val id: String, val name: String, val foodCount: Int, val kind: StorageKind)

data class RowBatch(val batch: Batch, val goodUntil: GoodUntil?, val daysLeft: Int?) {
    val freshness = Freshness.of(daysLeft)
}

data class FoodRow(
    val productId: String,
    val name: String,
    val category: Category,
    val unit: MeasureUnit?,
    val areaId: String,
    val areaName: String,
    val batches: List<RowBatch>,
    val note: String?,
) {
    val key = "$productId/$areaId"
    val batchIds = batches.map { it.batch.id }
    val quantity = batches.sumOf { it.batch.quantity }
    val firstQuantity = batches.first().batch.quantity
    val dateAdded = batches.maxOf { it.batch.dateAdded }
    val goodUntil = batches.first().goodUntil
    val daysLeft = batches.first().daysLeft
    val freshness = batches.first().freshness
    val batchFreshness = batches.mapTo(HashSet()) { it.freshness }
    val dateCount = batches.mapNotNull { it.goodUntil?.date }.distinct().size
    val openedDateCounted = batches.any {
        when (it.goodUntil?.source) {
            GoodUntilSource.OPENED, GoodUntilSource.FROZEN, GoodUntilSource.THAWED -> true
            else -> false
        }
    }

    fun matching(filter: FoodFilter): FoodRow? {
        val wanted = filter.freshness
        val lead = filter.reminderLeadDays
        if (lead == null && (wanted.isEmpty() || wanted.containsAll(batchFreshness))) return this
        val matching = batches.filter {
            (wanted.isEmpty() || it.freshness in wanted) && (lead == null || ReminderRules.includes(it.daysLeft, lead))
        }
        return if (matching.isEmpty()) null else copy(batches = matching)
    }
}

/**
 * The filters of My Fridge.
 *
 * @property areaId The storage area, or null for all.
 * @property category The category, or null for all.
 * @property freshness The freshness values to show. A food is shown when one of its batches has one of them. The
 *   empty set shows all food.
 * @property query The search text.
 */
@Serializable
data class FoodFilter(
    val areaId: String? = null,
    val category: Category? = null,
    val freshness: Set<Freshness> = emptySet(),
    val query: String = "",
    val reminderLeadDays: Int? = null,
)

/** A category in the menu of the categories, with the number of foods that its menu item shows. */
data class CategoryCount(val category: Category, val foodCount: Int)

/**
 * What My Fridge shows for a [FoodFilter]. Each count is the number of rows that the list has when the person selects
 * that value and does not change the other filters.
 *
 * @property areaId The storage area of the filter, or null for all. It is also null when the storage area of the
 *   filter is not there.
 * @property category The category of the filter, or null for all. It is also null when the category of the filter has
 *   no food in the storage area.
 * @property areaFoodCount The number of foods in the storage area, with no other filter.
 * @property categories The categories that the menu shows, in the order of [Category]: each category with a count
 *   above 0, and the category of the filter.
 * @property allCategoriesCount The count for "All categories".
 * @property expiringCount The count for "Expiring".
 * @property expiredCount The count for "Expired".
 * @property rows The rows that agree with all filters, in the order of [InventoryContent.foods].
 */
data class FilteredFoods(
    val areaId: String?,
    val category: Category?,
    val areaFoodCount: Int,
    val categories: List<CategoryCount>,
    val allCategoriesCount: Int,
    val expiringCount: Int,
    val expiredCount: Int,
    val undatedCount: Int,
    val rows: List<FoodRow>,
)

/**
 * The sort orders of My Fridge. They are the sort orders of FridgeFriend.
 *
 * @property ascendingFirst The direction that the order starts with.
 */
enum class SortKey(val ascendingFirst: Boolean) {
    NAME(true),
    EXPIRY(true),
    DATE_ADDED(false),
    QUANTITY(false),
    CATEGORY(true),
}

/**
 * What the two screens show, calculated from the inventory and the date of today. The days left, the freshness, and the
 * use-first order come from the good-until date of each batch (rule 5.2 of the shared specification).
 *
 * @property attention The first expired and expiring batches, in the use-first order.
 * @property expiredCount The number of all expired batches.
 * @property expiringCount The number of all expiring batches.
 * @property areas All storage areas: Fridge, Freezer, and then the others by name.
 * @property foods One row for each food in each storage area, in the order of [areas] and then by name.
 * @property foodCount The number of products with an active batch.
 * @property scheduled Active batches by good-until date, ordered by name and then batch ID within each day.
 * @property sample True when a change in the log comes from the sample of the debug build.
 */
data class InventoryContent(
    val attention: List<AttentionBatch>,
    val expiredCount: Int,
    val expiringCount: Int,
    val areas: List<AreaSummary>,
    val foods: List<FoodRow>,
    val foodCount: Int,
    val sample: Boolean,
    val scheduled: Map<CalendarDate, List<CalendarBatch>> = emptyMap(),
) {
    val undatedCount = foods.sumOf { row -> row.batches.count { it.goodUntil == null } }

    /**
     * The rows and the counts for [filter]. The search text is compared with the name, the category, the unit, the
     * name of the storage area, and the note. Case has no effect.
     */
    fun filtered(filter: FoodFilter, categoryLabels: Map<Category, String> = emptyMap()): FilteredFoods {
        val area = areas.firstOrNull { it.id == filter.areaId }
        val inArea = if (area == null) foods else foods.filter { it.areaId == area.id }
        val category = filter.category?.takeIf { wanted -> inArea.any { it.category == wanted } }
        val text = filter.query.trim()
        val found = inArea.filter { row ->
            text.isEmpty() || listOfNotNull(row.name, row.category.key, categoryLabels[row.category], row.unit?.key, row.areaName, row.note)
                .any { it.contains(text, ignoreCase = true) }
        }
        // The counts of one filter are for the rows that agree with the search text and with the other filter.
        val withFreshness = found.mapNotNull { it.matching(filter) }
        val withCategory = found.filter { category == null || it.category == category }
        return FilteredFoods(
            areaId = area?.id,
            category = category,
            areaFoodCount = inArea.size,
            // A category with a count of 0 gives an empty list, so the menu does not have it. The selected category stays.
            categories = Category.entries
                .map { entry -> CategoryCount(entry, withFreshness.count { it.category == entry }) }
                .filter { it.foodCount > 0 || it.category == category },
            allCategoriesCount = withFreshness.size,
            expiringCount = withCategory.count { Freshness.EXPIRING in it.batchFreshness },
            expiredCount = withCategory.count { Freshness.EXPIRED in it.batchFreshness },
            undatedCount = withCategory.count { Freshness.NO_EXPIRY_DATE in it.batchFreshness },
            rows = withFreshness.filter { category == null || it.category == category },
        )
    }

    companion object {
        /** The largest number of batches that Home shows. */
        const val ATTENTION_COUNT = 5

        /** The content for [today]. [foods] gives the opened days for the good-until date. */
        fun of(inventory: Inventory, today: CalendarDate, foods: FoodTable, sample: Boolean = false): InventoryContent {
            val products = inventory.products.associateBy { it.id }
            val dates = inventory.goodUntilDates(foods)
            val areas = inventory.storageAreas.sortedWith(areaOrder)
            val areaNames = areas.associate { it.id to it.name }
            // A batch is on a screen only with its product and its storage area.
            val active = inventory.activeBatches.filter { it.productId in products && it.storageAreaId in areaNames }

            // Grouping this list keeps the use-first order within each food row.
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
                attention = attention.take(ATTENTION_COUNT).map {
                    AttentionBatch(it.id, it.productId, it.name, it.category, it.quantity, it.unit, it.goodUntil, it.daysLeft, it.freshness, it.dateType)
                },
                expiredCount = attention.count { it.freshness == Freshness.EXPIRED },
                expiringCount = attention.count { it.freshness == Freshness.EXPIRING },
                areas = areas.map { area -> AreaSummary(area.id, area.name, rows.count { it.areaId == area.id }, area.kind) },
                foods = rows,
                foodCount = active.map { it.productId }.distinct().size,
                sample = sample,
                scheduled = dated.groupBy { it.goodUntil.date }.mapValues { (_, day) -> day.sortedWith(calendarBatchOrder) },
            )
        }

        /**
         * The rows in a sort order. Rows that are equal keep their order. [SortKey.EXPIRY] uses the good-until date.
         * A row with no good-until date is last in both directions of [SortKey.EXPIRY].
         */
        fun sort(foods: List<FoodRow>, key: SortKey, ascending: Boolean): List<FoodRow> {
            fun <T : Comparable<T>> direction(order: Comparator<T> = naturalOrder()): Comparator<T> =
                if (ascending) order else order.reversed()
            val order: Comparator<FoodRow> = when (key) {
                SortKey.NAME -> compareBy(direction(String.CASE_INSENSITIVE_ORDER)) { it.name }
                SortKey.CATEGORY -> compareBy(direction<String>()) { it.category.key }
                SortKey.QUANTITY -> compareBy(direction<Long>()) { it.quantity }
                SortKey.DATE_ADDED -> compareBy(direction<CalendarDate>()) { it.dateAdded }
                SortKey.EXPIRY -> compareBy(nullsLast(direction<CalendarDate>())) { it.goodUntil?.date }
            }
            return foods.sortedWith(order)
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
