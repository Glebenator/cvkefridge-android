package com.cvke.fridge.ui

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.GoodUntil
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.UseFirst
import java.util.EnumSet

/**
 * One expired or expiring batch on Home.
 *
 * @property quantity A whole number of thousandths.
 * @property goodUntil The good-until date of the batch and its source (rule 5.2 of the shared specification).
 */
data class AttentionBatch(
    val id: String,
    val productId: String,
    val name: String,
    val category: Category,
    val quantity: Long,
    val unit: MeasureUnit?,
    val goodUntil: GoodUntil,
    val daysLeft: Int,
    val freshness: Freshness,
)

/**
 * One active batch placed on a day of the Home expiry calendar.
 *
 * @property quantity A whole number of thousandths.
 * @property areaName The name of the storage area of the batch.
 * @property goodUntil The good-until date of the batch and its source (rule 5.2 of the shared specification).
 */
data class CalendarBatch(
    val id: String,
    val productId: String,
    val name: String,
    val category: Category,
    val quantity: Long,
    val unit: MeasureUnit?,
    val areaName: String,
    val goodUntil: GoodUntil,
    val daysLeft: Int,
    val freshness: Freshness,
)

/** A storage area, with the number of foods in it. The number is 0 for a storage area with no food. */
data class AreaSummary(val id: String, val name: String, val foodCount: Int)

/**
 * One food in one storage area: all active batches of a product there.
 *
 * @property batchIds The batches, in the use-first order.
 * @property quantity The sum of the batches, in thousandths.
 * @property firstQuantity The quantity of the batch to use first, in thousandths.
 * @property dateAdded The date added of the newest batch.
 * @property goodUntil The good-until date of the batch to use first and its source, or null.
 * @property freshness The freshness of the batch to use first.
 * @property batchFreshness The freshness of each batch. A food can have an expired batch and an expiring batch.
 * @property dateCount The number of different good-until dates of the batches.
 * @property openedDateCounted True when one of these dates comes from an opened date, a frozen date, or a thawed date. The dates are then not all
 *   expiry dates, and the card does not call them expiry dates.
 */
data class FoodRow(
    val key: String,
    val productId: String,
    val batchIds: List<String>,
    val name: String,
    val category: Category,
    val quantity: Long,
    val firstQuantity: Long,
    val unit: MeasureUnit?,
    val areaId: String,
    val areaName: String,
    val dateAdded: CalendarDate,
    val goodUntil: GoodUntil?,
    val daysLeft: Int?,
    val freshness: Freshness,
    val batchFreshness: Set<Freshness>,
    val dateCount: Int,
    val openedDateCounted: Boolean = false,
    val note: String? = null,
) {
    /** Bitmask of [batchFreshness] for O(1) filter matching without iterator allocations. */
    internal val freshnessMask: Int = run {
        var mask = 0
        for (f in batchFreshness) mask = mask or (1 shl f.ordinal)
        mask
    }

    /** Pre-lowercased concatenated searchable fields for fast intrinsic substring matching on ASCII inputs. */
    internal val searchText: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val sb = StringBuilder(name.length + areaName.length + (note?.length ?: 0) + 24)
        sb.append(name.lowercase())
        sb.append('\u0000')
        sb.append(category.key)
        if (unit != null) {
            sb.append('\u0000')
            sb.append(unit.key)
        }
        sb.append('\u0000')
        sb.append(areaName.lowercase())
        if (note != null) {
            sb.append('\u0000')
            sb.append(note.lowercase())
        }
        sb.toString()
    }

    internal val isAsciiSearchable: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        isAsciiText(name) && isAsciiText(areaName) && (note == null || isAsciiText(note))
    }
}

