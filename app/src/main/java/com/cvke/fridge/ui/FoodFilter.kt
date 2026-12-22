// Select batches for My Fridge and count the items for each filter.
package com.cvke.fridge.ui

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.StorageArea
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
    val defaultFridgeTab: Boolean = false,
) {
    val hasDateFilter get() = estimatedOnly || freshness.isNotEmpty() || reminderLeadDays != null
    val searchesAllAreas get() = areaId == null || (defaultFridgeTab && query.isBlank() && category == null && !hasDateFilter)

    fun search(text: String): FoodFilter = when {
        defaultFridgeTab && text.isBlank() -> copy(areaId = StorageArea.fridge.id, query = text)
        searchesAllAreas -> copy(areaId = null, query = text)
        else -> copy(query = text)
    }

    fun selectArea(id: String?) = copy(areaId = id, defaultFridgeTab = false)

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

    fun clearFilters() = FoodFilter(areaId = areaId, query = query, defaultFridgeTab = defaultFridgeTab)

    internal fun includes(batch: RowBatch) = includesFreshness(batch) && includesDate(batch)

    internal fun includesFreshness(batch: RowBatch) = freshness.isEmpty() || batch.freshness in freshness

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
    checkActive: () -> Unit = {},
) {
    private class Item(
        val food: FoodRow,
        val selected: FoodRow? = food,
        val estimated: Boolean = food.hasEstimate,
        val expiring: Boolean = Freshness.EXPIRING in food.batchFreshness,
        val expired: Boolean = Freshness.EXPIRED in food.batchFreshness,
    ) {
        val undated = Freshness.NO_EXPIRY_DATE in food.batchFreshness
    }

    private val area = content.areas.firstOrNull { it.id == filter.areaId }
    private val items: List<Item>
    private val selectedCount: Int
    private val categories = BooleanArray(Category.entries.size)
    private val initialCategory = filter.category

    init {
        checkActive()
        val estimates = filter.copy(estimatedOnly = true, freshness = filter.freshness - Freshness.NO_EXPIRY_DATE)
        val inArea = ArrayList<Item>(area?.foodCount ?: content.foods.size)
        var matches = 0
        for (food in content.foods) {
            checkActive()
            if (area != null && food.areaId != area.id) continue
            categories[food.category.ordinal] = true
            val item = if (filter.hasDateFilter) select(food, filter, estimates, checkActive) else Item(food)
            if (item.selected != null) matches++
            inArea.add(item)
        }
        if (sortKey != null) {
            val order = nullsLast(InventoryContent.order(sortKey, ascending))
            var comparisons = 0
            inArea.sortWith { a, b ->
                if (comparisons++ % 64 == 0) checkActive()
                order.compare(a.selected, b.selected)
            }
        }
        checkActive()
        items = inArea
        selectedCount = matches
    }

    private fun select(food: FoodRow, filter: FoodFilter, estimates: FoodFilter, checkActive: () -> Unit): Item {
        var estimated = false
        var expiring = false
        var expired = false
        var count = 0
        val batches = food.batches
        for (i in batches.indices) {
            if (i > 0 && i % 64 == 0) checkActive()
            val batch = batches[i]
            if (!estimated && estimates.includes(batch)) estimated = true
            if (!filter.includesDate(batch)) continue
            if (batch.freshness == Freshness.EXPIRING) expiring = true
            if (batch.freshness == Freshness.EXPIRED) expired = true
            if (filter.includesFreshness(batch)) count++
        }
        val selected = when (count) {
            0 -> null
            batches.size -> food
            else -> {
                val matches = ArrayList<RowBatch>(count)
                for (i in batches.indices) {
                    if (i > 0 && i % 64 == 0) checkActive()
                    if (filter.includes(batches[i])) matches.add(batches[i])
                }
                food.withBatches(matches, checkActive)
            }
        }
        return Item(food, selected, estimated, expiring, expired)
    }

    fun search(
        query: String,
        categoryLabels: Map<Category, String> = emptyMap(),
        requestedCategory: Category? = initialCategory,
        checkActive: () -> Unit = {},
    ): FilteredFoods {
        checkActive()
        val category = requestedCategory?.takeIf { categories[it.ordinal] }
        val text = query.trim()
        val rows = if (text.isEmpty() && category == null) ArrayList<FoodRow>(selectedCount) else ArrayList()
        val counts = IntArray(Category.entries.size)
        var expiring = 0
        var expired = 0
        var undated = 0
        var estimated = 0
        for (item in items) {
            checkActive()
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
            areaId = area?.id,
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
