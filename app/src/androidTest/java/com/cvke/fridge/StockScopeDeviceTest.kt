// Stock changes must stay within the batches shown when the action started.
package com.cvke.fridge

import androidx.compose.ui.test.*
import androidx.test.core.app.ActivityScenario
import com.cvke.fridge.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StockScopeDeviceTest : DeviceTest() {
    private fun node(tag: String) = rule.onNodeWithTag(tag)
    private fun tap(tag: String) = node(tag).performClick()
    private fun waitTag(tag: String) = waitFor(hasTestTag(tag))
    private fun stock(vararg bodies: ChangeBody) {
        val product = Product("p", "Curry", Category.LEFTOVERS, MeasureUnit.PCS, null, null)
        start((listOf(ChangeBody.ProductSaved(product)) + bodies).mapIndexed { index, body ->
            Change("c-$index", index.toLong(), "test", body)
        })
    }

    private fun lot(id: String, days: Int?, quantity: Long, area: String = "fridge") = ChangeBody.BatchAdded(
        Batch(id, "p", quantity, area, today().plusDays(-5)!!, days?.let { ExpiryDate(today().plusDays(it)!!, ExpirySource.PRINTED) }),
    )

    private fun mixed(filter: String) {
        stock(lot("old", -2, 1000), lot("soon", 1, 2000), lot("fresh", 20, 4000), lot("unknown", null, 3000))
        tap("tab_my_fridge")
        waitTag("filter_$filter")
        tap("filter_$filter")
        waitFor(hasTestTag("food_p/fridge") and isEnabled())
    }

    private fun reopen() {
        scenario?.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitTag("add_food")
    }

    private fun remaining() = inventory().activeBatches.associate { it.id to it.quantity }

    @Test
    fun deleteAndUndoChangeOnlyExpiredStock() {
        mixed("expired")
        val initial = remaining()
        tap("food_menu_p/fridge")
        tap("menu_delete")
        waitFor(hasText("Undo"))
        waitTag("list_no_match")
        assertEquals(initial - "old", remaining())
        rule.onNodeWithText("Undo").performClick()
        waitFor(hasTestTag("food_p/fridge") and isEnabled())
        reopen()
        assertEquals(initial, remaining())
        assertTrue(inventory().history.isEmpty())
    }

    private fun checkTake(outcome: Outcome, swipe: Boolean) {
        mixed("expiring")
        val initial = remaining()
        if (swipe) {
            node("food_p/fridge").performTouchInput { if (outcome == Outcome.USED) swipeRight() else swipeLeft() }
        } else {
            tap("food_menu_p/fridge")
            tap(if (outcome == Outcome.USED) "menu_used" else "menu_thrown_away")
        }
        waitTag("take_confirm")
        assertEquals(initial, remaining())
        tap("take_confirm")
        waitFor(hasText("Undo"))
        reopen()
        val entry = inventory().history.single()
        assertEquals("soon", entry.batchId)
        assertEquals(2000L, entry.quantity)
        assertEquals(outcome, entry.outcome)
        assertEquals(initial - "soon", remaining())
    }

    @Test fun swipeUsed() = checkTake(Outcome.USED, true)
    @Test fun swipeDiscarded() = checkTake(Outcome.THROWN_AWAY, true)
    @Test fun menuUsed() = checkTake(Outcome.USED, false)
    @Test fun menuDiscarded() = checkTake(Outcome.THROWN_AWAY, false)

    @Test
    fun twoPacksWithNoDateDoNotPromiseAnEarliestDate() {
        stock(lot("one", null, 1000), lot("two", null, 2000))
        tap("tab_my_fridge")
        waitFor(hasTestTag("food_p/fridge") and isEnabled())
        tap("food_menu_p/fridge")
        tap("menu_used")
        waitFor(hasText("Curry · 3 pcs available"))
        rule.onAllNodesWithText("Earliest date first.", substring = true).assertCountEquals(0)
    }

    @Test
    fun homeShowsTheNextFoodThenOffersItAgainAfterTheLastUse() {
        stock(lot("only", 8, 1000))
        val next = hasTestTag("home_next_date") and hasText("Curry") and hasText("Expires in 8 days")
        waitFor(next)
        rule.onNode(next).assertIsDisplayed().performClick()
        waitTag("food_used")
        tap("food_used")
        waitFor(hasText("Undo"))
        rule.onNodeWithTag("back").performClick()
        waitFor(hasText("Nothing in stock"))
        rule.onAllNodesWithText("Add your first item").assertCountEquals(0)
        node("home_add_again").performScrollTo().assertTextContains("Add Curry again").performClick()
        waitTag("field_name")
        node("field_name").assertTextContains("Curry")
        tap("save")
        waitUntilGone(hasTestTag("add_food_screen"))
        assertEquals(1, inventory().products.size)
        val added = inventory().activeBatches.single()
        assertEquals("p", added.productId)
        assertEquals(1000L, added.quantity)
        assertTrue(added.expiry != inventory().batch("only")!!.expiry)
    }

    @Test
    fun calendarUseTargetsTheSelectedBatch() {
        stock(lot("prior", -3, 1000), lot("now", 0, 2000))
        val day = "calendar_day_${today().text}"
        waitTag(day)
        val past = "calendar_day_" + checkNotNull(today().plusDays(-3)).text
        val previousWeek = rule.onAllNodes(hasTestTag(past)).fetchSemanticsNodes().isEmpty()
        if (previousWeek) node("calendar_prev").performScrollTo().performClick()
        rule.onNode(hasTestTag(past) and hasContentDescription("Expired", substring = true)).assertExists()
        if (previousWeek) node("calendar_today").performScrollTo().performClick()
        rule.onNode(hasTestTag(day) and hasContentDescription("Expiring", substring = true)).performScrollTo().performClick()
        node("calendar_batch_now").performScrollTo().performClick()
        waitTag("food_used")
        tap("food_used")
        waitTag("take_confirm")
        tap("take_confirm")
        waitFor(hasText("Undo"))
        assertEquals("now", inventory().history.single().batchId)
        assertEquals(mapOf("prior" to 1000L), remaining())
    }

    @Test
    fun addingAnotherBatchKeepsTheAreaOfTheSelectedRow() {
        stock(lot("ice", 30, 500, "freezer"), lot("cold", 1, 500))
        tap("tab_my_fridge")
        waitTag("area_freezer")
        tap("area_freezer")
        waitFor(hasTestTag("food_p/freezer") and isEnabled())
        tap("food_p/freezer")
        waitTag("food_list")
        node("food_list").performScrollToNode(hasTestTag("add_batch"))
        tap("add_batch")
        waitTag("field_storage_area")
        node("field_storage_area").assertTextContains("Freezer")
        tap("save")
        waitUntilGone(hasTestTag("add_food_screen"))
        assertEquals("freezer", inventory().activeBatches.single { it.id !in setOf("ice", "cold") }.storageAreaId)
    }

    @Test
    fun freezerUseLeavesTheOtherHalfInTheFridge() {
        stock(lot("cold", 1, 500), lot("ice", 30, 500, "freezer"))
        tap("tab_my_fridge")
        waitTag("area_freezer")
        tap("area_freezer")
        waitFor(hasTestTag("food_p/freezer") and isEnabled())
        tap("food_p/freezer")
        waitTag("food_used")
        tap("food_used")
        node("take_confirm").assertExists().performClick()
        waitFor(hasText("Undo"))
        assertEquals("ice", inventory().history.single().batchId)
        assertEquals(mapOf("cold" to 500L), remaining())
    }

    @Test
    fun deletingPartUsedStockRequiresReviewOfHistory() {
        stock(lot("used", 1, 2000), ChangeBody.BatchUsed("used", 1000, today()))
        tap("tab_my_fridge")
        waitTag("food_menu_p/fridge")
        tap("food_menu_p/fridge")
        tap("menu_delete")
        rule.onNodeWithText("This also deletes 1 history entry.").assertIsDisplayed()
        node("delete_cancel").assertExists().performClick()
        val before = inventory()
        assertEquals(1000L, before.history.single().quantity)
        assertEquals(mapOf("used" to 1000L), remaining())
        tap("food_menu_p/fridge")
        tap("menu_delete")
        tap("delete_confirm")
        waitFor(hasText("Undo"))
        waitTag("no_items")
        assertTrue(inventory().history.isEmpty())
        assertTrue(remaining().isEmpty())
        rule.onNodeWithText("Undo").performClick()
        waitFor(hasTestTag("food_p/fridge") and isEnabled())
        reopen()
        assertEquals(before, inventory())
    }
}
