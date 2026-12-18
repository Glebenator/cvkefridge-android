// Check the path from a barcode scan to the saved food.
package com.cvke.fridge

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.lookup.HttpResponse
import com.cvke.fridge.scan.ScanRead
import com.google.mlkit.vision.barcode.common.Barcode
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarcodeDeviceTest : DeviceTest() {
    private fun openScanner() {
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("name_scan"))
        rule.onNodeWithTag("name_scan").performClick()
        waitFor(hasTestTag("scan_screen"))
        rule.onNodeWithTag("scan_privacy").assertTextContains("We send the barcode to Open Food Facts", substring = true)
    }

    private fun typeBarcode(barcode: String) {
        rule.onNodeWithTag("type_barcode").performClick()
        waitFor(hasTestTag("field_barcode"))
        rule.onNodeWithTag("field_barcode").performTextInput(barcode)
        rule.onNodeWithTag("barcode_look_up").performClick()
    }

    private fun waitForRequests(count: Int) = rule.waitUntil(10_000) { FakeServer.requests.size == count }

    @Test
    fun aFoundProductFillsInTheFormAndTheNextScanFindsItInTheInventory() {
        FakeServer.answer = { HttpResponse(200, NUTELLA) }
        start(emptyList())
        openScanner()
        typeBarcode("3017620422003")

        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("scan_note").assertTextContains("From Open Food Facts", substring = true)
        rule.onNodeWithTag("field_name").assertTextContains("Nutella")
        rule.onNodeWithTag("field_category").assertTextContains("Condiment")
        rule.onNodeWithTag("field_quantity").assertTextContains("400")
        rule.onNodeWithTag("field_unit").assertTextContains("g")
        rule.onNodeWithTag("save").performClick()

        waitFor(hasTestTag("total_items") and hasText("1"))
        val (url, headers) = FakeServer.requests.single()
        assertTrue(url.startsWith("https://world.openfoodfacts.org/api/v2/product/3017620422003?fields="))
        assertTrue(headers.getValue("User-Agent").startsWith("CVKEFridge-Android/"))
        val product = inventory().products.single()
        assertEquals(listOf("Nutella", "3017620422003"), listOf(product.name, product.barcode))
        assertEquals(Category.CONDIMENT to MeasureUnit.G, product.category to product.unit)
        assertEquals(400_000L, inventory().batches.single().quantity)

        openScanner()
        typeBarcode("3017620422003")
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").assertTextContains("Nutella")
        rule.onNodeWithTag("name_existing", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("save_scan_next").performClick()
        waitFor(hasTestTag("scan_screen"))
        waitFor(hasText("Nutella added"))
        val undo = rule.onNodeWithText("Undo").assertIsDisplayed().getUnclippedBoundsInRoot()
        val panel = rule.onNodeWithTag("scan_panel").getUnclippedBoundsInRoot()
        assertTrue("The snackbar covers the panel", undo.bottom <= panel.top)
        assertEquals(1, FakeServer.requests.size)
        assertEquals(2, inventory().batches.count { it.productId == product.id })
        assertEquals(listOf(400_000L, 400_000L), inventory().batches.map { it.quantity })
    }

    @Test
    fun aGs1BarcodeGivesTheGtinForTheLookupAndThePrintedDateForTheForm() {
        FakeServer.answer = { HttpResponse(200, OAT_DRINK) }
        start(emptyList())
        openScanner()
        rule.waitForIdle()

        TestScanReads.read(ScanRead.Code(Barcode.FORMAT_QR_CODE, "https://example.com/menu"))
        rule.waitForIdle()
        rule.onNodeWithTag("lookup_looking").assertDoesNotExist()
        assertEquals(0, FakeServer.requests.size)

        TestScanReads.read(ScanRead.Code(Barcode.FORMAT_DATA_MATRIX, "0109520123456788" + "15270300" + "10L4711"))
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").assertTextContains("Oat drink")
        rule.onNodeWithTag("field_expiry").performScrollTo().assertTextContains("from the barcode", substring = true)
        rule.onNodeWithTag("date_type_bestBefore").performScrollTo().assertIsSelected()
        val endOfMarch = checkNotNull(CalendarDate.of(2027, 3, 31))
        val url = FakeServer.requests.single().first
        assertTrue(url.contains("/9520123456788?") && !url.contains("270300") && !url.contains("L4711"))
        rule.onNodeWithTag("save_scan_next").performClick()
        waitFor(hasTestTag("scan_screen"))
        assertEquals(ExpiryDate(endOfMarch, ExpirySource.PRINTED, DateType.BEST_BEFORE), inventory().batches.single().expiry)

        waitFor(hasText("Oat drink added"))
        rule.waitForIdle()
        TestScanReads.read(ScanRead.Code(Barcode.FORMAT_QR_CODE, "https://brand.example/p/01/09520123456788?17=270415"))
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("name_existing", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("field_expiry").performScrollTo().assertTextContains("from the barcode", substring = true)
        rule.onNodeWithTag("date_type_useBy").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("save").performClick()
        rule.waitUntil(10_000) { inventory().batches.size == 2 }
        val expiries = inventory().batches.map { it.expiry }.toSet()
        assertEquals(
            setOf(
                ExpiryDate(endOfMarch, ExpirySource.PRINTED, DateType.BEST_BEFORE),
                ExpiryDate(checkNotNull(CalendarDate.of(2027, 4, 15)), ExpirySource.PRINTED, DateType.USE_BY),
            ),
            expiries,
        )
        assertEquals(1, FakeServer.requests.size)
    }

    @Test
    fun aFrozenProductGetsTheFreezerFromItsStorageHintAndKeepsItsStorageText() {
        FakeServer.answer = { HttpResponse(200, FROZEN_PIZZA) }
        start(emptyList())
        openScanner()
        typeBarcode("4006381333931")

        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").assertTextContains("Dr. Oetker Ristorante Mozzarella")
        rule.onNodeWithTag("field_storage_area").performScrollTo().assertTextContains("Freezer")
        assertTrue(FakeServer.requests.single().first.contains(",conservation_conditions"))
        rule.onNodeWithTag("storage_advice_package").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(STORAGE_TEXT).assertIsDisplayed()
        rule.onNodeWithText("From the package").assertIsDisplayed()
        rule.onNodeWithTag("storage_advice_general").assertDoesNotExist()
        rule.onNodeWithTag("save").performClick()

        waitFor(hasTestTag("total_items") and hasText("1"))
        assertEquals("freezer", inventory().batches.single().storageAreaId)
        assertEquals(STORAGE_TEXT, inventory().products.single().storageText)
    }

    @Test
    fun aBarcodeThatOpenFoodFactsDoesNotHaveKeepsTheBarcodeAndAsksForTheName() {
        FakeServer.answer = { HttpResponse(404, """{"code":"4099999999996","status":0,"status_verbose":"product not found"}""") }
        start(emptyList())
        openScanner()
        typeBarcode("4099999999996")

        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("scan_note").assertTextContains("Open Food Facts has no product", substring = true)
        rule.onNodeWithTag("field_name").assertIsFocused()
        rule.onNodeWithTag("field_name").performTextInput("Oat drink")
        rule.onNodeWithTag("save_scan_next").performClick()

        waitFor(hasTestTag("scan_screen"))
        waitFor(hasText("Oat drink added"))
        assertEquals("4099999999996", inventory().products.single().barcode)
    }

    @Test
    fun withNoConnectionTheScannerSaysSoAndKeepsTheBarcodeForEnterByHand() {
        FakeServer.answer = { throw UnknownHostException() }
        start(emptyList())
        openScanner()

        typeBarcode("5449000000997")
        rule.onNodeWithTag("error_barcode", useUnmergedTree = true).assertTextContains("A digit is not correct", substring = true)
        rule.onNodeWithText("Cancel").performClick()
        waitUntilGone(hasTestTag("barcode_dialog"))
        assertEquals(0, FakeServer.requests.size)

        typeBarcode("5449000000996")
        waitFor(hasTestTag("lookup_failed"))
        rule.onNodeWithTag("lookup_failed").assertTextContains("No connection", substring = true)

        rule.onNodeWithTag("lookup_try_again").performClick()
        waitForRequests(2)
        waitFor(hasTestTag("lookup_failed"))

        rule.onNodeWithTag("enter_by_hand").performClick()
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("scan_note").assertTextContains("5449000000996", substring = true)
        rule.onNodeWithTag("field_name").performTextInput("Cola")
        rule.onNodeWithTag("save").performClick()

        waitFor(hasTestTag("total_items") and hasText("1"))
        assertEquals("5449000000996", inventory().products.single().barcode)
        assertEquals(2, FakeServer.requests.size)
        rule.onNodeWithTag("add_food").assertIsDisplayed()
    }

    private companion object {
        const val STORAGE_TEXT = "Bei -18 °C mindestens haltbar bis: siehe Seitenlasche."

        const val FROZEN_PIZZA = """{"code":"4006381333931","product":{"brands":"Dr. Oetker","categories_tags":["en:frozen-foods","en:meals","en:pizzas-pies-and-quiches","en:pizzas","en:frozen-pizzas-and-pies","en:frozen-pizzas"],"conservation_conditions":"$STORAGE_TEXT","product_name":"Ristorante Mozzarella","quantity":"355 g"},"status":1,"status_verbose":"product found"}"""

        const val OAT_DRINK = """{"code":"9520123456788","product":{"product_name":"Oat drink","quantity":"1 l"},"status":1,"status_verbose":"product found"}"""

        const val NUTELLA = """{"code":"3017620422003","product":{"brands":"Ferrero, Nutella","categories_tags":["en:breakfasts","en:spreads","en:sweet-spreads","fr:pates-a-tartiner","en:hazelnut-spreads","en:confectionary-based-spreads","fr:Nutella"],"generic_name":"Hazelnut And Cocoa Spread","product_name":"Nutella","product_name_en":"Nutella","quantity":"400 g e"},"status":1,"status_verbose":"product found"}"""
    }
}
