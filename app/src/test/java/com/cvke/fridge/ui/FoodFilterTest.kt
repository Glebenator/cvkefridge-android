// Check date filters, counts and sort order when one card covers different batches.
package com.cvke.fridge.ui

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.GoodUntil
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodFilterTest {
    private val today = checkNotNull(CalendarDate.parse("2028-02-29"))
    private fun day(offset: Int) = checkNotNull(today.plusDays(offset))
    private fun printed(days: Int) = ExpiryDate(day(days), ExpirySource.PRINTED, DateType.BEST_BEFORE)
    private fun estimate(days: Int) = ExpiryDate(day(days), ExpirySource.ESTIMATED)

    private val cheese = Product("c", "Cheddar", Category.DAIRY, MeasureUnit.G, null, "fk-3", note = "For toast")
    private val pear = Product("p", "Pear", Category.PRODUCE, MeasureUnit.G, null, null)
    private val batches = listOf(
        Batch("old", "c", 1_000, "fridge", day(-30), printed(-5)),
        Batch("tie", "c", 2_000, "fridge", day(-30), printed(1), openedDate = day(-20)),
        Batch("chosen", "c", 4_000, "fridge", today, ExpiryDate(day(1), ExpirySource.CHOSEN)),
        Batch("opened", "c", 8_000, "fridge", day(-30), printed(9), openedDate = day(-21)),
        Batch("thawed", "c", 16_000, "fridge", day(-35), null, frozenDate = day(-30), thawedDate = today),
        Batch("estimate", "c", 32_000, "fridge", day(-14), estimate(2)),
        Batch("no-print", "c", 64_000, "fridge", day(-20), null, openedDate = day(-18)),
        Batch("missing", "c", 128_000, "fridge", day(-4), null),
        Batch("missing-too", "c", 256_000, "fridge", day(-1), null),
        Batch("ice", "c", 512_000, "freezer", day(-200), null, frozenDate = day(-179)),
        Batch("used", "c", 1_000, "fridge", day(-7), estimate(-1)),
        Batch("pear-print", "p", 600_000, "fridge", day(-7), printed(0)),
        Batch("pear-estimate", "p", 60_000, "fridge", day(-8), estimate(-3)),
        Batch("pear-missing", "p", 12_000, "fridge", day(-3), null, openedDate = day(-1)),
    )
    private val changes = buildList {
        add(ChangeBody.ProductSaved(cheese))
        add(ChangeBody.ProductSaved(pear))
        batches.forEach { add(ChangeBody.BatchAdded(it)) }
        add(ChangeBody.BatchUsed("used", 1_000, today))
    }.mapIndexed { index, body -> Change("change-$index", index.toLong(), "test", body) }
    private val content = InventoryContent.of(Inventory.replay(changes), today, foods)
    private val estimated = FoodFilter(estimatedOnly = true)

    @Test
    fun defaultSearchIncludesOtherAreasAndRespectsExplicitChoices() {
        val start = FoodFilter(areaId = "fridge", defaultFridgeTab = true)
        val search = start.search("cheddar")
        assertEquals(setOf("fridge", "freezer"), content.filtered(search).rows.map { it.areaId }.toSet())
        assertEquals(start, search.search(""))
        assertEquals(start, start.search("  ").search(""))
        assertEquals("fridge", start.selectArea("fridge").search("cheddar").areaId)
        assertEquals("freezer", search.selectArea("freezer").search("ch").search("").areaId)
        assertTrue(start.toggleEstimated().search("cheddar").areaId == "fridge")
        assertEquals("fridge", start.copy(category = Category.DAIRY).search("cheddar").areaId)
        assertEquals("fridge", search.toggleEstimated().clearFilters().search("").areaId)
    }

    @Test
    fun estimatesUseTheEffectiveDateAndPreserveUseFirstOrder() {
        val view = content.filtered(estimated)
        val row = view.rows.single { it.key == "c/fridge" }
        assertEquals(listOf("opened", "thawed", "estimate", "no-print"), row.batchIds)
        assertEquals(120_000L, row.quantity)
        assertEquals(8_000L, row.firstQuantity)
        assertEquals(day(-14), row.dateAdded)
        assertEquals(GoodUntil(today, GoodUntilSource.OPENED), row.goodUntil)
        assertEquals(4, row.dateCount)
        assertTrue(row.openedDateCounted)
        assertEquals(GoodUntil(day(1), GoodUntilSource.THAWED), row.batches[1].goodUntil)
        assertEquals(GoodUntil(day(1), GoodUntilSource.FROZEN), view.rows.single { it.areaId == "freezer" }.goodUntil)
        val due = content.filtered(estimated.toggleFreshness(Freshness.EXPIRING).copy(areaId = "fridge"))
        assertEquals(listOf("opened", "thawed", "estimate"), due.rows.single().batchIds)
        assertEquals(56_000L, due.rows.single().quantity)
        assertEquals(1, due.estimatedCount)
        assertEquals(1, due.expiringCount)
        assertEquals(1, due.expiredCount)
        assertEquals(listOf(CategoryCount(Category.DAIRY, 1)), due.categories)
        val allDue = content.filtered(FoodFilter(areaId = "fridge", category = Category.DAIRY, freshness = setOf(Freshness.EXPIRING)))
        assertEquals(5, allDue.rows.single().batches.size)
        assertEquals(3, allDue.rows.single().dateCount)
    }

    @Test
    fun missingCountsCardsInMyFridgeAndDistinctFoodsOnHome() {
        val filter = estimated.toggleFreshness(Freshness.EXPIRING).toggleFreshness(Freshness.NO_EXPIRY_DATE)
        assertFalse(filter.estimatedOnly)
        assertEquals(setOf(Freshness.NO_EXPIRY_DATE), filter.freshness)
        val view = content.filtered(filter)
        assertEquals(3, content.foods.sumOf { row -> row.batches.count { it.goodUntil == null } })
        assertEquals(2, content.home.undated)
        assertEquals(2, view.undatedCount)
        assertEquals(2, view.allCategoriesCount)
        assertEquals(3, view.estimatedCount)
        assertEquals(listOf("missing", "missing-too", "pear-missing"), view.rows.flatMap { it.batchIds })
        val row = view.rows.first()
        assertEquals(384_000L, row.quantity)
        assertNull(row.goodUntil)
        assertNull(row.daysLeft)
        assertEquals(0, row.dateCount)
        assertFalse(row.openedDateCounted)
        assertEquals(estimated, filter.toggleEstimated())
    }

    @Test
    fun aReminderLimitsTheRowsAndTheCountsUntilThePersonExpandsIt() {
        val reminder = FoodFilter(freshness = setOf(Freshness.EXPIRING, Freshness.EXPIRED), reminderLeadDays = 0)
        val filter = reminder.toggleEstimated()
        val view = content.filtered(filter)
        assertEquals(listOf("opened"), view.rows.single().batchIds)
        assertEquals(1, view.estimatedCount)
        assertEquals(1, view.expiringCount)
        assertEquals(0, view.expiredCount)
        assertEquals(reminder, filter.toggleEstimated())
        val expanded = content.filtered(filter.copy(reminderLeadDays = null))
        assertEquals(3, expanded.estimatedCount)
        assertEquals(2, expanded.expiringCount)
        assertEquals(1, expanded.expiredCount)
        assertEquals(FoodFilter(freshness = setOf(Freshness.NO_EXPIRY_DATE)), filter.toggleFreshness(Freshness.NO_EXPIRY_DATE))
    }

    @Test
    fun countsUseTheOtherFiltersAndRetainASelectedCategoryWithNoMatch() {
        val filter = estimated.copy(areaId = "fridge", category = Category.DAIRY, freshness = setOf(Freshness.EXPIRED))
        val view = content.filtered(filter)
        assertTrue(view.rows.isEmpty())
        assertEquals(0, view.estimatedCount)
        assertEquals(0, view.expiredCount)
        assertEquals(1, view.expiringCount)
        assertEquals(1, view.undatedCount)
        assertEquals(1, view.allCategoriesCount)
        assertEquals(listOf(CategoryCount(Category.PRODUCE, 1), CategoryCount(Category.DAIRY, 0)), view.categories)
        val search = filter.copy(query = "  TOAST  ", reminderLeadDays = 1)
        assertEquals(0, content.filtered(search).allCategoriesCount)
        assertEquals(FoodFilter(areaId = "fridge", query = "  TOAST  "), search.clearFilters())
        assertEquals("c/fridge", content.filtered(search.clearFilters()).rows.single().key)
    }

    @Test
    fun changingSearchTextKeepsTheOrderOfTheMatchingBatches() {
        val filter = estimated.copy(areaId = "fridge")
        for (key in listOf(SortKey.EXPIRY, SortKey.QUANTITY)) {
            val selection = FoodSelection(content, filter, key, ascending = true)
            assertEquals(listOf("p", "c"), selection.search("").rows.map { it.productId })
            val label = mapOf(Category.DAIRY to "Dairy and eggs")
            assertEquals("c", selection.search("eggs", label).rows.single().productId)
            assertEquals(0, selection.search("gone").estimatedCount)
            assertEquals(2, selection.search("e").estimatedCount)
            assertEquals(listOf("c", "p"), FoodSelection(content, filter, key, ascending = false).search("").rows.map { it.productId })
        }
        val newest = FoodSelection(content, filter, SortKey.DATE_ADDED, ascending = false)
        assertEquals(listOf("p", "c"), newest.search("").rows.map { it.productId })
    }

    private companion object {
        val foods = FoodTable.decode(File("../spec/foods.json").readText())
    }
}
