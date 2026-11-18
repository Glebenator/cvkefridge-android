package com.cvke.fridge

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.cvke.fridge.core.ExpirySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Frozen and thawed food (ADR 0016 in the cvkefridge repository), with the real change log on the device and the real
 * table of foods. Each test does what a person does, and then reads the screen and the replay of the change log.
 *
 * In the sample, the yoghurt (batch 5) is in the fridge and expires in 2 days, the chicken (batch 1) is in the fridge
 * and is expired, and the bread is in the freezer.
 */
class FrozenFoodDeviceTest : DeviceTest() {
    /** Opens the screen of a food from My Fridge. The search brings its card to the top of the list. */
    private fun openFood(key: String, search: String) {
        rule.onNodeWithTag("tab_my_fridge").performClick()
        // My Fridge starts with the food of the fridge. The key ends with the storage area of the food.
        rule.onNodeWithTag("area_${key.substringAfter('/')}").performClick()
        rule.onNodeWithTag("search_field").performTextInput(search)
        waitFor(hasTestTag("food_$key"))
        rule.onNodeWithTag("food_$key").performClick()
        waitFor(hasTestTag("food_screen"))
    }

    /** Scrolls the screen of the food to a node. The list makes a node only when it is near the screen. */
    private fun showOnFood(matcher: SemanticsMatcher) {
        rule.onNodeWithTag("food_list").performScrollToNode(matcher)
    }

    /**
     * Selects a button of a batch. The message of the action before it can be above the button on a small screen, and
     * a touch then does not get to the button. The click action of the button does.
     */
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
        rule.onNode(inBatch("sample-batch-5", "Expires in 2d")).assertIsDisplayed()
        // A batch that is not in a freezer has no "Move to fridge".
        rule.onAllNodesWithTag("batch_thaw_sample-batch-5").assertCountEquals(0)

        // One tap moves the batch to the freezer. Yogurt keeps 1 month in the freezer, so the date moves. The screen
        // says that it is an estimate, and keeps the printed date.
        select("batch_freeze_sample-batch-5")
        waitFor(hasText("Greek yoghurt moved to Freezer"))
        waitFor(inBatch("sample-batch-5", "Expires in 30d, estimated for the freezer"))
        rule.onNode(inBatch("sample-batch-5", "Estimated date in the freezer:")).assertIsDisplayed()
        rule.onNode(inBatch("sample-batch-5", "Printed date:")).assertIsDisplayed()
        rule.onNode(inBatch("sample-batch-5", "Frozen ")).assertIsDisplayed()
        rule.onAllNodesWithTag("batch_freeze_sample-batch-5").assertCountEquals(0)
        rule.onAllNodesWithTag("later_expiry_1").assertCountEquals(0)
        assertEquals("freezer" to today(), batch("sample-batch-5").let { it.storageAreaId to it.frozenDate })
        // The change has no effect on the printed date.
        assertEquals(ExpirySource.PRINTED, batch("sample-batch-5").expiry?.source)

        // One tap moves the batch out of the freezer. Thawed food is good for 1 day, and it does not go into a freezer
        // again.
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

        // "Undo" puts the batch in the freezer again, with its frozen date.
        rule.onNodeWithText("Undo").performClick()
        waitFor(inBatch("sample-batch-5", "Expires in 30d, estimated for the freezer"))
        assertEquals("freezer" to null, batch("sample-batch-5").let { it.storageAreaId to it.thawedDate })
        assertEquals(today(), batch("sample-batch-5").frozenDate)
        assertEquals(emptyList<Any>(), inventory().rejected)
    }

    @Test
    fun aFrozenBatchOfAFoodWithNoTimeInTheFreezerHasADateAndThePersonCanChangeIt() {
        start(SampleInventory.changes(today()))
        // The lasagne is leftovers with no food of the table, so the table has no time in the freezer for it.
        val id = inventory().batches.single { it.productId == "sample-lasagne" }.id
        openFood("sample-lasagne/fridge", "lasag")
        select("batch_freeze_$id")
        waitFor(inBatch(id, "Expires in 30d, estimated for the freezer"))
        rule.onNode(inBatch(id, "General estimate for frozen food: 1 month.")).assertExists()

        // "Change date" opens the date picker with the date of the batch. The date that the person confirms is "Your
        // date", and the batch stays in the freezer.
        select("batch_change_date_$id")
        waitFor(hasTestTag("date_confirm"))
        rule.onNodeWithTag("date_confirm").performClick()
        waitFor(inBatch(id, "Your date"))
        rule.onAllNodesWithTag("batch_frozen_default_estimate_$id").assertCountEquals(0)
        assertEquals(ExpirySource.CHOSEN, batch(id).expiry?.source)
        assertEquals(today().plusDays(30), batch(id).expiry?.date)
        assertEquals("freezer" to null, batch(id).let { it.storageAreaId to it.frozenDate })
        // The person can change the date again, and can move the batch to the fridge.
        rule.onNodeWithTag("batch_change_date_$id").assertExists()
        rule.onNodeWithTag("batch_thaw_$id").assertExists()

        rule.onNodeWithText("Undo").performClick()
        waitFor(inBatch(id, "Expires in 30d, estimated for the freezer"))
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

        // The edit form says why, and "Save" saves nothing.
        openEditForm("sample-batch-1")
        rule.onNodeWithTag("field_storage_area").performScrollTo().performClick()
        rule.onNodeWithTag("area_option_freezer").performClick()
        rule.onNodeWithTag("error_freeze").performScrollTo().assertTextContains("This batch is past its date. Don't freeze it.")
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
        rule.onNode(inBatch(id, "Expires in 70d, estimated")).assertIsDisplayed()

        // The form says what the move does. The batch gets the thawed date of today, and it has no frozen date: the
        // person added it to the freezer.
        openEditForm(id)
        rule.onNodeWithTag("field_storage_area").performScrollTo().performClick()
        rule.onNodeWithTag("area_option_fridge").performClick()
        rule.onNodeWithTag("freezer_move_note").performScrollTo().assertTextContains("thawed date of today", substring = true)
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("food_screen"))
        waitFor(inBatch(id, "Expires tomorrow, estimated after thawing"))
        assertEquals("fridge" to today(), batch(id).let { it.storageAreaId to it.thawedDate })
        assertNull(batch(id).frozenDate)

        // The move was a mistake: the form removes the thawed date, and the batch has its expiry date again.
        openEditForm(id)
        rule.onNodeWithTag("frozen_dates_remove").performScrollTo().performClick()
        rule.onAllNodesWithTag("frozen_dates").assertCountEquals(0)
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("food_screen"))
        waitFor(inBatch(id, "Expires in 70d, estimated"))
        assertNull(batch(id).thawedDate)
        assertEquals(emptyList<Any>(), inventory().rejected)
    }
}
