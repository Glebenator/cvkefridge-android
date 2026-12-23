// Check how the app freezes and thaws food and shows the new dates.
package com.cvke.fridge

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.cvke.fridge.core.ExpirySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrozenFoodDeviceTest : DeviceTest() {
    private fun openFood(key: String, search: String) {
        rule.onNodeWithTag("tab_my_fridge").performClick()
        waitFor(hasTestTag("search_field"))
        rule.onNodeWithTag("area_${key.substringAfter('/')}").performClick()
        rule.onNodeWithTag("search_field").performTextInput(search)
        rule.onNodeWithTag("search_field").performImeAction()
        waitFor(hasTestTag("search_applied"))
        waitFor(hasTestTag("food_$key") and isEnabled())
        rule.onNodeWithTag("food_$key").performClick()
        waitFor(hasTestTag("food_screen"))
    }

    private fun showOnFood(matcher: SemanticsMatcher) {
        rule.onNodeWithTag("food_list").performScrollToNode(matcher)
    }

    private fun select(tag: String) {
        showOnFood(hasTestTag(tag))
        rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun inBatch(id: String, text: String) = hasAnyAncestor(hasTestTag("batch_$id")) and hasText(text, substring = true)

    private fun batch(id: String) = inventory().batches.single { it.id == id }

    private fun openEditForm(batchId: String) {
        showOnFood(hasTestTag("batch_menu_$batchId"))
        rule.onNodeWithTag("batch_menu_$batchId").performClick()
        rule.onNodeWithTag("menu_edit_batch").performClick()
        waitFor(hasTestTag("edit_batch_screen"))
    }

    @Test
    fun aBatchMovesToTheFreezerAndThenToTheFridgeAndUndoMovesItBack() {
        start(SampleInventory.changes(today()))
        openFood("sample-yoghurt/fridge", "yog")
        showOnFood(hasTestTag("batch_freeze_sample-batch-5"))
        rule.onNode(inBatch("sample-batch-5", "Expires in 2 days")).assertIsDisplayed()
        rule.onAllNodesWithTag("batch_thaw_sample-batch-5").assertCountEquals(0)

        select("batch_freeze_sample-batch-5")
        waitFor(hasText("Greek yoghurt moved to Freezer"))
        waitFor(inBatch("sample-batch-5", "Expires in 30 days, estimated for the freezer"))
        rule.onNode(inBatch("sample-batch-5", "Estimated date in the freezer:")).assertIsDisplayed()
        rule.onNode(inBatch("sample-batch-5", "Printed date:")).assertIsDisplayed()
        rule.onNode(inBatch("sample-batch-5", "Frozen ")).assertIsDisplayed()
        rule.onAllNodesWithTag("batch_freeze_sample-batch-5").assertCountEquals(0)
        rule.onAllNodesWithTag("later_expiry_1").assertCountEquals(0)
        assertEquals("freezer" to today(), batch("sample-batch-5").let { it.storageAreaId to it.frozenDate })
        assertEquals(ExpirySource.PRINTED, batch("sample-batch-5").expiry?.source)

        select("batch_thaw_sample-batch-5")
        waitFor(hasText("Greek yoghurt moved to Fridge"))
        waitFor(inBatch("sample-batch-5", "Expires tomorrow, estimated after thawing"))
        rule.onNode(inBatch("sample-batch-5", "Thawed ")).assertExists()
        rule.onAllNodesWithTag("batch_freeze_sample-batch-5").assertCountEquals(0)
        rule.onAllNodesWithTag("batch_thaw_sample-batch-5").assertCountEquals(0)
        showOnFood(hasTestTag("no_later_date_sample-batch-5"))
        rule.onNode(inBatch("sample-batch-5", "No later date: use thawed food in 1 day.")).assertIsDisplayed()
        assertEquals("fridge" to today(), batch("sample-batch-5").let { it.storageAreaId to it.thawedDate })
        assertEquals(today(), batch("sample-batch-5").frozenDate)

        rule.onNodeWithText("Undo").performClick()
        waitFor(inBatch("sample-batch-5", "Expires in 30 days, estimated for the freezer"))
        assertEquals("freezer" to null, batch("sample-batch-5").let { it.storageAreaId to it.thawedDate })
        assertEquals(today(), batch("sample-batch-5").frozenDate)
        assertEquals(emptyList<Any>(), inventory().rejected)
    }

    @Test
    fun aFrozenBatchOfAFoodWithNoTimeInTheFreezerHasADateAndThePersonCanChangeIt() {
        start(SampleInventory.changes(today()))
        val id = inventory().batches.single { it.productId == "sample-lasagne" }.id
        openFood("sample-lasagne/fridge", "lasag")
        select("batch_freeze_$id")
        waitFor(inBatch(id, "Expires in 30 days, estimated for the freezer"))
        rule.onNode(inBatch(id, "General estimate for frozen food: 1 month.")).assertExists()

        select("batch_change_date_$id")
        waitFor(hasTestTag("date_confirm"))
        rule.onNodeWithTag("date_confirm").performClick()
        waitFor(inBatch(id, "Your date"))
        rule.onAllNodesWithTag("batch_frozen_default_estimate_$id").assertCountEquals(0)
        assertEquals(ExpirySource.CHOSEN, batch(id).expiry?.source)
        assertEquals(today().plusDays(30), batch(id).expiry?.date)
        assertEquals("freezer" to null, batch(id).let { it.storageAreaId to it.frozenDate })
        rule.onNodeWithTag("batch_change_date_$id").assertExists()
        rule.onNodeWithTag("batch_thaw_$id").assertExists()

        rule.onNodeWithText("Undo").performClick()
        waitFor(inBatch(id, "Expires in 30 days, estimated for the freezer"))
        assertEquals(today(), batch(id).frozenDate)
        assertEquals(emptyList<Any>(), inventory().rejected)
    }

    @Test
    fun anExpiredBatchHasNoMoveToFreezerAndTheEditFormDoesNotMoveItToAFreezer() {
        start(SampleInventory.changes(today()))
        openFood("sample-chicken/fridge", "chick")
        showOnFood(hasTestTag("batch_menu_sample-batch-1"))
        rule.onNode(inBatch("sample-batch-1", "Expired yesterday")).assertIsDisplayed()
        rule.onAllNodesWithTag("batch_freeze_sample-batch-1").assertCountEquals(0)

        openEditForm("sample-batch-1")
        rule.onNodeWithTag("field_storage_area").performScrollTo().performClick()
        rule.onNodeWithTag("area_option_freezer").performClick()
        rule.onNodeWithTag("error_freeze").performScrollTo().assertTextContains("This food is past its date. Do not freeze it.")
        rule.onNodeWithTag("save").performClick()
        rule.onNodeWithTag("edit_batch_screen").assertIsDisplayed()
        assertEquals("fridge", batch("sample-batch-1").storageAreaId)
        assertNull(batch("sample-batch-1").frozenDate)
        assertEquals(emptyList<Any>(), inventory().rejected)
    }

    @Test
    fun theEditFormThawsABatchThatMovesOutOfTheFreezerAndRemovesTheThawedDate() {
        start(SampleInventory.changes(today()))
        val id = inventory().batches.single { it.productId == "sample-bread" }.id
        openFood("sample-bread/freezer", "sourd")
        rule.onNode(inBatch(id, "About 2 months, estimated")).assertIsDisplayed()

        openEditForm(id)
        rule.onNodeWithTag("field_storage_area").performScrollTo().performClick()
        rule.onNodeWithTag("area_option_fridge").performClick()
        rule.onNodeWithTag("freezer_move_note").performScrollTo().assertTextContains("today as the thaw date", substring = true)
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("food_screen"))
        waitFor(inBatch(id, "Expires tomorrow, estimated after thawing"))
        assertEquals("fridge" to today(), batch(id).let { it.storageAreaId to it.thawedDate })
        assertNull(batch(id).frozenDate)

        openEditForm(id)
        rule.onNodeWithTag("frozen_dates_remove").performScrollTo().performClick()
        rule.onAllNodesWithTag("frozen_dates").assertCountEquals(0)
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("food_screen"))
        waitFor(inBatch(id, "No date set"))
        assertNull(batch(id).expiry)
        assertNull(batch(id).thawedDate)
        assertEquals(emptyList<Any>(), inventory().rejected)
    }
}
