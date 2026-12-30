package com.cvke.fridge

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.StorageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The screens that change the inventory, with the real change log on the device. Each test does what a person does,
 * and then reads the screen and the replay of the change log.
 */
class InventoryChangesDeviceTest : DeviceTest() {
    @Test
    fun aFoodThatIsAddedByHandIsOnMyFridgeAndOnHome() {
        start(emptyList())
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("add_food_screen"))

        // A name with no food in the table has no estimate. "Save and add another" keeps the form open.
        rule.onNodeWithTag("field_name").performTextInput("Rice")
        rule.onNodeWithTag("field_expiry").assertTextContains("No expiry date")
        rule.onNodeWithTag("save_another").performClick()
        waitFor(hasText("Rice added"))
        waitUntilGone(hasTestTag("field_name") and hasText("Rice"))

        // A food of the table gives its category and an estimated date. The date is not today.
        rule.onNodeWithTag("field_name").performTextInput("but")
        waitFor(hasTestTag("suggestion_food_fk-1"))
        rule.onNodeWithTag("suggestion_food_fk-1").performScrollTo().performClick()
        rule.onNodeWithTag("field_name").assertTextContains("Butter")
        rule.onNodeWithTag("field_category").assertTextContains("Dairy & eggs")
        rule.onNodeWithTag("field_expiry").assertTextContains("estimated", substring = true)
        rule.onNodeWithTag("field_quantity").performTextReplacement("2")
        rule.onNodeWithTag("field_note").performScrollTo().performTextInput("For the cake")
        rule.onNodeWithTag("save").performClick()

        waitFor(hasTestTag("total_items") and hasText("2"))
        rule.onNodeWithTag("tab_my_fridge").performClick()
        rule.onNodeWithText("Butter").assertIsDisplayed()
        rule.onNodeWithText("Rice").assertIsDisplayed()

