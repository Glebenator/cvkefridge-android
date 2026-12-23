// Check date filters and stock actions on cards that contain different batches.
package com.cvke.fridge

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.reminder.ReminderSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DateFilterDeviceTest : DeviceTest() {
    private val card = "food_c/fridge"
    private fun node(tag: String) = rule.onNodeWithTag(tag)

    private fun stock(): List<Change> {
        val now = today()
        fun day(offset: Int) = checkNotNull(now.plusDays(offset))
        fun printed(days: Int) = ExpiryDate(day(days), ExpirySource.PRINTED, DateType.BEST_BEFORE)
        fun estimated(days: Int) = ExpiryDate(day(days), ExpirySource.ESTIMATED)
        fun pack(id: String, grams: Long, expiry: ExpiryDate?, opened: Int? = null, frozen: Int? = null, thawed: Int? = null): ChangeBody {
            val area = if (frozen != null && thawed == null) "freezer" else "fridge"
            val batch = Batch(id, "c", grams * 1000, area, day(-200), expiry, opened?.let(::day), frozen?.let(::day), thawed?.let(::day))
            return ChangeBody.BatchAdded(batch)
        }
        return listOf(
            ChangeBody.ProductSaved(Product("c", "Cheddar", Category.DAIRY, MeasureUnit.G, null, "fk-3")),
            pack("old", 1, printed(-5)),
            pack("tie", 2, printed(1), opened = -20),
            pack("chosen", 4, ExpiryDate(day(1), ExpirySource.CHOSEN)),
            pack("opened", 8, printed(9), opened = -21),
            pack("thawed", 16, null, frozen = -30, thawed = 0),
            pack("soon", 32, estimated(2)),
            pack("later", 64, estimated(8)),
            pack("ice", 3, null, frozen = -178),
            pack("missing", 128, null),
            pack("missing-too", 256, null),
        ).mapIndexed { i, body -> Change("change-$i", i.toLong(), "test", body) }
    }

    private fun select(tag: String) {
        val button = if (tag == "filter_estimated") "filter_category" else tag
        node("my_fridge_screen").performScrollToNode(hasTestTag(button))
        node(button).performScrollTo().performClick()
        if (tag == "filter_estimated") {
            waitFor(hasTestTag("filter_estimate_choice"))
            node("filter_estimate_choice").assertIsNotSelected().performClick()
        }
    }

    private fun estimatesOff() {
        node("filter_estimated").assertDoesNotExist()
        select("filter_category")
        waitFor(hasTestTag("filter_estimate_choice"))
        node("filter_estimate_choice").assertIsNotSelected()
        node("category_close").performClick()
        waitFor(hasTestTag("search_field"))
    }

    private fun row(grams: Int, date: String) {
        val match = hasTestTag(card) and hasText("$grams g •", substring = true) and hasText(date) and isEnabled()
        waitFor(match)
        rule.onNode(match).performScrollTo().assertIsDisplayed()
    }

    private fun estimatesDueSoon() {
        start(stock())
        node("tab_my_fridge").performClick()
        waitFor(hasTestTag("filter_category"))
        select("filter_estimated")
        row(120, "Expires today, estimated after opening")
        select("filter_expiring")
        row(56, "Expires today, estimated after opening")
    }

    @Test
    fun searchCategoryAndDatesSurviveRotationAndClearSeparately() {
        estimatesDueSoon()
        node(card).assertTextContains("3 different dates")
        node("sort_key").performClick()
        node("sort_option_quantity").performClick()
        select("filter_category")
        waitFor(hasTestTag("category_dairy") and hasContentDescription("Dairy & eggs, 1 item"))
        node("category_dairy").performClick()
        node("search_field").performScrollTo().performTextReplacement("Che")
        node("search_field").performImeAction()
        waitFor(hasTestTag("search_applied"))
        row(56, "Expires today, estimated after opening")
        checkNotNull(scenario).recreate()
        row(56, "Expires today, estimated after opening")
        node("filter_estimated").assertIsSelected()
        node("filter_expiring").assertIsSelected()
        node("filter_category").assertIsSelected()
        node("area_fridge").assertIsSelected()
        node("search_field").assertTextContains("Che")
        rule.onNode(hasTestTag("sort_key") and hasContentDescription("Sort by Quantity")).assertExists()

        select("filter_undated")
        row(384, "No date set")
        estimatesOff()
        node("filter_expiring").assertIsNotSelected()
        node("filter_undated").assertIsSelected()
        select("filter_estimated")
        row(120, "Expires today, estimated after opening")
        node("filter_undated").assertIsNotSelected()
        select("filter_expired")
        waitFor(hasTestTag("list_no_match"))
        rule.onNode(hasTestTag("filter_estimated") and hasContentDescription("Date source: Estimated, 0 items")).assertIsSelected()
        select("filter_clear")
        waitFor(hasTestTag(card) and hasText("511 g •", substring = true) and isEnabled())
        node("filter_category").assertIsNotSelected()
        estimatesOff()
        node("filter_expired").assertIsNotSelected()
        node("area_fridge").assertIsSelected()
        node("search_field").assertTextContains("Che")
        node("search_clear").performClick()
        waitFor(hasTestTag("search_applied"))
        waitFor(hasTestTag("search_field") and hasText(""))
        node("filter_clear").assertDoesNotExist()
    }

    @Test
    fun aRetainedCardRejectsActionsUntilTheSearchMatchesItsStock() {
        estimatesDueSoon()
        fun actions() = node(card).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        val old = actions()
        assertEquals(3, old.size)
        val clicks = listOf(card, "food_menu_c/fridge", "add_again_c/fridge").map {
            checkNotNull(node(it).fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        }
        val before = inventory()
        node("my_fridge_screen").performScrollToIndex(0)
        rule.mainClock.autoAdvance = false
        try {
            node("search_field").performTextReplacement("Che")
            rule.mainClock.advanceTimeByFrame()
            node("search_pending").assertExists()
            rule.onNode(hasTestTag(card) and isEnabled()).assertExists()
            val pending = actions()
            assertEquals(old.map { it.label }, pending.map { it.label })
            rule.runOnIdle { pending.forEach { assertFalse(it.action()) } }
            node("food_menu_c/fridge").performSemanticsAction(SemanticsActions.OnClick)
            node("add_again_c/fridge").performSemanticsAction(SemanticsActions.OnClick)
            node(card).performSemanticsAction(SemanticsActions.OnClick)
            rule.mainClock.advanceTimeByFrame()
            node("menu_used").assertDoesNotExist()
            node("take_dialog").assertDoesNotExist()
            node("field_quantity").assertDoesNotExist()
            node("food_header").assertDoesNotExist()
            node(card).performTouchInput { down(center) }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        waitFor(hasTestTag("search_applied"))
        node(card).performTouchInput { up() }
        node("food_header").assertDoesNotExist()
        node("search_field").performImeAction()
        node("search_field").assertTextContains("Che")
        node("search_clear").performClick()
        waitFor(hasTestTag("search_applied"))
        row(56, "Expires today, estimated after opening")
        rule.runOnIdle {
            old.forEach { assertFalse(it.action()) }
            clicks.forEach { assertFalse(it()) }
        }
        node("menu_used").assertDoesNotExist()
        node("food_header").assertDoesNotExist()
        node("take_dialog").assertDoesNotExist()
        node("field_quantity").assertDoesNotExist()
        assertEquals(before, inventory())
        val current = actions()
        rule.runOnIdle { assertTrue(current.first().action()) }
        waitFor(hasTestTag("field_quantity") and hasText("8"))
        node("field_quantity").performTextReplacement("1")
        node("take_confirm").performClick()
        row(55, "Expires today, estimated after opening")
        rule.runOnIdle { current.forEach { assertFalse(it.action()) } }
        node("take_dialog").assertDoesNotExist()
        node("field_quantity").assertDoesNotExist()
        assertEquals(7_000L, inventory().batch("opened")?.quantity)
    }

    @Test
    fun anEmptyAreaKeepsTheDateControlsAndDropsAnUnavailableCategory() {
        start(stock().filterNot { (it.body as? ChangeBody.BatchAdded)?.batch?.id == "ice" })
        node("tab_my_fridge").performClick()
        waitFor(hasTestTag("filter_category"))
        select("filter_estimated")
        row(120, "Expires today, estimated after opening")
        select("filter_category")
        node("category_dairy").performClick()
        waitFor(hasTestTag("filter_category") and hasText("Dairy & eggs"))
        node("area_freezer").performClick()
        waitFor(hasTestTag("no_items"))
        node("filter_category").assertIsNotSelected()
        rule.onNode(hasTestTag("filter_estimated") and hasContentDescription("Date source: Estimated, 0 items")).assertIsSelected()
        node("filter_clear").assertIsDisplayed()
        node("area_fridge").performClick()
        row(120, "Expires today, estimated after opening")
        node("filter_category").assertIsNotSelected()
        node("area_freezer").performClick()
        waitFor(hasTestTag("no_items"))
        select("filter_clear")
        estimatesOff()
        node("filter_clear").assertDoesNotExist()
        node("area_freezer").assertIsSelected()
    }

    @Test
    fun aPartialTakeDeleteUndoAndAddAgainKeepTheOtherBatches() {
        estimatesDueSoon()
        val before = inventory()
        node(card).performClick()
        waitFor(hasTestTag("food_header") and hasText("514 g", substring = true))
        node("food_list").performScrollToNode(hasTestTag("batch_missing"))
        node("batch_missing").assertIsDisplayed()
        node("back").performClick()
        row(56, "Expires today, estimated after opening")

        node("food_menu_c/fridge").performClick()
        val savedUse = checkNotNull(node("menu_used").fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        node("menu_used").performClick()
        waitFor(hasTestTag("field_quantity") and hasText("8"))
        rule.onNodeWithText("Cheddar · 56 g available. Earliest date first.").assertIsDisplayed()
        node("field_quantity").performTextReplacement("12")
        node("take_confirm").performClick()
        waitFor(hasText("12 g of Cheddar used"))
        row(44, "Expires tomorrow, estimated after thawing")
        rule.runOnIdle { assertFalse(savedUse()) }
        node("take_dialog").assertDoesNotExist()
        val after = inventory()
        assertEquals(listOf("opened" to 8_000L, "thawed" to 4_000L), after.history.map { it.batchId to it.quantity })
        assertEquals(before.batches.map {
            when (it.id) {
                "opened" -> it.copy(quantity = 0)
                "thawed" -> it.copy(quantity = 12_000)
                else -> it
            }
        }, after.batches)
        rule.onNodeWithText("Undo").performClick()
        row(56, "Expires today, estimated after opening")
        assertEquals(before, inventory())

        node("food_menu_c/fridge").performClick()
        node("menu_delete").performClick()
        waitFor(hasText("3 items of Cheddar deleted"))
        waitFor(hasTestTag("list_no_match"))
        assertEquals(before.batches.filterNot { it.id in setOf("opened", "thawed", "soon") }, inventory().batches)
        rule.onNodeWithText("Undo").performClick()
        row(56, "Expires today, estimated after opening")
        assertEquals(before, inventory())

        node("add_again_c/fridge").performClick()
        waitFor(hasTestTag("field_quantity") and hasText("256"))
        node("field_storage_area").assertTextContains("Fridge")
        node("save").performClick()
        waitFor(hasText("Cheddar added"))
        row(56, "Expires today, estimated after opening")
        val saved = inventory()
        assertEquals(before.products, saved.products)
        assertEquals(before.batches, saved.batches.filter { before.batch(it.id) != null })
        val added = saved.batches.single { before.batch(it.id) == null }
        val estimate = ExpiryDate(checkNotNull(today().plusDays(180)), ExpirySource.ESTIMATED)
        assertEquals(Batch(added.id, "c", 256_000, "fridge", today(), estimate), added)
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(10_000) { inventory() == before }
    }

    @Test
    fun addADateFromHomeOnlyChangesTheSelectedAmount() {
        start(stock())
        node("undated").performScrollTo().performClick()
        row(384, "No date set")
        val before = inventory().batches
        node("food_date_c/fridge").performScrollTo().performClick()
        waitFor(hasTestTag("choose_date_amount"))
        node("date_for_missing").assertTextContains("128 g", substring = true)
        node("date_for_missing-too").assertTextContains("256 g", substring = true).performClick()
        waitFor(hasTestTag("date_confirm"))
        checkNotNull(scenario).recreate()
        waitFor(hasTestTag("date_confirm"))
        val day = today()
        rule.onNode(hasText("Today,", substring = true) and hasClickAction()).performClick()
        node("date_confirm").performClick()
        node("date_type_bestBefore").performScrollTo().performSemanticsAction(SemanticsActions.OnClick).assertIsSelected()
        node("save").performClick()
        row(128, "No date set")
        val after = before.map { batch ->
            if (batch.id != "missing-too") batch
            else batch.copy(expiry = ExpiryDate(day, ExpirySource.PRINTED, DateType.BEST_BEFORE))
        }
        assertEquals(after, inventory().batches)
        node("food_date_c/fridge").performScrollTo().performClick()
        waitFor(hasTestTag("date_confirm"))
        rule.onNodeWithText(app.getString(R.string.action_cancel)).performClick()
        rule.onNodeWithText("Cheddar • 128 g").assertIsDisplayed()
        node("field_expiry").assertIsDisplayed().assertTextContains("No date set")
        node("back").performClick()
        row(128, "No date set")
        assertEquals(after, inventory().batches)
    }

    @Test
    fun reminderAndHomeUseTheirOwnDateFilters() {
        val preferences = runBlocking { app.reminders.settings.first() }
        try {
            runBlocking { app.reminders.replaceSettings(ReminderSettings(leadDays = 1)) }
            start(stock(), EntryPoint.Reminder.intent(app))
            waitFor(hasTestTag("show_all_attention"))
            select("filter_estimated")
            row(24, "Expires today, estimated after opening")
            node("filter_expired").assertIsSelected()
            node("filter_expiring").assertIsSelected()
            checkNotNull(scenario).recreate()
            row(24, "Expires today, estimated after opening")
            select("show_all_attention")
            row(56, "Expires today, estimated after opening")
            node("filter_estimated").assertIsSelected()
            node("my_fridge_screen").performScrollToNode(hasTestTag("food_c/freezer"))
            node("food_c/freezer").assertTextContains("Expires in 2 days, estimated for the freezer")
            node("tab_home").performClick()
            node("attention_old").performScrollTo()
            node("undated").performScrollTo().assertTextContains("1 food needs a date").performClick()
            row(384, "No date set")
            node("area_all").assertIsSelected()
            node("filter_undated").assertIsDisplayed().assertIsSelected()
            estimatesOff()
            node("tab_my_fridge").performClick()
            waitFor(hasTestTag(card) and hasText("511 g •", substring = true) and isEnabled())
            node("area_fridge").assertIsSelected()
            node("filter_category").assertIsDisplayed()
            node("filter_undated").assertIsNotSelected()
        } finally {
            runBlocking { app.reminders.replaceSettings(preferences) }
        }
    }

    @Test
    fun takingPartOfAnUndatedBatchKeepsTheCardInView() {
        val day = today()
        val stock = buildList {
            repeat(160) { index ->
                val product = Product("p$index", "Yoghurt ${index.toString().padStart(3, '0')}", Category.DAIRY, MeasureUnit.G, null, null)
                add(ChangeBody.ProductSaved(product))
                add(ChangeBody.BatchAdded(Batch("b$index", product.id, 10_000, "fridge", day, null)))
            }
        }
        start(stock.mapIndexed { i, body -> Change("change-$i", i.toLong(), "test", body) })
        node("tab_my_fridge").performClick()
        waitFor(hasTestTag("filter_undated"))
        select("filter_undated")
        waitFor(hasTestTag("food_p0/fridge") and isEnabled())
        node("my_fridge_screen").performScrollToIndex(109)
        node("food_menu_p108/fridge").performClick()
        node("menu_used").performClick()
        waitFor(hasTestTag("take_dialog"))
        node("field_quantity").performTextReplacement("1")
        node("take_confirm").performClick()
        val updated = hasTestTag("food_p108/fridge") and hasText("9 g", substring = true) and isEnabled()
        waitFor(updated)
        node("food_p108/fridge").assertIsDisplayed()
        assertEquals(9_000L, inventory().batch("b108")?.quantity)
        checkNotNull(scenario).recreate()
        waitFor(updated)
        node("food_p108/fridge").assertIsDisplayed()
        node("my_fridge_screen").performScrollToIndex(0)
        node("filter_undated").assertIsDisplayed().assertIsSelected()
    }
}
