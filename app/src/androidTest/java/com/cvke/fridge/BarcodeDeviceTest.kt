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

/**
 * From a barcode to a saved food, through the production code path: the scanner, the product lookup with its cache,
 * the add form, and the change log. The test types the barcode, which is the second way into the same lookup: the
 * emulator has no camera picture with a barcode. For the GS1 2D barcodes, [TestScanReads] gives the raw value in the
 * place of the camera and its barcode reader. [FakeServer] answers in the place of Open Food Facts.
 */
class BarcodeDeviceTest : DeviceTest() {
    private fun openScanner() {
        // The scanner opens from the large button at the top of the add form.
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("name_scan"))
        rule.onNodeWithTag("name_scan").performClick()
        waitFor(hasTestTag("scan_screen"))
        // The scanner says what leaves the phone.
        rule.onNodeWithTag("scan_privacy").assertTextContains("We send the barcode to Open Food Facts", substring = true)
    }

    private fun typeBarcode(barcode: String) {
        // The snackbar of the last save is above the panel, so a tap on the button reaches it.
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

        // "Save" closes the form and the scanner.
        waitFor(hasTestTag("total_items") and hasText("1"))
        val (url, headers) = FakeServer.requests.single()
        assertTrue(url.startsWith("https://world.openfoodfacts.org/api/v2/product/3017620422003?fields="))
        assertTrue(headers.getValue("User-Agent").startsWith("CVKEFridge-Android/"))
        val product = inventory().products.single()
        assertEquals(listOf("Nutella", "3017620422003"), listOf(product.name, product.barcode))
        assertEquals(Category.CONDIMENT to MeasureUnit.G, product.category to product.unit)
        assertEquals(400_000L, inventory().batches.single().quantity)

        // The second scan of the barcode needs no network. The form adds a batch to the product.
        openScanner()
        typeBarcode("3017620422003")
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").assertTextContains("Nutella")
        rule.onNodeWithTag("name_existing", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("save_scan_next").performClick()
        waitFor(hasTestTag("scan_screen"))
        waitFor(hasText("Nutella added"))
        // The snackbar is above the panel: "Undo" is there, and the buttons of the panel are not under the snackbar.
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

        // A QR Code with an ordinary web link is not a barcode for the app: no lookup, and the scanner stays.
        TestScanReads.read(ScanRead.Code(Barcode.FORMAT_QR_CODE, "https://example.com/menu"))
        rule.waitForIdle()
        rule.onNodeWithTag("lookup_looking").assertDoesNotExist()
        assertEquals(0, FakeServer.requests.size)

        // A GS1 DataMatrix: the GTIN (01) goes to the lookup, and the best before date (15, day 00) to the form.
        TestScanReads.read(ScanRead.Code(Barcode.FORMAT_DATA_MATRIX, "0109520123456788" + "15270300" + "10L4711"))
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").assertTextContains("Oat drink")
        rule.onNodeWithTag("field_expiry").performScrollTo().assertTextContains("from the barcode", substring = true)
        // The barcode says that the date is a best before date, so the form has that date type.
        rule.onNodeWithTag("date_type_bestBefore").performScrollTo().assertIsSelected()
        val endOfMarch = checkNotNull(CalendarDate.of(2027, 3, 31))
        // Only the barcode leaves the phone.
        val url = FakeServer.requests.single().first
        assertTrue(url.contains("/9520123456788?") && !url.contains("270300") && !url.contains("L4711"))
        rule.onNodeWithTag("save_scan_next").performClick()
        waitFor(hasTestTag("scan_screen"))
        assertEquals(ExpiryDate(endOfMarch, ExpirySource.PRINTED, DateType.BEST_BEFORE), inventory().batches.single().expiry)

        // A GS1 Digital Link in a QR Code, any domain: the product is in the inventory, and the form gets the
        // expiration date (17), which is a use-by date (ADR 0014 in the cvkefridge repository).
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

        // The name has no food of the table of foods. The storage text of the package gives the freezer.
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").assertTextContains("Dr. Oetker Ristorante Mozzarella")
        rule.onNodeWithTag("field_storage_area").performScrollTo().assertTextContains("Freezer")
        assertTrue(FakeServer.requests.single().first.contains(",conservation_conditions"))
        // The storage tips show the text of the package, with the words that say where it comes from. The name has
        // no food of the table, so there is no general advice.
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

        // "Save and scan next" shows the scanner again.
        waitFor(hasTestTag("scan_screen"))
        waitFor(hasText("Oat drink added"))
        assertEquals("4099999999996", inventory().products.single().barcode)
    }

    @Test
    fun withNoConnectionTheScannerSaysSoAndKeepsTheBarcodeForEnterByHand() {
        FakeServer.answer = { throw UnknownHostException() }
        start(emptyList())
        openScanner()

        // A typed number with a wrong check digit is not looked up.
        typeBarcode("5449000000997")
        rule.onNodeWithTag("error_barcode", useUnmergedTree = true).assertTextContains("A digit is not correct", substring = true)
        rule.onNodeWithText("Cancel").performClick()
        waitUntilGone(hasTestTag("barcode_dialog"))
        assertEquals(0, FakeServer.requests.size)

        typeBarcode("5449000000996")
        waitFor(hasTestTag("lookup_failed"))
        rule.onNodeWithTag("lookup_failed").assertTextContains("No connection", substring = true)

        // "Try again" sends one request. The app never tries again by itself.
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
        /** The answer of Open Food Facts for the barcode 3017620422003 on 12 November 2026. */
        const val STORAGE_TEXT = "Bei -18 °C mindestens haltbar bis: siehe Seitenlasche."

        /** A frozen pizza in the form of an answer of Open Food Facts. It is not a real answer. */
        const val FROZEN_PIZZA = """{"code":"4006381333931","product":{"brands":"Dr. Oetker","categories_tags":["en:frozen-foods","en:meals","en:pizzas-pies-and-quiches","en:pizzas","en:frozen-pizzas-and-pies","en:frozen-pizzas"],"conservation_conditions":"$STORAGE_TEXT","product_name":"Ristorante Mozzarella","quantity":"355 g"},"status":1,"status_verbose":"product found"}"""

        /** A product in the form of an answer of Open Food Facts, for the GS1 example GTIN. It is not a real answer. */
        const val OAT_DRINK = """{"code":"9520123456788","product":{"product_name":"Oat drink","quantity":"1 l"},"status":1,"status_verbose":"product found"}"""

        const val NUTELLA = """{"code":"3017620422003","product":{"brands":"Ferrero, Nutella","categories_tags":["en:breakfasts","en:spreads","en:sweet-spreads","fr:pates-a-tartiner","en:hazelnut-spreads","en:confectionary-based-spreads","fr:Nutella"],"generic_name":"Hazelnut And Cocoa Spread","product_name":"Nutella","product_name_en":"Nutella","quantity":"400 g e"},"status":1,"status_verbose":"product found"}"""
    }
}