        val inventory = inventory()
        val butter = inventory.products.single { it.name == "Butter" }
        val batch = inventory.batches.single { it.productId == butter.id }
        assertEquals("fk-1", butter.foodId)
        assertEquals("For the cake", butter.note)
        assertNull(inventory.products.single { it.name == "Rice" }.note)
        assertEquals(2_000L, batch.quantity)
        assertEquals(today(), batch.dateAdded)
        assertEquals(ExpirySource.ESTIMATED, batch.expiry?.source)
        assertNotEquals(today(), batch.expiry?.date)
        assertEquals(emptyList<Any>(), inventory.rejected)
    }

    @Test
    fun aFoodOfTheTableGoesToAnAreaOfItsUsualStorageKind() {
        start(emptyList())
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("add_food_screen"))

        // The person puts the first food in the freezer. The next form starts in the freezer.
        rule.onNodeWithTag("field_storage_area").performScrollTo().performClick()
        rule.onNodeWithTag("area_option_freezer").performClick()
        rule.onNodeWithTag("field_name").performTextInput("Rice")
        rule.onNodeWithTag("save_another").performClick()
        waitFor(hasText("Rice added"))
        waitUntilGone(hasTestTag("field_name") and hasText("Rice"))
        rule.onNodeWithTag("field_storage_area").assertTextContains("Freezer")

        // Butter is usually kept in the fridge.
        rule.onNodeWithTag("field_name").performTextInput("but")
        waitFor(hasTestTag("suggestion_food_fk-1"))
        rule.onNodeWithTag("suggestion_food_fk-1").performScrollTo().performClick()
        rule.onNodeWithTag("field_storage_area").assertTextContains("Fridge")
        // The storage tips have the general advice of the table of foods for butter, and no text of a package.
        rule.onNodeWithTag("storage_advice_general").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("General advice for Butter").assertIsDisplayed()
        rule.onNodeWithTag("storage_advice_fridge").assertTextContains("About 1 month.", substring = true)
        rule.onNodeWithTag("storage_advice_package").assertDoesNotExist()
        rule.onNodeWithTag("save").performClick()
        waitUntilGone(hasTestTag("add_food_screen"))

        val inventory = inventory()
        fun areaOf(name: String) = inventory.batches.single { it.productId == inventory.products.single { p -> p.name == name }.id }.storageAreaId
        assertEquals("freezer" to "fridge", areaOf("Rice") to areaOf("Butter"))
    }

    /**
     * A name that fits several forms of a food shows the forms below the name field ("Which one is it?"). No form is
     * selected in advance, and the form has no estimate until the person selects one.
     */
    @Test
    fun aNameThatFitsSeveralFormsShowsTheFormsAndThePersonSelectsOne() {
        start(emptyList())
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("add_food_screen"))

        // "Eggs" fits three forms of the eggs of the table: in the shell, raw whites and yolks, and hard boiled. The
        // keyboard is open and makes the visible part of the form small, so each node is scrolled into view before the
        // test looks at it or taps it.
        rule.onNodeWithTag("field_name").performTextInput("Eggs")
        waitFor(hasTestTag("food_forms"))
        rule.onNodeWithText("Which one is it?").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("food_form_fk-21").performScrollTo().assertIsNotSelected()
        rule.onNodeWithTag("food_form_fk-22").performScrollTo().assertIsNotSelected()
        rule.onNodeWithTag("food_form_fk-23").performScrollTo().assertIsNotSelected()
        rule.onNodeWithTag("field_category").performScrollTo().assertTextContains("Other")
        rule.onNodeWithTag("field_expiry").performScrollTo().assertTextContains("No expiry date")
        // A form is not in the suggestions a second time.
        rule.onNodeWithTag("suggestion_food_fk-21").assertDoesNotExist()

        // The person selects the eggs in the shell. The name stays, and the food gives the estimated date.
        rule.onNodeWithTag("food_form_fk-21").performScrollTo().performClick()
        rule.onNodeWithTag("food_form_fk-21").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("food_form_fk-23").performScrollTo().assertIsNotSelected()
        rule.onNodeWithTag("field_name").performScrollTo().assertTextContains("Eggs")
        rule.onNodeWithTag("field_category").performScrollTo().assertTextContains("Dairy & eggs")
        rule.onNodeWithTag("field_expiry").performScrollTo().assertTextContains("estimated", substring = true)
        // A second tap removes the choice: no food, no estimate, and the category of before the choice. A tap on a
        // different form selects that form.
        rule.onNodeWithTag("food_form_fk-21").performScrollTo().performClick()
        rule.onNodeWithTag("food_form_fk-21").performScrollTo().assertIsNotSelected()
        rule.onNodeWithTag("field_category").performScrollTo().assertTextContains("Other")
        rule.onNodeWithTag("field_expiry").performScrollTo().assertTextContains("No expiry date")
        rule.onNodeWithTag("food_form_fk-23").performScrollTo().performClick()
        rule.onNodeWithTag("food_form_fk-23").performScrollTo().assertIsSelected()
        // The button "Save" is in the bottom bar, which does not scroll.
        rule.onNodeWithTag("save").performClick()
        waitUntilGone(hasTestTag("add_food_screen"))

        assertEquals("fk-23", inventory().products.single { it.name == "Eggs" }.foodId)
    }

    @Test
    fun aSwipeRecordsTheOldestBatchAsUsedAndUndoBringsItBack() {
        start(SampleInventory.changes(today()))
        // The sample has a history. The test reads only the entries that it makes.
        val before = inventory().history
        rule.onNodeWithTag("tab_my_fridge").performClick()
        val milk = hasTestTag("food_sample-milk/fridge")
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(milk)
        rule.onNode(milk and hasText("3 l", substring = true)).assertIsDisplayed()

        // The oldest batch of the milk has 1 l.
        rule.onNode(milk).performTouchInput { swipeRight() }
        waitFor(hasText("1 l of Whole milk used"))
        // The card of the milk has a later date now, so it goes down in the list. On a small screen it is then
        // below the visible part, and a list does not make the cards that it does not show.
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(milk)
        waitFor(milk and hasText("2 l", substring = true))
        assertEquals(listOf(Outcome.USED), (inventory().history - before.toSet()).map { it.outcome })

        rule.onNodeWithText("Undo").performClick()
        // The card goes up again to its first place.
        rule.waitForIdle()
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(milk)
        waitFor(milk and hasText("3 l", substring = true))
        assertEquals(before, inventory().history)
    }

    @Test
    fun theMenuOfACardRecordsAQuantityAsThrownAway() {
        start(SampleInventory.changes(today()))
        val before = inventory().history.toSet()
        rule.onNodeWithTag("tab_my_fridge").performClick()
        val cheddar = hasTestTag("food_sample-cheddar/fridge")
        // The search brings the card to the top of the list, clear of the button that adds food.
        rule.onNodeWithTag("search_field").performTextInput("ched")
        waitFor(cheddar)
        rule.onNodeWithTag("food_menu_sample-cheddar/fridge").performClick()
        rule.onNodeWithTag("menu_thrown_away").performClick()
        waitFor(hasTestTag("take_dialog"))

        // The dialog does not take more than the food has.
        rule.onNodeWithTag("field_quantity").performTextReplacement("400")
        rule.onNodeWithTag("take_confirm").performClick()
        rule.onNodeWithText("You have only 350 g.").assertIsDisplayed()
        rule.onNodeWithTag("field_quantity").performTextReplacement("100")
        rule.onNodeWithTag("take_confirm").performClick()

        waitFor(hasText("100 g of Cheddar thrown away"))
        waitFor(cheddar and hasText("250 g", substring = true))
        val entry = (inventory().history - before).single()
        assertEquals(Outcome.THROWN_AWAY to 100_000L, entry.outcome to entry.quantity)
    }

    @Test
    fun aBatchGetsANewQuantityAndANewStorageArea() {
        start(SampleInventory.changes(today()))
        rule.onNodeWithTag("tab_my_fridge").performClick()
        val yoghurt = hasTestTag("food_sample-yoghurt/fridge")
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(yoghurt)
        rule.onNode(yoghurt).performClick()
        waitFor(hasTestTag("food_screen"))
        rule.onNodeWithText("4 pcs").assertIsDisplayed()

        rule.onNodeWithTag("batch_menu_sample-batch-5").performClick()
        rule.onNodeWithTag("menu_edit_batch").performClick()
        waitFor(hasTestTag("edit_batch_screen"))
        rule.onNodeWithTag("field_quantity").performTextReplacement("6")
        rule.onNodeWithTag("field_storage_area").performClick()
        rule.onNodeWithTag("area_option_freezer").performClick()
        rule.onNodeWithTag("save").performClick()

        // The form closes, and the screen of the food shows the batch with its new values.
        waitFor(hasText("6 pcs"))
        // The card of the batch says "Freezer". The storage tips of the yoghurt have that word also.
        rule.onNode(hasAnyAncestor(hasTestTag("batch_sample-batch-5")) and hasText("Freezer", substring = true)).assertIsDisplayed()
        val batch = inventory().batches.single { it.id == "sample-batch-5" }
        assertEquals(6_000L to "freezer", batch.quantity to batch.storageAreaId)
        // The printed date of the batch stays.
        assertEquals(ExpirySource.PRINTED, batch.expiry?.source)
    }

    @Test
    fun aNoteIsAddedOnTheScreenOfTheFoodAndRemovedInTheEditForm() {
        start(SampleInventory.changes(today()))
        rule.onNodeWithTag("tab_my_fridge").performClick()
        val yoghurt = hasTestTag("food_sample-yoghurt/fridge")
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(yoghurt)
        rule.onNode(yoghurt).performClick()
        waitFor(hasTestTag("food_screen"))

        // On a small screen the keyboard can cover the buttons below the field, so the test scrolls to each one.
        rule.onNodeWithTag("food_add_note").performScrollTo().performClick()
        rule.onNodeWithTag("food_note_field").performScrollTo().performTextInput("  For the cake  ")
        rule.onNodeWithTag("food_note_save").performScrollTo().performClick()

        // The screen shows the note, and the change log has it without the spaces at the ends.
        waitFor(hasTestTag("food_note"))
        rule.onNodeWithTag("food_note").performScrollTo().assertTextContains("For the cake")
        assertEquals("For the cake", inventory().products.single { it.id == "sample-yoghurt" }.note)

        // The card on My Fridge shows the note.
        rule.onNodeWithTag("back").performClick()
        waitFor(hasTestTag("my_fridge_screen"))
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(yoghurt)
        rule.onNodeWithTag("food_note_sample-yoghurt/fridge", useUnmergedTree = true).assertTextContains("For the cake")

        // An empty note in the edit form removes the note.
        rule.onNode(yoghurt).performClick()
        waitFor(hasTestTag("food_screen"))
        rule.onNodeWithTag("edit_food").performClick()
        waitFor(hasTestTag("edit_food_screen"))
        rule.onNodeWithTag("field_note").performScrollTo().performTextReplacement(" ")
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("food_add_note"))
        assertEquals(null, inventory().products.single { it.id == "sample-yoghurt" }.note)
    }

    @Test
    fun aNewStorageAreaHasATabOnMyFridge() {
        start(SampleInventory.changes(today()))
        rule.onNodeWithTag("tab_my_fridge").performClick()
        rule.onNodeWithTag("my_fridge_menu").performClick()
        rule.onNodeWithTag("menu_storage_areas").performClick()
        waitFor(hasTestTag("storage_areas_screen"))

        // The name of another storage area is not accepted. Case has no effect.
        rule.onNodeWithTag("add_area").performClick()
        rule.onNodeWithTag("field_area_name").performTextInput("pantry")
        rule.onNodeWithTag("area_save").performClick()
        rule.onNodeWithTag("error_area_name", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("field_area_name").performTextReplacement("Cellar")
        rule.onNodeWithTag("kind_fridge").performClick()
        rule.onNodeWithTag("area_save").performClick()
        waitUntilGone(hasTestTag("area_dialog"))
        waitFor(hasText("Cellar"))
        assertEquals(StorageKind.FRIDGE, inventory().storageAreas.single { it.name == "Cellar" }.kind)

        // A storage area with food cannot be deleted. The screen says why.
        rule.onNodeWithTag("area_menu_sample-pantry").performClick()
        rule.onNodeWithTag("menu_delete_area").performClick()
        waitFor(hasTestTag("area_in_use"))
        rule.onNodeWithText("OK").performClick()
        waitUntilGone(hasTestTag("area_in_use"))

        rule.onNodeWithTag("back").performClick()
        waitFor(hasTestTag("my_fridge_screen"))
        rule.onNodeWithText("Cellar").performClick().assertIsSelected()
        rule.onNodeWithText("No items yet").assertIsDisplayed()
    }
}
