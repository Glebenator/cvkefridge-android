// Select batches for My Fridge and count the items for each filter.
package com.cvke.fridge.ui

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.reminder.ReminderRules
import kotlinx.serialization.Serializable

@Serializable
data class FoodFilter(
    val areaId: String? = null,
    val category: Category? = null,
    val freshness: Set<Freshness> = emptySet(),
    val query: String = "",
    val reminderLeadDays: Int? = null,
    val estimatedOnly: Boolean = false,
) {
    val hasDateFilter get() = estimatedOnly || freshness.isNotEmpty() || reminderLeadDays != null

    fun toggleEstimated() = copy(
        estimatedOnly = !estimatedOnly,
        freshness = freshness - Freshness.NO_EXPIRY_DATE,
    )

    fun toggleFreshness(value: Freshness): FoodFilter {
        if (value == Freshness.NO_EXPIRY_DATE && (estimatedOnly || reminderLeadDays != null)) {
            return copy(freshness = setOf(value), estimatedOnly = false, reminderLeadDays = null)
        }
        return copy(
            freshness = if (value in freshness) freshness - value else freshness + value,
            reminderLeadDays = null,
        )
    }

    fun clearFilters() = FoodFilter(areaId = areaId, query = query)

    internal fun includes(batch: RowBatch): Boolean =
        (freshness.isEmpty() || batch.freshness in freshness) && includesDate(batch)

    internal fun includesDate(batch: RowBatch): Boolean =
        (!estimatedOnly || batch.estimated) && (reminderLeadDays == null || ReminderRules.includes(batch.daysLeft, reminderLeadDays))
}

data class CategoryCount(val category: Category, val foodCount: Int)

data class FilteredFoods(
    val areaId: String?,
    val category: Category?,
    val areaFoodCount: Int,
    val categories: List<CategoryCount>,
    val allCategoriesCount: Int,
    val expiringCount: Int,
    val expiredCount: Int,
    val undatedCount: Int,
    val estimatedCount: Int,
    val rows: List<FoodRow>,
)

internal class FoodSelection(
    content: InventoryContent,
    filter: FoodFilter,
    sortKey: SortKey? = null,
    ascending: Boolean = true,
) {
    private class Item(val food: FoodRow, filter: FoodFilter, estimates: FoodFilter) {
        val selected = food.matching(filter)
        val estimated = food.batches.any(estimates::includes)
        val undated = Freshness.NO_EXPIRY_DATE in food.batchFreshness
        val expiring = food.batches.any { it.freshness == Freshness.EXPIRING && filter.includesDate(it) }
        val expired = food.batches.any { it.freshness == Freshness.EXPIRED && filter.includesDate(it) }
    }

    private val areaId = content.areas.firstOrNull { it.id == filter.areaId }?.id
    private val items: List<Item>
    private val category: Category?

    init {
        val estimates = filter.copy(estimatedOnly = true, freshness = filter.freshness - Freshness.NO_EXPIRY_DATE)
        val inArea = ArrayList<Item>()
        for (food in content.foods) {
            if (areaId == null || food.areaId == areaId) inArea.add(Item(food, filter, estimates))
        }
        category = filter.category?.takeIf { wanted -> inArea.any { it.food.category == wanted } }
        if (sortKey != null) {
            val order = InventoryContent.order(sortKey, ascending)
            inArea.sortWith(compareBy(nullsLast(order)) { it.selected })
        }
        items = inArea
    }

    fun search(query: String, categoryLabels: Map<Category, String> = emptyMap()): FilteredFoods {
        val text = query.trim()
        val rows = ArrayList<FoodRow>()
        val counts = IntArray(Category.entries.size)
        var expiring = 0
        var expired = 0
        var undated = 0
        var estimated = 0
        for (item in items) {
            val food = item.food
            if (text.isNotEmpty() && !food.contains(text, categoryLabels)) continue
            if (item.selected != null) counts[food.category.ordinal]++
            if (category != null && food.category != category) continue
            if (item.expiring) expiring++
            if (item.expired) expired++
            if (item.undated) undated++
            if (item.estimated) estimated++
            if (item.selected != null) rows.add(item.selected)
        }
        return FilteredFoods(
            areaId = areaId,
            category = category,
            areaFoodCount = items.size,
            categories = Category.entries.mapNotNull {
                val count = counts[it.ordinal]
                if (count > 0 || it == category) CategoryCount(it, count) else null
            },
            allCategoriesCount = counts.sum(),
            expiringCount = expiring,
            expiredCount = expired,
            undatedCount = undated,
            estimatedCount = estimated,
            rows = rows,
        )
    }

    private fun FoodRow.contains(text: String, labels: Map<Category, String>): Boolean =
        name.contains(text, ignoreCase = true) ||
            category.key.contains(text, ignoreCase = true) ||
            labels[category]?.contains(text, ignoreCase = true) == true ||
            unit?.key?.contains(text, ignoreCase = true) == true ||
            areaName.contains(text, ignoreCase = true) ||
            note?.contains(text, ignoreCase = true) == true
}
