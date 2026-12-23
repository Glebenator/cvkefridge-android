// Check stock lists and navigation between inventory screens.
package com.cvke.fridge

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import org.junit.Test

class InventoryScreensDeviceTest : DeviceTest() {
    @Test
    fun anEmptyInventoryShowsZeroOnHomeAndNoCardOnMyFridge() {
        start(emptyList())
        rule.onNodeWithText("CVKE Fridge").assertIsDisplayed()
        rule.onNode(hasTestTag("total_items") and hasText("0")).assertIsDisplayed()
        rule.onNodeWithTag("no_items").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithTag("sample_note").assertCountEquals(0)

        rule.onNodeWithTag("tab_my_fridge").performClick()
        waitFor(hasTestTag("my_fridge_screen"))
        rule.onNodeWithTag("my_fridge_screen").assertIsDisplayed()
        rule.onNodeWithText("No items yet").assertIsDisplayed()

        rule.onNodeWithTag("tab_home").performClick()
        rule.onNodeWithTag("about_button").performScrollTo().performClick()
        rule.onNodeWithTag("about").assertIsDisplayed()
        rule.onNodeWithText("Made by").assertIsDisplayed()
        rule.onNodeWithContentDescription("cvke").assertIsDisplayed()
    }

    @Test
    fun homeShowsTheTotalsAndTheBatchesThatNeedAttention() {
        start(SampleInventory.changes(today()))
        rule.onNodeWithTag("attention_sample-batch-1").assertIsDisplayed()
        rule.onNodeWithTag("sample_note").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("about_button").performScrollTo()
        rule.onNode(hasTestTag("total_items") and hasText("12")).assertIsDisplayed()
        rule.onNode(hasTestTag("metric_expiring") and hasText("3")).assertIsDisplayed()
        rule.onNode(hasTestTag("metric_expired") and hasText("1")).assertIsDisplayed()

        rule.onNodeWithText("Check first").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("attention_list").performScrollTo()
        rule.onNode(
            hasTestTag("attention_sample-batch-1") and hasText("Chicken thighs") and hasText("Expired yesterday, estimated"),
        ).performScrollTo().assertIsDisplayed()
        rule.onNode(hasTestTag("attention_sample-batch-5") and hasText("Expires in 2 days")).performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithTag("attention_sample-batch-6").assertCountEquals(0)

        rule.onNodeWithTag("metric_expiring").performScrollTo().performClick()
        waitFor(hasTestTag("food_sample-spinach/fridge") and isEnabled())
        rule.onNodeWithTag("my_fridge_screen").assertIsDisplayed()
        rule.onNodeWithTag("area_all").assertIsSelected()
        rule.onNodeWithTag("filter_expiring").assertIsSelected()
        rule.onNodeWithTag("filter_expired").assertIsNotSelected()
        rule.onNodeWithText("Baby spinach").assertIsDisplayed()
        rule.onAllNodesWithTag("food_sample-chicken/fridge").assertCountEquals(0)

        rule.onNodeWithTag("tab_my_fridge").performClick()
        waitFor(hasTestTag("food_sample-chicken/fridge") and isEnabled())
        rule.onNodeWithTag("area_fridge").assertIsSelected()
        rule.onNodeWithTag("filter_expiring").assertIsNotSelected()
        rule.onNodeWithText("Chicken thighs").assertIsDisplayed()

        rule.onNodeWithTag("tab_home").performClick()
        rule.onNodeWithTag("attention_list").performScrollTo()
        rule.onNode(hasTestTag("view_all") and hasText("See all 4")).performScrollTo().performClick()
        waitFor(hasTestTag("food_sample-chicken/fridge") and isEnabled())
        rule.onNodeWithTag("my_fridge_screen").assertIsDisplayed()
        rule.onNodeWithTag("filter_expiring").assertIsSelected()
        rule.onNodeWithTag("filter_expired").assertIsSelected()
        rule.onNodeWithText("Chicken thighs").assertIsDisplayed()
        rule.onAllNodesWithTag("food_sample-cheddar/fridge").assertCountEquals(0)
    }

    @Test
    fun aSearchFromTheDefaultTabFindsPeasInTheFreezerAndKeepsAnExplicitChoice() {
        start(SampleInventory.changes(today()))
        rule.onNodeWithTag("tab_my_fridge").performClick()
        waitFor(hasTestTag("search_field") and hasContentDescription("Search all areas"))
        rule.onNodeWithTag("search_field").performTextInput("peas")
        rule.onNodeWithTag("search_field").performImeAction()
        val peas = hasTestTag("food_sample-peas/freezer") and hasText("Freezer", substring = true) and isEnabled()
        waitFor(peas)
        rule.onNodeWithTag("area_all").assertIsSelected()
        checkNotNull(scenario).recreate()
        waitFor(peas)
        rule.onNodeWithTag("search_clear").performClick()
        rule.onNodeWithTag("area_fridge").assertIsSelected().performClick()
        rule.onNodeWithTag("search_field").performTextInput("peas")
        rule.onNodeWithTag("search_field").performImeAction()
        waitFor(hasTestTag("search_everywhere"))
        rule.onNodeWithTag("search_everywhere").performScrollTo().performClick()
        waitFor(peas)
        rule.onNodeWithTag("search_clear").performClick()
        rule.onNodeWithTag("area_all").assertIsSelected()
    }

