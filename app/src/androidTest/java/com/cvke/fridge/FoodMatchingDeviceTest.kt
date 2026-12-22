// Check typed and scanned food forms through the add screen and the change log.
package com.cvke.fridge

import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.lookup.HttpResponse
import com.cvke.fridge.scan.ScanRead
import com.google.mlkit.vision.barcode.common.Barcode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoodMatchingDeviceTest : DeviceTest() {
    private fun node(tag: String) = rule.onNodeWithTag(tag)

    private fun openAdd() {
        start(emptyList())
        node("add_food").performClick()
        waitFor(hasTestTag("field_name"))
    }

    private fun save() {
        node("save").performClick()
        waitUntilGone(hasTestTag("add_food_screen"))
    }

    @Test
    fun anExistingChoiceStaysAboveTheOtherFormsAfterLeavingTheNameAndRotating() {
        val cheese = Product("known", "Cheddar", Category.DAIRY, MeasureUnit.G, null, "fk-3")
        val batch = Batch("old", cheese.id, 350000, "freezer", today(), null)
        start(listOf(
            Change("food", 1, "test", ChangeBody.ProductSaved(cheese)),
            Change("purchase", 2, "test", ChangeBody.BatchAdded(batch)),
        ))
        node("add_food").performClick()
        waitFor(hasTestTag("field_name"))
        node("field_name").performTextInput("Cheddar")
        waitFor(hasTestTag("food_form_fk-5"))
        node("field_quantity").performScrollTo().performTextReplacement("2")
        node("add_to_known").assertExists()
        node("food_form_fk-3").assertDoesNotExist()
        checkNotNull(scenario).recreate()
        waitFor(hasTestTag("food_form_fk-5"))
        node("save").performClick()
        waitFor(hasTestTag("review_choices"))
        assertEquals(1, inventory().products.size)
        node("review_choices").performClick()
        waitFor(hasTestTag("add_to_known") and hasText("350 g in Freezer"))
        val saved = node("add_to_known").performScrollTo()
        saved.assertTextContains("Add to Cheddar").assertTextContains("350 g in Freezer")
        saved.assertTextContains("Switch to 350 g")
        saved.performClick()
        waitFor(hasTestTag("storage_fridge"))
        node("field_quantity").assertTextContains("350")
        node("storage_fridge").performScrollTo().performClick()
        node("field_quantity").performScrollTo().performTextReplacement("125")
        save()
        val stock = inventory()
        assertEquals(listOf(cheese), stock.products)
        assertEquals(batch, stock.batch(batch.id))
        val latest = stock.batches.single { it.id != batch.id }
        assertEquals(125000L, latest.quantity)
        assertEquals("fridge", latest.storageAreaId)
        assertEquals(ExpirySource.ESTIMATED, latest.expiry?.source)
    }

    @Test
    fun aWeightEnteredFirstCanGoToTheSavedShreddedCheeseWithoutAnotherProduct() {
        val block = Product("block", "Cheddar", Category.DAIRY, MeasureUnit.G, null, "fk-3")
        val shredded = block.copy(id = "grated", name = "Cheddar (shredded; cheddar, mozzarella, etc.)", foodId = "fk-5")
        start(listOf(
            Change("block", 1, "test", ChangeBody.ProductSaved(block)),
            Change("bag", 2, "test", ChangeBody.ProductSaved(shredded)),
            Change("purchase", 3, "test", ChangeBody.BatchAdded(Batch("old", shredded.id, 350000, "fridge", today(), null))),
        ))
        node("add_food").performClick()
        waitFor(hasTestTag("field_quantity"))
        node("field_quantity").performScrollTo().performTextReplacement("0.2")
        node("field_unit").performScrollTo().performClick()
        node("unit_option_kg").performScrollTo().performClick()
        node("field_name").performScrollTo().performTextInput("Cheddar")
        waitFor(hasTestTag("add_to_grated"))
        node("food_form_fk-5").assertDoesNotExist()
        node("add_to_grated").performScrollTo().assertTextContains("Switch to 200 g").performClick()
        node("field_quantity").assertTextContains("200")
        save()
        val stock = inventory()
        assertEquals(2, stock.products.size)
        val latest = stock.batches.single { it.id != "old" }
        assertEquals(shredded.id to 200000L, latest.productId to latest.quantity)
    }

    @Test
    fun anExactMatchUsesTheUsualAmountAndDoesNotSuggestMovingIceCreamToTheFridge() {
        val iceCream = Product("frozen", "Ice cream", Category.SNACKS, MeasureUnit.ML, null, "fk-317")
        start(listOf(
            Change("food", 1, "test", ChangeBody.ProductSaved(iceCream)),
            Change("purchase", 2, "test", ChangeBody.BatchAdded(Batch("old", iceCream.id, 500000, "freezer", today(), null))),
        ))
        node("add_food").performClick()
        waitFor(hasTestTag("field_name"))
        node("field_name").performTextInput("Ice cream")
        waitFor(hasTestTag("field_quantity") and hasText("500"))
        rule.onNodeWithTag("name_existing", useUnmergedTree = true).assertExists()
        node("storage_fridge").assertDoesNotExist()
        node("field_quantity").assertTextContains("500")
        node("field_storage_area").assertTextContains("Freezer")
        node("field_name").performTextReplacement("Bread")
        waitFor(hasTestTag("field_quantity") and hasText("1"))
        node("field_name").performTextReplacement("Ice cream")
        waitFor(hasTestTag("field_quantity") and hasText("500"))
        rule.onNodeWithTag("name_existing", useUnmergedTree = true).assertExists()
        save()
        val latest = inventory().batches.single { it.id != "old" }
        assertEquals(iceCream.id to 500000L, latest.productId to latest.quantity)
    }

    @Test
    fun leavingASavedFoodClearsOnlyAnAutomaticAmount() {
        val stock = listOf("Pasta", "Rice").flatMapIndexed { index, name ->
            val food = Product(name, name, Category.GRAINS, MeasureUnit.G, null, null)
            val batch = Batch("bag-$index", food.id, 500000, "fridge", today(), null)
            listOf(
                Change("food-$index", 2L * index + 1, "test", ChangeBody.ProductSaved(food)),
                Change("batch-$index", 2L * index + 2, "test", ChangeBody.BatchAdded(batch)),
            )
        }
        start(stock)
        node("add_food").performClick()
        waitFor(hasTestTag("field_name"))
        fun type(name: String) {
            node("field_name").performScrollTo().performTextReplacement(name)
            waitFor(hasTestTag("field_quantity") and hasText("500"))
        }
        fun choose(tag: String) {
            waitFor(hasTestTag(tag))
            node(tag).performScrollTo().performClick()
            waitFor(hasTestTag("field_unit") and hasText("pcs"))
            node("field_quantity").assertTextContains("1")
        }
        type("Pasta")
        choose("suggestion_food_fk-332")
        type("Rice")
        choose("food_form_fk-338")
        type("Pasta")
        node("field_quantity").performScrollTo().performTextReplacement("125")
        node("field_name").performScrollTo().performClick()
        waitFor(hasTestTag("suggestion_food_fk-332"))
        node("suggestion_food_fk-332").performScrollTo().performClick()
        waitFor(hasTestTag("field_unit") and hasText("g"))
        node("field_quantity").assertTextContains("125")
    }

    @Test
    fun aTypedNameCanBeSavedWithoutAFormOrAnEstimate() {
        openAdd()
        node("field_name").performTextInput("Eggs")
        waitFor(hasTestTag("food_form_fk-21"))
        for (id in listOf("fk-21", "fk-22", "fk-23")) {
            node("food_form_$id").assertIsNotSelected()
            node("suggestion_food_$id").assertDoesNotExist()
        }
        node("food_form_fk-21").performScrollTo().performClick()
        node("food_form_fk-21").assertIsSelected()
        node("form_no_date").assertDoesNotExist()
        node("field_expiry").assertTextContains("estimated", substring = true)
        node("food_form_fk-21").performClick()
        node("form_no_date").performScrollTo().assertIsDisplayed()
        node("field_expiry").assertTextContains("No expiry date")
        save()
        val stock = inventory()
        assertEquals("Eggs", stock.products.single().name)
        assertNull(stock.products.single().foodId)
        assertNull(stock.batches.single().expiry)
    }

    @Test
    fun aSpellingCorrectionCannotRestoreAnOldEstimateAfterARename() {
        openAdd()
        node("field_name").performTextInput("bred")
        waitFor(hasTestTag("suggestion_food_fk-195"))
        node("suggestion_food_fk-195").performScrollTo().performClick()
        node("field_name").assertTextContains("Bread")
        node("field_name").performTextReplacement("Eggs")
        waitFor(hasTestTag("food_form_fk-23"))
        node("field_expiry").assertTextContains("No expiry date")
        node("field_name").performTextReplacement("Butter")
        save()
        val stock = inventory()
        val batch = stock.batches.single()
        assertEquals("fk-1", stock.products.single().foodId)
        assertEquals(ExpiryDate(checkNotNull(batch.dateAdded.plusDays(30)), ExpirySource.ESTIMATED), batch.expiry)
    }

    @Test
    fun aPackageKeepsItsNameAndPrintedDateAfterAChoiceAndRecreation() {
        val cheddarBarcode = "9520123456795"
        FakeServer.answer = {
            HttpResponse(
                200,
                """{"code":"$cheddarBarcode","status":1,"product":{"product_name":"Mature Cheddar","categories_tags":["en:dairies","en:cheeses","en:cheddar-cheese"],"quantity":"350 g"}}""",
            )
        }
        openAdd()
        node("name_scan").performClick()
        waitFor(hasTestTag("scan_screen"))
        rule.waitForIdle()
        TestScanReads.read(ScanRead.Code(Barcode.FORMAT_DATA_MATRIX, "010${cheddarBarcode}1527030010L4711"))
        waitFor(hasTestTag("food_form_fk-5"))
        node("food_form_fk-3").assertIsNotSelected()
        node("food_form_fk-5").assertIsNotSelected().assertTextContains("Shredded")
            .assertContentDescriptionContains("Cheese, shredded", substring = true)
        node("food_form_fk-5").performScrollTo().assertIsDisplayed().performClick()
        checkNotNull(scenario).recreate()
        waitFor(hasTestTag("food_form_fk-5"))
        node("food_form_fk-5").assertIsSelected()
        node("field_name").assertTextContains("Mature Cheddar")
        node("field_expiry").performScrollTo().assertTextContains("from the barcode", substring = true)
        node("date_type_bestBefore").performScrollTo().assertIsSelected()
        save()
        val stock = inventory()
        val product = stock.products.single()
        assertEquals("Mature Cheddar", product.name)
        assertEquals("fk-5", product.foodId)
        assertEquals(cheddarBarcode, product.barcode)
        assertEquals(350_000L, stock.batches.single().quantity)
        val printed = ExpiryDate(checkNotNull(CalendarDate.of(2027, 3, 31)), ExpirySource.PRINTED, DateType.BEST_BEFORE)
        assertEquals(printed, stock.batches.single().expiry)
        assertEquals(1, FakeServer.requests.size)
    }
}
