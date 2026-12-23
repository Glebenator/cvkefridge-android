// Verify calendar, form and scanner navigation on the real activity and change log.
package com.cvke.fridge

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import com.cvke.fridge.core.*
import com.cvke.fridge.lookup.HttpResponse
import com.cvke.fridge.scan.ScanRead
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryFlowDeviceTest : DeviceTest() {
    private fun node(tag: String) = rule.onNodeWithTag(tag)
    private fun tap(tag: String) = node(tag).performClick()
    private fun waitTag(tag: String) = waitFor(hasTestTag(tag))
    private fun stock(name: String, unit: MeasureUnit, foodId: String? = null) {
        val product = Product("p", name, Category.DAIRY, unit, null, foodId)
        val date = ExpiryDate(today().plusDays(30)!!, ExpirySource.ESTIMATED)
        val batch = Batch("original", "p", 1000, "fridge", today(), date)
        val origin = runBlocking { app.phoneId.get() }
        start(listOf(Change("p", 0, origin, ChangeBody.ProductSaved(product)), Change("b", 1, origin, ChangeBody.BatchAdded(batch))))
    }

    private fun reopen() {
        scenario?.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitTag("add_food")
    }

    @Test
    fun navigationLabelsFitTheirTabsWithoutSplittingWords() {
        start(SampleInventory.changes(today()))
        for (tab in listOf("tab_settings", "tab_my_fridge", "tab_history", "tab_home", "add_food")) {
            val layouts = mutableListOf<TextLayoutResult>()
            val label = hasAnyAncestor(hasTestTag(tab)) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
            rule.onNode(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals(tab, 1, layout.lineCount)
            assertTrue(tab, !layout.hasVisualOverflow)
            assertTrue(tab, layout.multiParagraph.maxIntrinsicWidth <= layout.size.width)
        }
    }

    @Test
    fun weeksAndMonthsAdvanceRepeatedlyAndClearThePreviousAgenda() {
        stock("Butter", MeasureUnit.PCS, "fk-1")
        fun title() = node("calendar_month_title").fetchSemanticsNode().config[SemanticsProperties.Text].toString()
        val day = "calendar_day_${today().text}"
        node(day).performScrollTo().performClick()
        node("calendar_day_heading").assertExists()
        repeat(2) {
            tap("calendar_next")
            node("calendar_day_${today().plusDays((it + 1) * 7)!!.text}").assertExists()
            node("calendar_day_heading").assertDoesNotExist()
        }
        tap("calendar_today")
        tap("calendar_mode")
        node(day).performScrollTo().performClick()
        val titles = mutableListOf(title())
        repeat(3) {
            node("calendar_next").performScrollTo().performClick()
            titles += title()
            node("calendar_day_heading").assertDoesNotExist()
        }
        assertEquals(4, titles.distinct().size)
        repeat(3) {
            tap("calendar_prev")
            assertEquals(titles[2 - it], title())
        }
    }

    @Test
    fun addByHandStartsAtTheNameAndNextSelectsTheQuantity() {
        start(emptyList())
        node("empty_add_food").performScrollTo().performClick()
        waitFor(hasTestTag("field_name") and isFocused())
        node("scan_receipt").assertDoesNotExist()
        node("name_scan").assertIsDisplayed()
        node("field_name").performTextInput("Jam")
        node("field_name").performImeAction()
        waitFor(hasTestTag("field_quantity") and isFocused())
        node("field_quantity").performTextInput("3")
        node("field_quantity").assertTextContains("3")
        checkNotNull(scenario).recreate()
        waitFor(hasTestTag("field_quantity") and hasText("3"))
        node("field_name").assertTextContains("Jam")
        node("save").performClick()
        waitFor(hasTestTag("total_items") and hasText("1"))
        assertEquals(3000L, inventory().batches.single().quantity)
    }

    @Test
    fun activeTabTakesPrecedenceOverTheLastLocalAdd() {
        stock("Butter", MeasureUnit.PCS, "fk-1")
        tap("tab_my_fridge")
        waitTag("area_freezer")
        tap("area_freezer")
        tap("add_food")
        waitTag("field_name")
        node("field_name").performTextInput("Homemade soup")
        tap("save_another")
        waitFor(hasTestTag("field_name") and hasText("", substring = false))
        node("field_name").performTextInput("Butter")
        node("field_storage_area").assertTextContains("Freezer")
        tap("save")
        waitUntilGone(hasTestTag("add_food_screen"))
        assertEquals(listOf("freezer", "freezer"), inventory().activeBatches.filter { it.id != "original" }.map { it.storageAreaId })
    }

    @Test
    fun cancelAndScannerBackKeepTheWholeDraft() {
        start(emptyList())
        tap("add_food")
        waitTag("field_name")
        node("field_name").performTextInput("Pierogi")
        node("field_quantity").performTextReplacement("12")
        node("field_unit").performScrollTo().performClick()
        node("unit_option_l").performScrollTo().performClick()
        node("field_storage_area").performScrollTo().performClick()
        tap("area_option_freezer")
        node("field_note").performScrollTo().performTextInput("For Tuesday")
        node("photo_choose").performScrollTo().performClick()
        waitTag("form_photo_image")
        node("expiry_scan").performScrollTo().performClick()
        waitTag("date_scan_screen")
        rule.waitForIdle()
        TestScanReads.read(ScanRead.Lines(listOf("USE BY 2027-03-21")))
        waitTag("date_use")
        tap("date_use")
        waitTag("field_name")
        node("name_scan").performScrollTo().performClick()
        tap("scan_cancel")
        node("field_unit").assertTextContains("L")
        node("field_storage_area").assertTextContains("Freezer")
        node("name_scan").performScrollTo().performClick()
        tap("scan_replace")
        waitTag("scan_screen")
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitUntilGone(hasTestTag("scan_screen"))
        scenario!!.recreate()
        waitTag("field_name")
        node("field_name").assertTextContains("Pierogi")
        node("field_quantity").assertTextContains("12")
        node("field_note").assertTextContains("For Tuesday")
        node("field_unit").assertTextContains("L")
        node("field_storage_area").assertTextContains("Freezer")
        node("form_photo_image").assertExists()
        node("date_type_useBy").assertIsSelected()
        tap("save")
        waitUntilGone(hasTestTag("add_food_screen"))
        val batch = inventory().batches.single()
        assertEquals(12000L, batch.quantity)
        assertEquals(ExpiryDate(CalendarDate.parse("2027-03-21")!!, ExpirySource.PRINTED, DateType.USE_BY), batch.expiry)
    }

    @Test
    fun gramsAreConvertedToTheExistingUnitAndSurviveReopening() {
        val code = "5901234123457"
        FakeServer.answer = {
            HttpResponse(200, """{"code":"$code","product":{"product_name":"Spread","quantity":"400 g"},"status":1,"status_verbose":"product found"}""")
        }
        stock("Spread", MeasureUnit.KG)
        tap("add_food")
        waitTag("name_scan")
        tap("name_scan")
        waitTag("scan_screen")
        tap("type_barcode")
        waitTag("field_barcode")
        node("field_barcode").performTextInput(code)
        tap("barcode_look_up")
        waitTag("add_food_screen")
        node("field_name").assertTextContains("Spread")
        tap("save")
        waitUntilGone(hasTestTag("add_food_screen"))
        reopen()
        val result = inventory()
        assertEquals(code, result.products.single().barcode)
        assertEquals(MeasureUnit.KG, result.products.single().unit)
        assertEquals(1400L, result.activeBatches.sumOf { it.quantity })
        assertEquals(400L, result.activeBatches.single { it.id != "original" }.quantity)
    }

    @Test
    fun aRepeatScanUsesTheLastConfirmedPackEvenAfterPartialUse() {
        val code = "4006381333931"
        val item = Product("p", "Spread", Category.OTHER, MeasureUnit.G, code, null)
        val bodies = listOf(
            ChangeBody.ProductSaved(item),
            ChangeBody.BatchAdded(Batch("c", "p", 400000, "fridge", today(), null)),
            ChangeBody.BatchAdded(Batch("b", "p", 400000, "fridge", today(), null)),
            ChangeBody.BatchAdded(Batch("a", "p", 350000, "freezer", today(), null)),
            ChangeBody.BatchUsed("a", 300000, today()),
        )
        start(bodies.mapIndexed { n, body -> Change(n.toString(), n.toLong(), "local", body) })
        tap("add_food")
        waitTag("name_scan")
        tap("name_scan")
        waitTag("scan_screen")
        tap("type_barcode")
        waitTag("field_barcode")
        node("field_barcode").performTextInput(code)
        tap("barcode_look_up")
        waitTag("add_food_screen")
        node("field_quantity").assertTextContains("350")
        node("field_storage_area").assertTextContains("Freezer")
        tap("save")
        waitUntilGone(hasTestTag("add_food_screen"))
        val added = inventory().activeBatches.single { it.id !in setOf("a", "b", "c") }
        assertEquals(350000L, added.quantity)
        assertEquals("freezer", added.storageAreaId)
        assertTrue(FakeServer.requests.isEmpty())
    }

    @Test
    fun renameRefreshesThePersistedEstimate() {
        stock("Butter", MeasureUnit.PCS, "fk-1")
        tap("tab_my_fridge")
        waitTag("food_p/fridge")
        tap("food_p/fridge")
        waitTag("edit_food")
        tap("edit_food")
        waitTag("edit_food_screen")
        node("field_name").performTextReplacement("Buttermilk")
        tap("save")
        waitUntilGone(hasTestTag("edit_food_screen"))
        reopen()
        val stock = inventory()
        assertEquals("fk-2", stock.products.single().foodId)
        assertEquals(ExpiryDate(today().plusDays(7)!!, ExpirySource.ESTIMATED), stock.activeBatches.single().expiry)
    }

    @Test
    fun invisibleFoodAndAggregateAreaNamesCannotBeSaved() {
        start(emptyList())
        tap("add_food")
        waitTag("field_name")
        node("field_name").performTextInput("\u200B")
        node("field_name").assertTextContains("\u200B")
        node("save").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        waitFor(hasTestTag("field_name") and SemanticsMatcher.expectValue(SemanticsProperties.Error, "Enter a name."))
        node("field_name").assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Enter a name."))
        assertTrue(inventory().products.isEmpty())
        node("field_storage_area").performScrollTo().performClick()
        node("area_manage").performScrollTo().performClick()
        waitTag("add_area")
        tap("add_area")
        node("field_area_name").performTextInput("All")
        node("field_area_name").assertTextContains("All")
        node("area_save").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        node("field_area_name").assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Another storage area has this name."))
        assertTrue(inventory().storageAreas.none { it.name == "All" })
    }
}
