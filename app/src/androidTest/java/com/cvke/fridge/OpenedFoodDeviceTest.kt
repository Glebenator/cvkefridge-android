package com.cvke.fridge

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Opened food, the date type, the later-date offer, and the before-date tips (ADR 0013, ADR 0014, and ADR 0015 in the
 * cvkefridge repository), with the real change log on the device, the real table of foods, and the real table of the
 * tips. Each test does what a person does, and then reads the screen and the replay of the change log.
 *
 * In the sample, the cheddar (batch 9) and the yoghurt (batch 5) are check foods, the chicken (batch 1) is a strict
 * food, one batch of the milk (batch 3) has a use-by date, and the orange juice (batch 7) is opened.
 */
class OpenedFoodDeviceTest : DeviceTest() {
    /** Opens the screen of a food from My Fridge. The search brings its card to the top of the list. */
    private fun openFood(key: String, search: String) {
        rule.onNodeWithTag("tab_my_fridge").performClick()
        rule.onNodeWithTag("search_field").performTextInput(search)
        waitFor(hasTestTag("food_$key"))
        rule.onNodeWithTag("food_$key").performClick()
        waitFor(hasTestTag("food_screen"))
    }

    /** Scrolls the screen of the food to a node. The list makes a node only when it is near the screen. */
    private fun showOnFood(matcher: SemanticsMatcher) {
        rule.onNodeWithTag("food_list").performScrollToNode(matcher)
    }

    private fun inBatch(id: String, text: String) = hasAnyAncestor(hasTestTag("batch_$id")) and hasText(text, substring = true)

    private fun batch(id: String) = inventory().batches.single { it.id == id }

    @Test
    fun aBatchIsRecordedAsOpenedTodayAndUndoRemovesTheOpenedDate() {
        start(SampleInventory.changes(today()))
        openFood("sample-cheddar/fridge", "ched")
        showOnFood(hasTestTag("batch_open_sample-batch-9"))
        rule.onNode(inBatch("sample-batch-9", "Expires in 40d")).assertIsDisplayed()

        // One tap records the opened date. Hard cheese keeps 3 weeks in the fridge after that, which is before the
        // printed date, so the date moves. The screen says that it is an estimate, and keeps the printed date.
        rule.onNodeWithTag("batch_open_sample-batch-9").performClick()
        waitFor(hasText("Cheddar recorded as opened"))
        waitFor(inBatch("sample-batch-9", "Expires in 21d, estimated after opening"))
        rule.onNode(inBatch("sample-batch-9", "Estimated date after opening:")).assertIsDisplayed()
        rule.onNode(inBatch("sample-batch-9", "Printed date:")).assertIsDisplayed()
        rule.onNode(inBatch("sample-batch-9", "Opened ")).assertIsDisplayed()
        rule.onAllNodesWithTag("batch_open_sample-batch-9").assertCountEquals(0)
        assertEquals(today(), batch("sample-batch-9").openedDate)
        // The change has no effect on the printed date.
        assertEquals(ExpiryDate(checkNotNull(today().plusDays(40)), ExpirySource.PRINTED), batch("sample-batch-9").expiry)

        rule.onNodeWithText("Undo").performClick()
        waitFor(inBatch("sample-batch-9", "Expires in 40d"))
        waitFor(hasTestTag("batch_open_sample-batch-9"))
        assertNull(batch("sample-batch-9").openedDate)
        assertEquals(emptyList<Any>(), inventory().rejected)
    }

    @Test
    fun aUseOfAPartRecordsTheRestAsOpenedWhenThePersonSelectsIt() {
        start(SampleInventory.changes(today()))
        openFood("sample-cheddar/fridge", "ched")
        rule.onNodeWithTag("food_list").performScrollToNode(hasTestTag("food_used"))
        rule.onNodeWithTag("food_used").performClick()
        waitFor(hasTestTag("take_dialog"))

        // The dialog starts with all of the batch. Then no part stays, and there is nothing to open.
        rule.onAllNodesWithTag("take_open_rest").assertCountEquals(0)
        rule.onNodeWithTag("field_quantity").performTextReplacement("100")
        waitFor(hasTestTag("take_open_rest"))
        rule.onNodeWithTag("take_open_rest").performClick()
        rule.onNodeWithTag("take_confirm").performClick()

        waitFor(hasText("100 g of Cheddar used"))
        waitFor(inBatch("sample-batch-9", "estimated after opening"))
        assertEquals(250_000L to today(), batch("sample-batch-9").let { it.quantity to it.openedDate })

        // "Undo" brings back the quantity and removes the opened date.
        rule.onNodeWithText("Undo").performClick()
        waitFor(inBatch("sample-batch-9", "Expires in 40d"))
        assertEquals(350_000L to null, batch("sample-batch-9").let { it.quantity to it.openedDate })
    }