    @Test
    fun myFridgeFiltersSearchesAndSorts() {
        start(SampleInventory.changes(today()))
        rule.onNodeWithTag("tab_my_fridge").performClick()
        waitFor(hasTestTag("my_fridge_screen"))
        rule.onNodeWithTag("area_fridge").assertIsSelected()
        rule.onNodeWithTag("area_all").performClick()
        val list = rule.onNodeWithTag("my_fridge_screen")

        waitFor(hasTestTag("food_sample-chicken/fridge") and isEnabled())
        list.performScrollToNode(hasTestTag("food_sample-milk/fridge"))
        rule.onNode(hasTestTag("food_sample-milk/fridge") and hasText("2 expiry dates")).assertIsDisplayed()

        list.performScrollToNode(hasTestTag("search_field"))
        rule.onNodeWithTag("search_field").performTextInput("ket")
        rule.onNodeWithTag("search_field").performImeAction()
        waitFor(hasTestTag("search_applied"))
        waitFor(hasText("Tomato ketchup") and isEnabled())
        rule.onNodeWithText("Tomato ketchup").assertIsDisplayed()
        rule.onAllNodesWithTag("food_sample-milk/fridge").assertCountEquals(0)

        rule.onNodeWithTag("area_freezer").performClick().assertIsSelected()
        waitFor(hasTestTag("list_no_match"))
        rule.onNodeWithText("No matching items").assertIsDisplayed()
        rule.onAllNodesWithTag("filter_clear").assertCountEquals(0)
        rule.onNodeWithTag("search_clear").performClick()
        waitFor(hasTestTag("search_applied"))
        waitFor(hasText("Sourdough bread") and isEnabled())
        list.performScrollToNode(hasText("Garden peas"))
        rule.onNodeWithText("Garden peas").assertIsDisplayed()
        list.performScrollToNode(hasText("Sourdough bread"))
        rule.onNodeWithText("Sourdough bread").assertIsDisplayed()

        list.performScrollToNode(hasTestTag("filter_category"))
        rule.onNodeWithTag("filter_category").assertIsDisplayed().performClick()
        rule.onNode(hasTestTag("category_all") and hasContentDescription("All categories, 2 items")).assertIsDisplayed()
        rule.onAllNodesWithTag("category_dairy").assertCountEquals(0)
        rule.onNodeWithTag("category_bakery").performClick()
        waitFor(hasTestTag("filter_category") and hasText("Bakery"))
        rule.onNode(hasTestTag("filter_category") and hasText("Bakery")).assertIsSelected()
        rule.onNodeWithText("Sourdough bread").assertIsDisplayed()
        rule.onAllNodesWithTag("food_sample-peas/freezer").assertCountEquals(0)

        rule.onNode(hasTestTag("filter_expired") and hasContentDescription("Freshness: Expired, 0 items") and hasText("Expired"))
            .performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
        waitFor(hasTestTag("list_no_match"))
        rule.onNodeWithText("No matching items").assertIsDisplayed()
        rule.onNodeWithTag("filter_clear").performScrollTo().performClick()
        waitFor(hasText("Sourdough bread") and isEnabled())
        rule.onNodeWithTag("filter_expired").assertIsNotSelected()
        rule.onNode(
            hasTestTag("filter_category") and hasText("Filters") and
                hasContentDescription("Filters. Category: All categories. Includes Estimated.")
        ).assertIsNotSelected()
        list.performScrollToNode(hasText("Garden peas"))
        rule.onNodeWithText("Garden peas").assertIsDisplayed()

        rule.onNodeWithTag("area_all").performClick().assertIsSelected()
        list.performScrollToNode(hasTestTag("filter_expired"))
        rule.onNodeWithTag("filter_expired").performScrollTo().performClick()
        waitFor(hasText("Chicken thighs") and isEnabled())
        rule.onNodeWithText("Chicken thighs").assertIsDisplayed()
        rule.onAllNodesWithTag("food_sample-spinach/fridge").assertCountEquals(0)
        rule.onNodeWithTag("filter_expiring").performScrollTo().performClick()
        waitFor(hasText("Chicken thighs") and isEnabled())
        rule.onNodeWithText("Chicken thighs").assertIsDisplayed()
        list.performScrollToNode(hasText("Baby spinach"))
        rule.onNodeWithText("Baby spinach").assertIsDisplayed()
        rule.onAllNodesWithTag("food_sample-cheddar/fridge").assertCountEquals(0)
        list.performScrollToNode(hasTestTag("filter_expired"))
        rule.onNodeWithTag("filter_expired").performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithTag("filter_expiring").performScrollTo().performClick()

        rule.onNodeWithTag("sort_key").performClick()
        rule.onNodeWithTag("sort_option_name").performClick()
        waitFor(hasTestTag("food_sample-spinach/fridge") and isEnabled())
        list.performScrollToNode(hasTestTag("food_sample-spinach/fridge"))
        rule.onNodeWithText("Baby spinach").assertIsDisplayed()

        scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("home_screen").assertIsDisplayed()
    }
}
