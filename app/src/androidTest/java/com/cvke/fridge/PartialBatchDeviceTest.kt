// Check partial moves and opening through the product screen and the saved change log.
package com.cvke.fridge

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.ui.FridgeViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PartialBatchDeviceTest : DeviceTest() {
    private fun node(tag: String) = rule.onNodeWithTag(tag)

    private fun stock(): List<Change> {
        val product = Product("p", "Stew", Category.MEALS, MeasureUnit.CUP, null, null, "For lunch", "Keep cold")
        val expiry = ExpiryDate(today().plusDays(4)!!, ExpirySource.PRINTED, DateType.USE_BY)
        val batch = Batch("b", product.id, 7000, "fridge", today(), expiry)
        return listOf(
            Change("product", 1, "test", ChangeBody.ProductSaved(product)),
            Change("batch", 2, "test", ChangeBody.BatchAdded(batch)),
            Change("used", 3, "test", ChangeBody.BatchUsed(batch.id, 1000, today())),
        )
    }

    private fun saved() = runBlocking { BackupLog.from(changeLog.read()) }

    private fun details(area: String = "fridge") {
        node("tab_my_fridge").performClick()
        waitFor(hasTestTag("area_$area"))
        node("area_$area").performClick()
        waitFor(hasTestTag("food_p/$area"))
        node("food_p/$area").performClick()
        waitFor(hasTestTag("food_list"))
        node("food_header").assertTextContains("6 cups", substring = true)
    }

    private fun split(id: String = "b") {
        val tag = "batch_split_$id"
        node("food_list").performScrollToNode(hasTestTag(tag))
        node(tag).performSemanticsAction(SemanticsActions.OnClick)
        waitFor(hasTestTag("split_dialog"))
    }

    private fun quantity(text: String) = node("field_quantity").performScrollTo().performTextReplacement(text)

    @Test
    fun freezeFourOnceAfterRotationThenReopenThawOneAndUndo() {
        val log = stock()
        start(log)
        val before = inventory()
        details()
        split()
        node("split_move_freezer").performScrollTo().performClick()
        node("split_half").performScrollTo().performClick()
        node("field_quantity").assertTextContains("3")
        node("split_confirm").assertTextContains("Freeze 3 cups")
        quantity("4")
        scenario!!.recreate()
        waitFor(hasTestTag("split_dialog"))
        node("field_quantity").assertTextContains("4")
        node("split_remainder").assertTextContains("2 cups left in Fridge.")
        node("split_confirm").assertTextContains("Freeze 4 cups")
        node("split_move_freezer").assertIsSelected()
        node("split_confirm").performSemanticsAction(SemanticsActions.OnClick) { submit ->
            submit()
            submit()
        }
        waitFor(hasText("4 cups of Stew moved to Freezer"))
        val frozen = saved()
        assertEquals(log.size + 2, frozen.changes.size)
        val original = before.batch("b")!!
        val four = frozen.inventory.batches.single { it.id != "b" }
        assertEquals(original.copy(quantity = 2000), frozen.inventory.batch("b"))
        assertEquals(original.copy(id = four.id, quantity = 4000, storageAreaId = "freezer", frozenDate = today()), four)
        scenario!!.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor(hasTestTag("add_food"))
        details("freezer")
        node("food_list").performScrollToNode(hasTestTag("food_history_used"))
        split(four.id)
        quantity("1")
        node("split_move_fridge").performScrollTo().performClick()
        node("split_confirm").performClick()
        waitFor(hasText("1 cup of Stew moved to Fridge"))
        val thawed = saved().inventory
        val one = thawed.batches.single { it.thawedDate != null }
        assertEquals(four.copy(id = one.id, quantity = 1000, storageAreaId = "fridge", thawedDate = today()), one)
        assertEquals(four.copy(quantity = 3000), thawed.batch(four.id))
        assertEquals(before.history, thawed.history)
        assertEquals(before.products, thawed.products)
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(10_000) { inventory() == frozen.inventory }
        assertEquals(frozen.inventory, saved().inventory)
    }

    @Test
    fun invalidAndCancelledDraftsSaveNothingThenOpenOnlyTheFraction() {
        val log = stock()
        start(log)
        val before = inventory()
        details()
        split()
        for (invalid in listOf("0", "6", "6.001", "1.2345")) {
            quantity(invalid)
            node("split_confirm").performClick()
            rule.onNodeWithTag("error_quantity", useUnmergedTree = true).assertExists()
        }
        quantity("1,125")
        node("split_confirm").performClick()
        node("split_error_action").assertExists()
        node("split_open").performScrollTo().performClick()
        node("split_cancel").performClick()
        waitUntilGone(hasTestTag("split_dialog"))
        assertEquals(log, saved().changes)
        split()
        quantity("1,125")
        node("split_open").performScrollTo().performClick()
        node("split_confirm").performClick()
        waitFor(hasText("Undo"))
        val opened = saved().inventory
        val part = opened.batches.single { it.openedDate != null }
        val original = before.batch("b")!!
        assertEquals(original.copy(quantity = 4875), opened.batch("b"))
        assertEquals(original.copy(id = part.id, quantity = 1125, openedDate = today()), part)
        assertEquals(before.history, opened.history)
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(10_000) { inventory() == before }
        assertEquals(before, saved().inventory)
    }

    @Test
    fun rotationDoesNotApplyTheDraftToAReplacementWithTheSameId() {
        val log = stock()
        start(log)
        details()
        split()
        quantity("4")
        node("split_move_freezer").performScrollTo().performClick()
        val changed = log + Change("opened", 4, "other", ChangeBody.BatchOpened("b", today()))
        runBlocking { changeLog.replace(changed) }
        scenario!!.onActivity { ViewModelProvider(it)[FridgeViewModel::class.java].load() }
        scenario!!.recreate()
        waitFor(hasTestTag("split_changed"))
        node("split_confirm").assertDoesNotExist()
        node("split_close").performClick()
        split()
        node("field_quantity").assertTextContains("")
        node("split_open").assertDoesNotExist()
        node("split_cancel").performClick()
        assertEquals(changed, saved().changes)
    }

    @Test
    fun aChangedLogClosesTheOldDraftAndTheNextSplitUsesTheNewStock() {
        val log = stock()
        start(log)
        details()
        split()
        quantity("4")
        node("split_move_freezer").performScrollTo().performClick()
        val changed = log + Change("outside", 4, "other", ChangeBody.BatchUsed("b", 1000, today()))
        runBlocking { changeLog.replace(changed) }
        node("split_confirm").performClick()
        waitFor(hasTestTag("split_changed"))
        scenario!!.recreate()
        waitFor(hasTestTag("split_changed"))
        node("split_confirm").assertDoesNotExist()
        node("split_close").performClick()
        assertEquals(changed, saved().changes)
        node("food_list").performScrollToNode(hasTestTag("food_header"))
        waitFor(hasTestTag("food_header") and hasText("5 cups", substring = true))
        split()
        node("field_quantity").assertTextContains("")
        quantity("4")
        node("split_remainder").assertTextContains("1 cup", substring = true)
        node("split_move_freezer").performScrollTo().performClick()
        node("split_confirm").performClick()
        waitFor(hasText("4 cups of Stew moved to Freezer"))
        assertEquals(1000L, saved().inventory.batch("b")?.quantity)
    }
}
