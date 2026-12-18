// Check typed and scanned food forms through the add screen and the change log.
package com.cvke.fridge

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
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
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
        node("field_expiry").assertTextContains("estimated", substring = true)
        node("food_form_fk-21").performClick()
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
        node("food_form_fk-5").assertIsNotSelected().assertTextContains("shredded", substring = true)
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