private fun isAsciiText(text: String): Boolean {
    for (i in 0 until text.length) {
        if (text[i].code > 127) return false
    }
    return true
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
data class FoodFilter(
    val areaId: String? = null,
    val category: Category? = null,
    val freshness: Set<Freshness> = emptySet(),
    val query: String = "",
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
    /** Contiguous slice of [foods] per storage area, computed lazily once. */
    private val foodsByArea: Map<String, List<FoodRow>> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (foods.isEmpty()) {
            emptyMap()
        } else {
            val map = HashMap<String, List<FoodRow>>(areas.size * 2)
            var start = 0
            var currentId = foods[0].areaId
            for (i in 1 until foods.size) {
                val id = foods[i].areaId
                if (id != currentId) {
                    map[currentId] = foods.subList(start, i)
                    start = i
                    currentId = id
                }
            }
            map[currentId] = foods.subList(start, foods.size)
            map
        }
    }

    /**
     * The rows and the counts for [filter]. The search text is compared with the name, the category, the unit, the
     * name of the storage area, and the note. Case has no effect.
     */
    fun filtered(filter: FoodFilter): FilteredFoods {
        var areaId: String? = null
        val requestedArea = filter.areaId
        if (requestedArea != null) {
            for (i in areas.indices) {
                if (areas[i].id == requestedArea) {
                    areaId = requestedArea
                    break
                }
            }
        }

        val inArea: List<FoodRow> = if (areaId == null) foods else foodsByArea[areaId] ?: emptyList()

        val wantedCategory = filter.category
        var category: Category? = null
        if (wantedCategory != null) {
            for (i in inArea.indices) {
                if (inArea[i].category == wantedCategory) {
                    category = wantedCategory
                    break
                }
            }
        }

        val text = filter.query.trim()
        val hasQuery = text.isNotEmpty()
        val lowerQuery = if (hasQuery) text.lowercase() else ""
        val queryAsciiFast = hasQuery && isAsciiText(text) && lowerQuery.indexOf('\u0000') < 0
        var filterFreshnessMask = 0
        for (f in filter.freshness) filterFreshnessMask = filterFreshnessMask or (1 shl f.ordinal)

        val categoryCounts = IntArray(CATEGORIES.size)
        var allCategoriesCount = 0
        var expiringCount = 0
        var expiredCount = 0
        val rows = ArrayList<FoodRow>(inArea.size)

        for (i in inArea.indices) {
            val row = inArea[i]
            if (hasQuery) {
                val matched = if (queryAsciiFast && row.isAsciiSearchable) {
                    row.searchText.indexOf(lowerQuery) >= 0
                } else {
                    matchesQuery(row, text)
                }
                if (!matched) continue
            }
            val matchesFreshness = filterFreshnessMask == 0 || (row.freshnessMask and filterFreshnessMask) != 0
            val matchesCategory = category == null || row.category == category
            if (matchesFreshness) {
                categoryCounts[row.category.ordinal]++
                allCategoriesCount++
                if (matchesCategory) rows.add(row)
            }
            if (matchesCategory) {
                if ((row.freshnessMask and EXPIRING_BIT) != 0) expiringCount++
                if ((row.freshnessMask and EXPIRED_BIT) != 0) expiredCount++
            }
        }

        val categories = ArrayList<CategoryCount>(CATEGORIES.size)
        for (i in CATEGORIES.indices) {
            val entry = CATEGORIES[i]
            val count = categoryCounts[i]
            if (count > 0 || entry == category) categories.add(CategoryCount(entry, count))
        }

        return FilteredFoods(
            areaId = areaId,
            category = category,
            areaFoodCount = inArea.size,
            categories = categories,
            allCategoriesCount = allCategoriesCount,
            expiringCount = expiringCount,
            expiredCount = expiredCount,
            rows = rows,
        )
    }

    private fun matchesQuery(row: FoodRow, text: String): Boolean {
        if (row.name.contains(text, ignoreCase = true)) return true
        if (row.category.key.contains(text, ignoreCase = true)) return true
        val unitKey = row.unit?.key
        if (unitKey != null && unitKey.contains(text, ignoreCase = true)) return true
        if (row.areaName.contains(text, ignoreCase = true)) return true
        val note = row.note
        return note != null && note.contains(text, ignoreCase = true)
    }

    companion object {
        /** The largest number of batches that Home shows. */
        const val ATTENTION_COUNT = 5

        private val CATEGORIES = Category.entries
        private val EXPIRING_BIT = 1 shl Freshness.EXPIRING.ordinal
        private val EXPIRED_BIT = 1 shl Freshness.EXPIRED.ordinal

        private val NAME_ASC = Comparator<FoodRow> { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name) }
        private val NAME_DESC = Comparator<FoodRow> { a, b -> String.CASE_INSENSITIVE_ORDER.compare(b.name, a.name) }
        private val CATEGORY_ASC = Comparator<FoodRow> { a, b -> a.category.key.compareTo(b.category.key) }
        private val CATEGORY_DESC = Comparator<FoodRow> { a, b -> b.category.key.compareTo(a.category.key) }
        private val QUANTITY_ASC = Comparator<FoodRow> { a, b -> a.quantity.compareTo(b.quantity) }
        private val QUANTITY_DESC = Comparator<FoodRow> { a, b -> b.quantity.compareTo(a.quantity) }
        private val DATE_ADDED_ASC = Comparator<FoodRow> { a, b -> a.dateAdded.compareTo(b.dateAdded) }
        private val DATE_ADDED_DESC = Comparator<FoodRow> { a, b -> b.dateAdded.compareTo(a.dateAdded) }
        private val EXPIRY_ASC = Comparator<FoodRow> { a, b ->
            val first = a.goodUntil?.date
            val second = b.goodUntil?.date
            when {
                first == null && second == null -> 0
                first == null -> 1
                second == null -> -1
                else -> first.compareTo(second)
            }
        }
        private val EXPIRY_DESC = Comparator<FoodRow> { a, b ->
            val first = a.goodUntil?.date
            val second = b.goodUntil?.date
            when {
                first == null && second == null -> 0
                first == null -> 1
                second == null -> -1
                else -> second.compareTo(first)
            }
        }

        private class RowGroup(val product: Product, val areaIndex: Int, val areaId: String, val areaName: String, val batches: ArrayList<Batch>)

        /** The content for [today]. [foods] gives the opened days for the good-until date. */
        fun of(inventory: Inventory, today: CalendarDate, foods: FoodTable, sample: Boolean = false): InventoryContent {
            val products = HashMap<String, Product>(inventory.products.size * 4 / 3 + 1)
            for (i in inventory.products.indices) {
                val p = inventory.products[i]
                products[p.id] = p
            }

            val dates = inventory.goodUntilDates(foods)
            val areas = ArrayList<StorageArea>(inventory.storageAreas).apply { sortWith(areaOrder) }
            val areaIndex = HashMap<String, Int>(areas.size * 2)
            for (i in areas.indices) areaIndex[areas[i].id] = i

            val activeBatches = inventory.activeBatches
            val attentionCandidates = ArrayList<Batch>()
            val groups = HashMap<String, RowGroup>(activeBatches.size * 4 / 3 + 1)
            val scheduledMap = HashMap<CalendarDate, ArrayList<CalendarBatch>>()
            val distinctProducts = HashSet<String>(minOf(activeBatches.size, inventory.products.size) * 4 / 3 + 1)
            var expiredCount = 0
            var expiringCount = 0

            for (i in activeBatches.indices) {
                val batch = activeBatches[i]
                val product = products[batch.productId] ?: continue
                val aIdx = areaIndex[batch.storageAreaId] ?: continue
                distinctProducts.add(batch.productId)

                val goodUntil = dates.of(batch)
                if (goodUntil != null) {
                    val daysLeft = today.daysUntil(goodUntil.date)
                    val freshness = Freshness.of(daysLeft)
                    if (daysLeft < 0) {
                        expiredCount++
                        attentionCandidates.add(batch)
                    } else if (daysLeft <= Freshness.expiringWithinDays) {
                        expiringCount++
                        attentionCandidates.add(batch)
                    }
                    scheduledMap.getOrPut(goodUntil.date) { ArrayList(2) }.add(
                        CalendarBatch(
                            id = batch.id,
                            productId = product.id,
                            name = product.name,
                            category = product.category,
                            quantity = batch.quantity,
                            unit = product.unit,
                            areaName = areas[aIdx].name,
                            goodUntil = goodUntil,
                            daysLeft = daysLeft,
                            freshness = freshness,
                        ),
                    )
                }

                val key = "${batch.productId}/${batch.storageAreaId}"
                val group = groups[key]
                if (group == null) {
                    val list = ArrayList<Batch>(2).apply { add(batch) }
                    groups[key] = RowGroup(product, aIdx, batch.storageAreaId, areas[aIdx].name, list)
                } else {
                    group.batches.add(batch)
                }
            }

            for (dayBatches in scheduledMap.values) {
                if (dayBatches.size > 1) dayBatches.sortWith(calendarBatchOrder)
            }

            val orderedAttention = if (attentionCandidates.isEmpty()) emptyList() else UseFirst.order(attentionCandidates, dates::of)
            val attentionSize = minOf(ATTENTION_COUNT, orderedAttention.size)
            val attention = ArrayList<AttentionBatch>(attentionSize)
            for (i in 0 until attentionSize) {
                val batch = orderedAttention[i]
                val goodUntil = dates.of(batch)!!
                val product = products.getValue(batch.productId)
                val daysLeft = today.daysUntil(goodUntil.date)
                val freshness = Freshness.of(daysLeft)
                attention.add(
                    AttentionBatch(batch.id, product.id, product.name, product.category, batch.quantity, product.unit, goodUntil, daysLeft, freshness),
                )
            }

            val areaCounts = IntArray(areas.size)
            val rowEntries = ArrayList<Pair<Int, FoodRow>>(groups.size)
            for ((_, group) in groups) {
                areaCounts[group.areaIndex]++
                rowEntries.add(
                    group.areaIndex to buildFoodRow(group.product, group.areaId, group.areaName, group.batches, today, dates),
                )
            }

            rowEntries.sortWith(rowEntryOrder)
            val foodRows = ArrayList<FoodRow>(rowEntries.size)
            for (i in rowEntries.indices) foodRows.add(rowEntries[i].second)

            val areaSummaries = ArrayList<AreaSummary>(areas.size)
            for (i in areas.indices) {
                val area = areas[i]
                areaSummaries.add(AreaSummary(area.id, area.name, areaCounts[i]))
            }

            return InventoryContent(
                attention = attention,
                expiredCount = expiredCount,
                expiringCount = expiringCount,
                areas = areaSummaries,
                foods = foodRows,
                foodCount = distinctProducts.size,
                sample = sample,
                scheduled = scheduledMap,
            )
        }

        /**
         * Incrementally updates [previous] when only a single product [productId] (or its batches) changed,
         * storage areas are unchanged, and [today] is the same date. Produces the exact same [InventoryContent] as [of].
         */
        fun updateProduct(
            previous: InventoryContent,
            productId: String,
            inventory: Inventory,
            today: CalendarDate,
            foods: FoodTable,
            sample: Boolean,
        ): InventoryContent {
            val areas = previous.areas
            val areaIndex = HashMap<String, Int>(areas.size * 2)
            val areaCounts = IntArray(areas.size)
            for (i in areas.indices) {
                areaIndex[areas[i].id] = i
                areaCounts[i] = areas[i].foodCount
            }

            val dates = inventory.goodUntilDates(foods)
            val product = inventory.product(productId)
            val productBatchesByArea = HashMap<String, ArrayList<Batch>>(4)
            val attentionCandidates = ArrayList<Batch>()
            val scheduledMap = HashMap<CalendarDate, ArrayList<CalendarBatch>>()
            var expiredCount = 0
            var expiringCount = 0

            val activeBatches = inventory.activeBatches
            for (i in activeBatches.indices) {
                val batch = activeBatches[i]
                val aIdx = areaIndex[batch.storageAreaId] ?: continue
                val batchProduct = inventory.product(batch.productId) ?: continue

                if (batch.productId == productId && product != null) {
                    productBatchesByArea.getOrPut(batch.storageAreaId) { ArrayList(2) }.add(batch)
                }

                val goodUntil = dates.of(batch)
                if (goodUntil != null) {
                    val daysLeft = today.daysUntil(goodUntil.date)
                    val freshness = Freshness.of(daysLeft)
                    if (daysLeft < 0) {
                        expiredCount++
                        attentionCandidates.add(batch)
                    } else if (daysLeft <= Freshness.expiringWithinDays) {
                        expiringCount++
                        attentionCandidates.add(batch)
                    }
                    scheduledMap.getOrPut(goodUntil.date) { ArrayList(2) }.add(
                        CalendarBatch(
                            id = batch.id,
                            productId = batchProduct.id,
                            name = batchProduct.name,
                            category = batchProduct.category,
                            quantity = batch.quantity,
                            unit = batchProduct.unit,
                            areaName = areas[aIdx].name,
                            goodUntil = goodUntil,
                            daysLeft = daysLeft,
                            freshness = freshness,
                        ),
                    )
                }
            }

            for (dayBatches in scheduledMap.values) {
                if (dayBatches.size > 1) dayBatches.sortWith(calendarBatchOrder)
            }

            val orderedAttention = if (attentionCandidates.isEmpty()) emptyList() else UseFirst.order(attentionCandidates, dates::of)
            val attentionSize = minOf(ATTENTION_COUNT, orderedAttention.size)
            val attention = ArrayList<AttentionBatch>(attentionSize)
            for (i in 0 until attentionSize) {
                val batch = orderedAttention[i]
                val goodUntil = dates.of(batch)!!
                val p = inventory.product(batch.productId)!!
                val daysLeft = today.daysUntil(goodUntil.date)
                attention.add(
                    AttentionBatch(batch.id, p.id, p.name, p.category, batch.quantity, p.unit, goodUntil, daysLeft, Freshness.of(daysLeft)),
                )
            }

            // Build only the new FoodRow(s) for productId.
            val newRows = ArrayList<Pair<Int, FoodRow>>(productBatchesByArea.size)
            if (product != null) {
                for ((areaId, batches) in productBatchesByArea) {
                    val aIdx = areaIndex.getValue(areaId)
                    areaCounts[aIdx]++
                    newRows.add(aIdx to buildFoodRow(product, areaId, areas[aIdx].name, batches, today, dates))
                }
            }

            // Remove old rows of productId while tracking whether it previously had active batches.
            val oldFoods = previous.foods
            val nextFoods = ArrayList<FoodRow>(oldFoods.size + newRows.size)
            var hadOldRow = false
            for (i in oldFoods.indices) {
                val row = oldFoods[i]
                if (row.productId == productId) {
                    hadOldRow = true
                    areaIndex[row.areaId]?.let { areaCounts[it]-- }
                } else {
                    nextFoods.add(row)
                }
            }

            // Insert the 1-2 new rows into their exact sorted positions.
            for (i in newRows.indices) {
                val (targetAreaIdx, row) = newRows[i]
                var low = 0
                var high = nextFoods.size - 1
                while (low <= high) {
                    val mid = (low + high) ushr 1
                    val midRow = nextFoods[mid]
                    val midAreaIdx = areaIndex.getValue(midRow.areaId)
                    val cmp = when {
                        midAreaIdx != targetAreaIdx -> midAreaIdx - targetAreaIdx
                        else -> {
                            val nameCmp = String.CASE_INSENSITIVE_ORDER.compare(midRow.name, row.name)
                            if (nameCmp != 0) nameCmp else midRow.key.compareTo(row.key)
                        }
                    }
                    if (cmp < 0) low = mid + 1 else high = mid - 1
                }
                nextFoods.add(low, row)
            }

            val hasNewRow = newRows.isNotEmpty()
            val nextFoodCount = previous.foodCount + (if (hasNewRow) 1 else 0) - (if (hadOldRow) 1 else 0)

            val nextAreas = ArrayList<AreaSummary>(areas.size)
            for (i in areas.indices) {
                val a = areas[i]
                nextAreas.add(if (a.foodCount == areaCounts[i]) a else AreaSummary(a.id, a.name, areaCounts[i]))
            }

            return InventoryContent(
                attention = attention,
                expiredCount = expiredCount,
                expiringCount = expiringCount,
                areas = nextAreas,
                foods = nextFoods,
                foodCount = nextFoodCount,
                sample = sample,
                scheduled = scheduledMap,
            )
        }

        private fun buildFoodRow(
            product: Product,
            areaId: String,
            areaName: String,
            batches: List<Batch>,
            today: CalendarDate,
            dates: com.cvke.fridge.core.GoodUntilDates,
        ): FoodRow {
            val ordered = UseFirst.order(batches, dates::of)
            val first = ordered[0]
            val firstGoodUntil = dates.of(first)
            val firstDaysLeft = Freshness.daysLeft(today, firstGoodUntil?.date)
            val firstFreshness = Freshness.of(firstDaysLeft)

            val batchIds = ArrayList<String>(ordered.size)
            var quantity = 0L
            var maxDateAdded = first.dateAdded
            val batchFreshness = EnumSet.noneOf(Freshness::class.java)
            var distinctDateCount = 0
            var singleDate: CalendarDate? = null
            var dateSet: HashSet<CalendarDate>? = null
            var openedDateCounted = false

            for (j in ordered.indices) {
                val b = ordered[j]
                batchIds.add(b.id)
                quantity += b.quantity
                if (b.dateAdded > maxDateAdded) maxDateAdded = b.dateAdded
                val bGoodUntil = if (j == 0) firstGoodUntil else dates.of(b)
                val bDate = bGoodUntil?.date
                if (j == 0) {
                    batchFreshness.add(firstFreshness)
                } else {
                    batchFreshness.add(Freshness.of(Freshness.daysLeft(today, bDate)))
                }
                if (bGoodUntil != null) {
                    if (bGoodUntil.source in notExpiryDates) openedDateCounted = true
                    if (distinctDateCount == 0) {
                        singleDate = bDate
                        distinctDateCount = 1
                    } else if (dateSet != null) {
                        if (dateSet.add(bDate!!)) distinctDateCount++
                    } else if (bDate != singleDate) {
                        dateSet = HashSet<CalendarDate>(4).apply {
                            add(singleDate!!)
                            add(bDate!!)
                        }
                        distinctDateCount = 2
                    }
                }
            }

            return FoodRow(
                key = "${product.id}/$areaId",
                productId = product.id,
                batchIds = batchIds,
                name = product.name,
                category = product.category,
                quantity = quantity,
                firstQuantity = first.quantity,
                unit = product.unit,
                areaId = areaId,
                areaName = areaName,
                dateAdded = maxDateAdded,
                goodUntil = firstGoodUntil,
                daysLeft = firstDaysLeft,
                freshness = firstFreshness,
                batchFreshness = batchFreshness,
                dateCount = distinctDateCount,
                openedDateCounted = openedDateCounted,
                note = product.note,
            )
        }

        /**
         * The rows in a sort order. Rows that are equal keep their order. [SortKey.EXPIRY] uses the good-until date.
         * A row with no good-until date is last in both directions of [SortKey.EXPIRY].
         */
        fun sort(foods: List<FoodRow>, key: SortKey, ascending: Boolean): List<FoodRow> {
            if (foods.size <= 1) return foods
            val order = when (key) {
                SortKey.NAME -> if (ascending) NAME_ASC else NAME_DESC
                SortKey.CATEGORY -> if (ascending) CATEGORY_ASC else CATEGORY_DESC
                SortKey.QUANTITY -> if (ascending) QUANTITY_ASC else QUANTITY_DESC
                SortKey.DATE_ADDED -> if (ascending) DATE_ADDED_ASC else DATE_ADDED_DESC
                SortKey.EXPIRY -> if (ascending) EXPIRY_ASC else EXPIRY_DESC
            }
            return foods.sortedWith(order)
        }

        /** The sources of a good-until date that is not the expiry date of the batch (rule 5.2). */
        private val notExpiryDates = setOf(GoodUntilSource.OPENED, GoodUntilSource.FROZEN, GoodUntilSource.THAWED)

        private val calendarBatchOrder = Comparator<CalendarBatch> { a, b ->
            val nameCmp = String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name)
            if (nameCmp != 0) nameCmp else a.id.compareTo(b.id)
        }

        private val rowEntryOrder = Comparator<Pair<Int, FoodRow>> { a, b ->
            if (a.first != b.first) return@Comparator a.first - b.first
            val nameCmp = String.CASE_INSENSITIVE_ORDER.compare(a.second.name, b.second.name)
            if (nameCmp != 0) return@Comparator nameCmp
            a.second.key.compareTo(b.second.key)
        }

        private val areaOrder: Comparator<StorageArea> = Comparator { a, b ->
            val rankA = when (a.id) {
                StorageArea.fridge.id -> 0
                StorageArea.freezer.id -> 1
                else -> 2
            }
            val rankB = when (b.id) {
                StorageArea.fridge.id -> 0
                StorageArea.freezer.id -> 1
                else -> 2
            }
            if (rankA != rankB) return@Comparator rankA - rankB
            val nameCmp = String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name)
            if (nameCmp != 0) return@Comparator nameCmp
            a.id.compareTo(b.id)
        }
    }
}