    @Test
    fun aCheckFoodHasStillGoodAndTheNewDateIsYourDateWithUndo() {
        start(SampleInventory.changes(today()))
        openFood("sample-yoghurt/fridge", "yog")
        showOnFood(hasTestTag("later_expiry_1"))
        rule.onNode(inBatch("sample-batch-5", "Expires in 2d")).assertIsDisplayed()

        rule.onNodeWithTag("later_expiry_1").performClick()
        waitFor(inBatch("sample-batch-5", "Expires in 3d"))
        // The new date is not from the package, and the screen does not say so. A chosen date has no date type.
        rule.onNode(inBatch("sample-batch-5", "Your date")).assertIsDisplayed()
        assertEquals(ExpiryDate(checkNotNull(today().plusDays(3)), ExpirySource.CHOSEN), batch("sample-batch-5").expiry)

        rule.onNodeWithText("Undo").performClick()
        waitFor(inBatch("sample-batch-5", "Expires in 2d"))
        assertEquals(ExpirySource.PRINTED, batch("sample-batch-5").expiry?.source)
    }

    @Test
    fun aStrictFoodAndAUseByDateHaveNoStillGoodAndTheScreenSaysWhy() {
        start(SampleInventory.changes(today()))

        // Chicken is a strict food. Its batch is expired: the line has "Thrown away", which opens the dialog.
        openFood("sample-chicken/fridge", "chick")
        showOnFood(hasTestTag("no_later_date_sample-batch-1"))
        rule.onNode(inBatch("sample-batch-1", "No later date for this kind of food.")).assertIsDisplayed()
        rule.onAllNodesWithTag("later_expiry_1").assertCountEquals(0)
        rule.onAllNodesWithTag("later_expiry_other").assertCountEquals(0)
        rule.onNodeWithTag("no_later_date_thrown_away").performClick()
        waitFor(hasTestTag("take_dialog"))
        rule.onNodeWithText("How much was thrown away?").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        waitUntilGone(hasTestTag("take_dialog"))
        rule.onNodeWithTag("back").performClick()
        waitFor(hasTestTag("my_fridge_screen"))

        // The oldest batch of the milk expires tomorrow, and its printed date is a use-by date. It is not expired, so
        // the line has no "Thrown away".
        rule.onNodeWithTag("search_clear").performClick()
        openFood("sample-milk/fridge", "milk")
        showOnFood(hasTestTag("no_later_date_sample-batch-3"))
        rule.onNode(inBatch("sample-batch-3", "Printed date, use by:")).assertExists()
        rule.onNode(inBatch("sample-batch-3", "No later date: this batch has a use-by date.")).assertIsDisplayed()
        rule.onAllNodesWithTag("later_expiry_1").assertCountEquals(0)
        rule.onAllNodesWithTag("no_later_date_thrown_away").assertCountEquals(0)
        assertEquals(DateType.USE_BY, batch("sample-batch-3").dateType)
    }

    @Test
    fun theEditFormSavesTheDateTypeAndRemovesTheOpenedDate() {
        start(SampleInventory.changes(today()))

        // The yoghurt has a printed date with no date type. The person says that the package says "Best before".
        openFood("sample-yoghurt/fridge", "yog")
        showOnFood(hasTestTag("batch_menu_sample-batch-5"))
        rule.onNodeWithTag("batch_menu_sample-batch-5").performClick()
        rule.onNodeWithTag("menu_edit_batch").performClick()
        waitFor(hasTestTag("edit_batch_screen"))
        rule.onNodeWithTag("date_type_unknown").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("date_type_bestBefore").performScrollTo().performClick().assertIsSelected()
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("food_screen"))
        waitFor(inBatch("sample-batch-5", "Printed date, best before:"))
        assertEquals(DateType.BEST_BEFORE, batch("sample-batch-5").dateType)
        rule.onNodeWithTag("back").performClick()
        waitFor(hasTestTag("my_fridge_screen"))

