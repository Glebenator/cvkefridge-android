// Check that stock changes persist when the app restarts.
package com.cvke.fridge

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.espresso.Espresso
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.StorageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InventoryChangesDeviceTest : DeviceTest() {
    @Test
    fun aNewCustomAreaIsAvailableWhenReturningToTheDraft() {
        start(emptyList())
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").performTextInput("Soup base")
        rule.onNodeWithTag("field_storage_area").performScrollTo().performClick()
        rule.onNodeWithTag("area_manage").performScrollTo().performClick()
        waitFor(hasTestTag("storage_areas_screen"))
        rule.onNodeWithTag("add_area").performClick()
        rule.onNodeWithTag("field_area_name").performTextInput("Downstairs")
        rule.onNodeWithTag("kind_freezer").performScrollTo().performClick()
        rule.onNodeWithTag("area_save").performClick()
        waitUntilGone(hasTestTag("area_dialog"))
        val area = inventory().storageAreas.single { it.name == "Downstairs" }
        rule.onNodeWithTag("back").performClick()
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").assertTextContains("Soup base")
        rule.onNodeWithTag("field_storage_area").performScrollTo().performClick()
        rule.onNodeWithTag("area_option_${area.id}").performScrollTo()
            .assertTextContains("Freezer", substring = true).performClick()
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("total_items") and hasText("1"))
        assertEquals(area.id, inventory().batches.single().storageAreaId)
    }

    @Test
    fun pickingAUnitAndAreaKeepsTheQuantityAndSavesTheChoices() {
        start(emptyList())
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").performTextInput("Soup base")
        rule.onNodeWithTag("field_quantity").performScrollTo().performTextReplacement("1.25")
        rule.onNodeWithTag("field_unit").performScrollTo().performClick()
        rule.onNodeWithTag("unit_option_none").performScrollTo().performClick()
        rule.onNodeWithTag("field_unit").assertTextContains("No unit").performClick()
        rule.onNodeWithTag("unit_option_none").assertIsSelected()
        rule.onNodeWithTag("unit_option_l").performScrollTo().performClick()
        rule.onNodeWithTag("field_unit").assertTextContains("L")
        rule.onNodeWithTag("field_storage_area").performScrollTo().performClick()
        rule.onNodeWithTag("area_option_freezer").performClick()
        rule.onNodeWithTag("field_storage_area").assertTextContains("Freezer").performClick()
        rule.onNodeWithTag("area_option_freezer").assertIsSelected()
        rule.onNodeWithTag("area_close").performClick()
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("total_items") and hasText("1"))
        val result = inventory()
        assertEquals(MeasureUnit.L, result.products.single().unit)
        assertEquals(1_250L, result.batches.single().quantity)
        assertEquals("freezer", result.batches.single().storageAreaId)
    }

    @Test
    fun choosingAndDismissingACategoryKeepsTheDraft() {
        start(emptyList())
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").performTextInput("My special mix")
        rule.onNodeWithTag("field_category").performScrollTo().performClick()
        waitFor(hasTestTag("category_option_grains"))
        rule.onNodeWithTag("category_option_grains").performScrollTo().performClick()
        rule.onNodeWithTag("field_category").assertTextContains("Pasta, rice & grains").performClick()
        rule.onNodeWithTag("category_option_grains").assertIsSelected()
        rule.onNodeWithTag("category_close").performClick()
        rule.onNodeWithTag("field_name").assertTextContains("My special mix")
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("total_items") and hasText("1"))
        assertEquals(Category.GRAINS, inventory().products.single().category)
    }

    @Test
    fun aCancelledBarcodeScanKeepsTheDraftAndTheStepperKeepsFractions() {
        start(emptyList())
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("add_food_screen"))
        val quantity = rule.onNodeWithTag("field_quantity")
        quantity.performScrollTo().performTextReplacement("1.25")
        rule.onNodeWithTag("quantity_increase").performScrollTo().performClick()
        rule.onNodeWithTag("name_scan").performScrollTo().performClick()
        rule.onNodeWithTag("scan_cancel").performClick()
        rule.onNodeWithTag("field_name").performTextInput("Rice")
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("total_items") and hasText("1"))
        assertEquals(2250L, inventory().batches.single().quantity)
    }

    @Test
    fun aFoodThatIsAddedByHandIsOnMyFridgeAndOnHome() {
        start(emptyList())
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("add_food_screen"))

        rule.onNodeWithTag("field_name").performTextInput("Rice")
        rule.onNodeWithTag("field_expiry").assertTextContains("No date set")
        rule.onNodeWithTag("save_another").performClick()
        waitFor(hasText("Rice added"))
        waitUntilGone(hasTestTag("field_name") and hasText("Rice"))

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
        waitFor(hasTestTag("my_fridge_screen"))
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(hasText("Butter"))
        rule.onNodeWithText("Butter").assertIsDisplayed()
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(hasText("Rice"))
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

        rule.onNodeWithTag("field_storage_area").performScrollTo().performClick()
        rule.onNodeWithTag("area_option_freezer").performClick()
        rule.onNodeWithTag("field_name").performTextInput("Rice")
        rule.onNodeWithTag("save_another").performClick()
        waitFor(hasText("Rice added"))
        waitUntilGone(hasTestTag("field_name") and hasText("Rice"))
        rule.onNodeWithTag("field_storage_area").assertTextContains("Freezer")

        rule.onNodeWithTag("field_name").performTextInput("but")
        waitFor(hasTestTag("suggestion_food_fk-1"))
        rule.onNodeWithTag("suggestion_food_fk-1").performScrollTo().performClick()
        rule.onNodeWithTag("field_storage_area").assertTextContains("Fridge")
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

    @Test
    fun aSwipeAsksForTheAmountBeforeTakingTheEarliestDateAndUndoBringsItBack() {
        start(SampleInventory.changes(today()))
        val before = inventory().history
        rule.onNodeWithTag("tab_my_fridge").performClick()
        waitFor(hasTestTag("search_field"))
        rule.onNodeWithTag("search_field").performTextInput("Whole milk")
        rule.onNodeWithTag("search_field").performImeAction()
        waitFor(hasTestTag("search_applied"))
        val milk = hasTestTag("food_sample-milk/fridge") and isEnabled()
        waitFor(milk)
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(milk)
        rule.onNode(milk and hasText("3 l", substring = true)).assertIsDisplayed()

        rule.onNode(milk).performTouchInput { swipeRight() }
        waitFor(hasTestTag("take_dialog"))
        rule.onNode(hasText("Earliest date first.", substring = true)).assertIsDisplayed()
        assertEquals(before, inventory().history)
        rule.onNodeWithTag("field_quantity").assertTextContains("1")
        rule.onNodeWithTag("take_all").performClick()
        rule.onNodeWithTag("field_quantity").assertTextContains("3")
        rule.onNodeWithTag("take_half").performClick()
        rule.onNodeWithTag("field_quantity").assertTextContains("1.5")
        rule.onNodeWithTag("take_cancel").performClick()
        waitUntilGone(hasTestTag("take_dialog"))
        assertEquals(before, inventory().history)
        rule.onNode(milk).performTouchInput { swipeRight() }
        waitFor(hasTestTag("take_confirm"))
        rule.onNodeWithTag("take_confirm").performSemanticsAction(SemanticsActions.OnClick) { confirm ->
            confirm()
            confirm()
        }
        waitFor(hasText("1 l of Whole milk used"))
        waitFor(milk and hasText("2 l", substring = true))
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(milk)
        assertEquals(listOf(Outcome.USED), (inventory().history - before.toSet()).map { it.outcome })

        rule.onNodeWithText("Undo").performClick()
        waitFor(milk and hasText("3 l", substring = true))
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(milk)
        assertEquals(before, inventory().history)
    }

    @Test
    fun theMenuOfACardRecordsAQuantityAsThrownAway() {
        start(SampleInventory.changes(today()))
        val before = inventory().history.toSet()
        rule.onNodeWithTag("tab_my_fridge").performClick()
        waitFor(hasTestTag("search_field"))
        val cheddar = hasTestTag("food_sample-cheddar/fridge") and isEnabled()
        rule.onNodeWithTag("search_field").performTextInput("ched")
        rule.onNodeWithTag("search_field").performImeAction()
        waitFor(hasTestTag("search_applied"))
        waitFor(cheddar)
        rule.onNodeWithTag("food_menu_sample-cheddar/fridge").performClick()
        rule.onNodeWithTag("menu_thrown_away").performClick()
        waitFor(hasTestTag("take_dialog"))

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
        waitFor(hasTestTag("my_fridge_screen"))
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

        waitFor(hasText("6 pcs"))
        rule.onNode(hasAnyAncestor(hasTestTag("batch_sample-batch-5")) and hasText("Freezer", substring = true)).assertIsDisplayed()
        val batch = inventory().batches.single { it.id == "sample-batch-5" }
        assertEquals(6_000L to "freezer", batch.quantity to batch.storageAreaId)
        assertEquals(ExpirySource.PRINTED, batch.expiry?.source)
    }

    @Test
    fun aNoteIsAddedOnTheScreenOfTheFoodAndRemovedInTheEditForm() {
        start(SampleInventory.changes(today()))
        rule.onNodeWithTag("tab_my_fridge").performClick()
        waitFor(hasTestTag("my_fridge_screen"))
        val yoghurt = hasTestTag("food_sample-yoghurt/fridge")
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(yoghurt)
        rule.onNode(yoghurt).performClick()
        waitFor(hasTestTag("food_screen"))

        rule.onNodeWithTag("food_add_note").performScrollTo().performClick()
        rule.onNodeWithTag("food_note_field").performScrollTo().performTextInput("  For the cake  ")
        rule.onNodeWithTag("food_note_save").performScrollTo().performClick()

        waitFor(hasTestTag("food_note"))
        rule.onNodeWithTag("food_note").performScrollTo().assertTextContains("For the cake")
        assertEquals("For the cake", inventory().products.single { it.id == "sample-yoghurt" }.note)

        rule.onNodeWithTag("back").performClick()
        waitFor(hasTestTag("my_fridge_screen"))
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(yoghurt)
        rule.onNodeWithTag("food_note_sample-yoghurt/fridge", useUnmergedTree = true).assertTextContains("For the cake")

        rule.onNode(yoghurt).performClick()
        waitFor(hasTestTag("food_screen"))
        rule.onNodeWithTag("edit_food").performClick()
        waitFor(hasTestTag("edit_food_screen"))
        rule.onNodeWithTag("field_note").performScrollTo().performTextReplacement(" ")
        Espresso.closeSoftKeyboard()
        rule.onNodeWithTag("save").assertIsDisplayed().performClick()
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

        rule.onNodeWithTag("area_menu_sample-pantry").performClick()
        rule.onNodeWithTag("menu_delete_area").performClick()
        waitFor(hasTestTag("area_in_use"))
        rule.onNodeWithText("OK").performClick()
        waitUntilGone(hasTestTag("area_in_use"))

        rule.onNodeWithTag("back").performClick()
        waitFor(hasTestTag("my_fridge_screen"))
        rule.onNodeWithText("Cellar").performClick().assertIsSelected()
        waitFor(hasTestTag("no_items"))
        rule.onNodeWithText("No items yet").assertIsDisplayed()
    }
}