        // The orange juice is opened, and its date comes from the opened date. It has no "Still good?" for that date.
        // "Not opened" in the edit form removes the opened date, and the printed date is the date again.
        rule.onNodeWithTag("search_clear").performClick()
        openFood("sample-juice/fridge", "juice")
        showOnFood(hasTestTag("batch_menu_sample-batch-7"))
        rule.onNode(inBatch("sample-batch-7", "Expires in 3d, estimated after opening")).assertIsDisplayed()
        rule.onNodeWithTag("batch_menu_sample-batch-7").performClick()
        rule.onNodeWithTag("menu_edit_batch").performClick()
        waitFor(hasTestTag("edit_batch_screen"))
        rule.onNodeWithTag("field_opened_date").performScrollTo().assertTextContains("after opening: 7 days", substring = true)
        rule.onNodeWithTag("opened_none").performScrollTo().performClick()
        rule.onNodeWithTag("field_opened_date").performScrollTo().assertTextContains("Not opened")
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("food_screen"))
        waitFor(inBatch("sample-batch-7", "Expires in 5d"))
        waitFor(hasTestTag("batch_open_sample-batch-7"))
        assertNull(batch("sample-batch-7").openedDate)
        assertEquals(emptyList<Any>(), inventory().rejected)
    }

    @Test
    fun aTipShowsForAnExpiringBatchAndNotForAnExpiredBatch() {
        fun added(id: String, product: String, expires: Int) = ChangeBody.BatchAdded(
            Batch(id, product, 500_000, "fridge", checkNotNull(today().plusDays(-2)), ExpiryDate(checkNotNull(today().plusDays(expires)), ExpirySource.ESTIMATED)),
        )
        // The two foods are raw chicken of the table of foods. One has only an expired batch. The other has an expired
        // batch and two expiring batches, which give the same tips.
        start(
            listOf(
                ChangeBody.ProductSaved(Product("test-breast", "Chicken breast", Category.MEAT, MeasureUnit.G, null, "fk-117")),
                ChangeBody.ProductSaved(Product("test-thighs", "Chicken thighs", Category.MEAT, MeasureUnit.G, null, "fk-118")),
                added("breast-expired", "test-breast", -1),
                added("thighs-expired", "test-thighs", -1),
                added("thighs-today", "test-thighs", 0),
                added("thighs-tomorrow", "test-thighs", 1),
            ).mapIndexed { index, body -> Change("test-change-$index", index.toLong(), "test", body) },
        )

        openFood("test-thighs/fridge", "thighs")
        showOnFood(hasTestTag("before_date_tips"))
        rule.onNodeWithText("Before the date").assertIsDisplayed()
        // Each tip is on the screen one time, with the words of the table and the name of its source.
        showOnFood(hasTestTag("before_date_tip_freeze-by-the-date"))
        rule.onAllNodesWithTag("before_date_tip_freeze-by-the-date").assertCountEquals(1)
        rule.onNodeWithTag("before_date_tip_freeze-by-the-date")
            .assertTextContains("You can freeze food right up until midnight on the ‘use by’ date printed on the label.")
            .assertTextContains("Source: Food Standards Agency: How to chill, freeze and defrost food safely")
        showOnFood(hasTestTag("before_date_tip_cook-by-the-date"))
        rule.onAllNodesWithTag("before_date_tip_cook-by-the-date").assertCountEquals(1)
        rule.onNodeWithTag("before_date_tip_cook-by-the-date")
            .assertTextContains("Source: GOV.UK: Understanding food labelling, Best before and use-by dates")
        // The statement that the licence of the sources asks for.
        showOnFood(hasTestTag("before_date_tips_attribution"))
        rule.onNodeWithTag("before_date_tips_attribution")
            .assertTextContains("Contains public sector information licensed under the Open Government Licence v3.0.")
        rule.onNodeWithTag("back").performClick()
        waitFor(hasTestTag("my_fridge_screen"))

        // The food with only an expired batch has no tip. It has the reason for no later date.
        rule.onNodeWithTag("search_clear").performClick()
        openFood("test-breast/fridge", "breast")
        // The card of the tips is between "Add a batch" and the storage tips.
        showOnFood(hasTestTag("add_batch"))
        showOnFood(hasTestTag("storage_advice"))
        rule.onAllNodesWithTag("before_date_tips").assertCountEquals(0)
        rule.onAllNodesWithText("Before the date").assertCountEquals(0)
        showOnFood(hasTestTag("no_later_date_breast-expired"))
        rule.onNode(inBatch("breast-expired", "No later date for this kind of food.")).assertIsDisplayed()
    }
}
