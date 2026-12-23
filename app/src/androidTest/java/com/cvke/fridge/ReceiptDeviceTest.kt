// Check receipt review, retry, Undo, manual entry and actions on filtered stock.
package com.cvke.fridge

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.scan.ScanRead
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptDeviceTest : DeviceTest() {
    private val butter = Product("butter", "Butter", Category.DAIRY, MeasureUnit.PACK, "036000291452", "fk-1")

    private fun stock(): List<Change> {
        val date = today()
        val expiry = ExpiryDate(checkNotNull(date.plusDays(3)), ExpirySource.PRINTED, DateType.USE_BY)
        val batch = Batch("old", butter.id, 6000, "fridge", checkNotNull(date.plusDays(-4)), expiry)
        return listOf(
            Change("original", 1, "test", ChangeBody.ProductSaved(butter)),
            Change("original-batch", 2, "test", ChangeBody.BatchAdded(batch)),
        )
    }

    private fun node(tag: String) = rule.onNodeWithTag(tag)

    private fun row(tag: String) = node(tag).also {
        node("receipt_list").performScrollToNode(hasTestTag(tag))
    }

    @Test
    fun receiptOnEmptyHomeCanCloseOrOpenManualEntry() {
        start(emptyList())
        node("empty_receipt").performScrollTo().performClick()
        waitFor(hasTestTag("receipt_privacy"))
        checkNotNull(scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor(hasTestTag("empty_receipt"))
        node("empty_receipt").performScrollTo().performClick()
        waitFor(hasTestTag("receipt_privacy"))
        node("receipt_manual").performScrollTo().performClick()
        waitFor(hasTestTag("field_name") and hasText("") and isFocused())
        node("field_name").performScrollTo().performTextReplacement("Pears")
        node("save").performClick()
        waitFor(hasTestTag("total_items") and hasText("1"))
        assertEquals("Pears", checkedLog().inventory.products.single().name)
        assertTrue(FakeServer.requests.isEmpty())
    }

    private fun openScanner() {
        node("add_food").performClick()
        waitFor(hasTestTag("scan_receipt"))
        node("scan_receipt").performScrollTo().performClick()
        waitFor(hasTestTag("receipt_scan_screen"))
        waitFor(hasTestTag("receipt_privacy"))
        waitUntilGone(hasTestTag("add_food_screen"))
        rule.waitForIdle()
    }

    private fun read(lines: List<String>) {
        TestScanReads.read(ScanRead.Lines(lines))
        waitFor(hasTestTag("receipt_review"))
    }

    private fun doubleSave() {
        node("receipt_save").performSemanticsAction(SemanticsActions.OnClick) { submit ->
            submit()
            submit()
        }
    }

    private fun checkedLog() = runBlocking { BackupLog.read(File(app.filesDir, "changes.jsonl")) }

    @Test
    fun aWeightForFoodCountedInPiecesNeedsApprovalUnderItsNewName() {
        val counted = Product("counted", "Apples", Category.PRODUCE, MeasureUnit.PCS, null, null)
        val other = counted.copy(id = "other", name = "Apples (2)")
        start(listOf(
            Change("first", 1, "test", ChangeBody.ProductSaved(counted)),
            Change("second", 2, "test", ChangeBody.ProductSaved(other)),
        ))
        openScanner()
        read(listOf("APPLES", "0.835 kg @ 3.50/kg 2.92"))
        val name = "Apples (3)"
        row("receipt_edit_0").assertTextContains(name).assertTextContains(app.getString(R.string.receipt_separate))
        node("receipt_save").assertIsNotEnabled()
        row("receipt_select_0").assertIsOff().performClick()
        checkNotNull(scenario).recreate()
        waitFor(hasTestTag("receipt_review"))
        row("receipt_select_0").assertIsOn()
        row("receipt_edit_0").assertTextContains(name).performClick()
        waitFor(hasTestTag("receipt_apply") and isEnabled())
        node("receipt_apply").performClick()
        waitFor(hasTestTag("receipt_review"))
        row("receipt_edit_0").assertTextContains(name)
        doubleSave()
        waitUntilGone(hasTestTag("receipt_review"))
        val saved = checkedLog().inventory
        assertEquals(counted, saved.product(counted.id))
        assertEquals(other, saved.product(other.id))
        val batch = saved.batches.single()
        assertEquals(835L, batch.quantity)
        assertEquals(name, saved.product(batch.productId)?.name)
        assertEquals(MeasureUnit.KG, saved.product(batch.productId)?.unit)
    }

    @Test
    fun editingOneDuplicateAndRetryingAfterRotationSavesTheSelectionOnce() {
        start(stock())
        val before = inventory()
        openScanner()
        read(listOf("PURCHASE DATE 2026-05-06", "BUTTER 4.99", "BUTTER 4.99", "BASIL 1.29", "VISA 11.27", "**** 1234"))
        row("receipt_select_2").assertIsOn().performClick()
        row("receipt_edit_1").performClick()
        waitFor(hasTestTag("field_quantity") and hasText("1"))
        node("field_quantity").performScrollTo().performTextReplacement("3")
        node("expiry_scan").performScrollTo().performClick()
        waitFor(hasTestTag("date_scan_screen"))
        waitUntilGone(hasTestTag("receipt_item"))
        val printed = checkNotNull(today().plusDays(9))
        rule.waitForIdle()
        TestScanReads.read(ScanRead.Lines(listOf("BEST BEFORE " + printed.text)))
        waitFor(hasTestTag("date_use"))
        node("date_use").performScrollTo().performClick()
        waitFor(hasTestTag("receipt_item"))
        node("date_type_bestBefore").performScrollTo().assertIsSelected()
        node("field_quantity").assertTextContains("3")
        node("receipt_apply").performClick()
        waitFor(hasTestTag("receipt_review"))
        assertEquals(before, inventory())

        val blocked = File(app.filesDir, "changes.jsonl.new")
        assertTrue(blocked.mkdir())
        val marker = File(blocked, "busy")
        try {
            marker.writeText("busy")
            doubleSave()
            waitFor(hasTestTag("save_failed"))
            assertEquals(before, inventory())
            checkNotNull(scenario).recreate()
            waitFor(hasTestTag("save_failed"))
            row("receipt_select_2").assertIsOff()
            row("receipt_edit_1").performClick()
            waitFor(hasTestTag("field_quantity") and hasText("3"))
            node("date_type_bestBefore").performScrollTo().assertIsSelected()
            node("back").performClick()
            waitFor(hasTestTag("receipt_review"))
        } finally {
            marker.delete()
            blocked.delete()
        }
        doubleSave()
        waitUntilGone(hasTestTag("receipt_review"))
        waitFor(hasText("Undo"))
        val saved = checkedLog()
        assertEquals(4, saved.changes.size)
        assertEquals(listOf(butter), saved.inventory.products)
        assertEquals(before.batch("old"), saved.inventory.batch("old"))
        val added = saved.inventory.batchIdsInAddOrder.drop(1).map { checkNotNull(saved.inventory.batch(it)) }
        assertEquals(listOf(1000L, 3000L), added.map { it.quantity })
        assertEquals(ExpirySource.ESTIMATED, added.first().expiry?.source)
        assertEquals(ExpiryDate(printed, ExpirySource.PRINTED, DateType.BEST_BEFORE), added.last().expiry)
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(10_000) { inventory() == before }
        assertEquals(before, checkedLog().inventory)
        assertTrue(FakeServer.requests.isEmpty())
    }

    @Test
    fun missingFoodAndUncertainLinesStayUnderTheShoppersControl() {
        start(emptyList())
        openScanner()
        read(listOf("CR?X 1.20", "V8 1.89", "TABLE GRAPES 4019 2.29", "VISA **** 1234 5.38"))
        row("receipt_select_0").assertIsOff()
        row("receipt_date_0").performClick()
        waitFor(hasTestTag("date_confirm"))
        checkNotNull(scenario).recreate()
        waitFor(hasTestTag("date_confirm"))
        rule.onNodeWithText(app.getString(R.string.action_cancel)).performClick()
        row("receipt_select_0").assertIsOff()
        row("receipt_edit_1").assertTextContains("V8")
        row("receipt_edit_2").assertTextContains("Table grapes")
        row("receipt_add").performClick()
        waitFor(hasTestTag("receipt_item"))
        node("field_name").performTextReplacement("V8 juice")
        waitFor(hasTestTag("receipt_apply") and isEnabled())
        node("receipt_apply").performClick()
        waitFor(hasTestTag("receipt_review"))
        row("receipt_select_3").assertIsOn()
        doubleSave()
        waitUntilGone(hasTestTag("receipt_review"))
        val names = checkedLog().inventory.products.map { it.name }
        assertTrue("V8 juice" in names)
        assertTrue(names.all { it in setOf("V8", "Table grapes", "V8 juice") })
    }

    @Test
    fun onlySelectedItemsWithoutDatesNeedAReminderDate() {
        start(emptyList())
        openScanner()
        read(listOf("BRD SDO 1.20"))
        val summary = hasTestTag("receipt_summary")
        val checked = hasText("Check 1 item against your receipt and add any missing food.")
        val missing = hasText("1 selected item needs a date for reminders.", substring = true)
        waitFor(summary and checked)
        row("receipt_select_0").assertIsOff().performClick()
        waitFor(summary and missing)
        row("receipt_select_0").performClick()
        waitFor(summary and checked)
        row("receipt_select_0").performClick()
        waitFor(summary and missing)
        row("receipt_date_0").performClick()
        waitFor(hasTestTag("date_confirm"))
        rule.onNode(hasText("Today,", substring = true)).performClick()
        node("date_confirm").performClick()
        waitFor(summary and checked)
        row("receipt_select_0").assertIsOn()
        assertTrue(runBlocking { changeLog.read() }.isEmpty())
    }

    @Test
    fun rememberAnApprovedNameOnlyWhenAsked() {
        runBlocking { app.recent.updateData { it.copy(receiptNames = emptyMap()) } }
        start(emptyList())
        openScanner()
        read(listOf("BRD SDO 1.20"))
        row("receipt_edit_0").performClick()
        waitFor(hasTestTag("receipt_item"))
        node("field_name").performTextReplacement("Sourdough bread")
        waitFor(hasTestTag("receipt_apply") and isEnabled())
        node("receipt_remember").performScrollTo().assertIsOff().performClick()
        checkNotNull(scenario).recreate()
        waitFor(hasTestTag("receipt_remember"))
        node("receipt_remember").assertIsOn()
        node("receipt_apply").performClick()
        waitFor(hasTestTag("receipt_review"))
        doubleSave()
        waitUntilGone(hasTestTag("receipt_review"))
        waitFor(hasTestTag("add_food"))
        openScanner()
        read(listOf("BRD SDO 2.99"))
        row("receipt_select_0").assertIsOff()
        row("receipt_edit_0").assertTextContains("Sourdough bread")
        assertEquals(1, checkedLog().inventory.batches.size)
        val settings = File(app.filesDir, "recent.json").readText()
        assertTrue("BRD SDO" !in settings.uppercase() && "SOURDOUGH" !in settings.uppercase())
        node("back").performClick()
        node("receipt_discard").performClick()
        waitFor(hasTestTag("add_food_screen"))
        node("back").performClick()
        waitFor(hasTestTag("tab_settings"))
        node("tab_settings").performClick()
        waitFor(hasTestTag("settings_receipt_names"))
        node("settings_receipt_names").performScrollTo().performClick()
        node("receipt_forget").performClick()
        waitUntilGone(hasTestTag("settings_receipt_names"))
        assertEquals(1, checkedLog().inventory.batches.size)
    }

    @Test
    fun failedReadKeepsManualEntryAvailable() {
        start(emptyList())
        openScanner()
        node("receipt_privacy").performScrollTo().assertTextContains("food entries you approve", substring = true)
        TestScanReads.read(ScanRead.Lines(listOf("STORE #1", "LOYALTY 123456", "GST 0.34", "CREDIT CARD 7.59")))
        waitFor(hasTestTag("receipt_unreadable"))
        node("receipt_manual").performScrollTo().performClick()
        waitFor(hasTestTag("field_name") and hasText("") and isFocused())
        node("field_name").performScrollTo().performTextReplacement("Rye bread")
        node("save").performClick()
        waitFor(hasTestTag("total_items") and hasText("1"))
        assertEquals("Rye bread", checkedLog().inventory.products.single().name)
        assertTrue(FakeServer.requests.isEmpty())
    }

    @Test
    fun aLongReviewSupportsCorrectionsMissingFoodAndSafeCancellation() {
        start(emptyList())
        openScanner()
        read(List(50) { "APPLES 1.49" } + listOf("XRG BRD 3.00", "SUBTOTAL 77.50"))
        row("receipt_select_50").assertIsOff()
        row("receipt_edit_50").performClick()
        waitFor(hasTestTag("receipt_item"))
        node("field_name").performTextReplacement("VISA **** 1234")
        waitFor(hasTestTag("receipt_apply") and isEnabled())
        node("receipt_apply").performClick()
        val error = SemanticsMatcher.expectValue(SemanticsProperties.Error, app.getString(R.string.receipt_clean_name))
        waitFor(hasTestTag("field_name") and error)
        node("field_name").performTextReplacement("Bread")
        waitFor(hasTestTag("receipt_apply") and isEnabled())
        node("receipt_apply").performClick()
        waitFor(hasTestTag("receipt_review"))
        row("receipt_select_50").assertIsOn()
        row("receipt_add").performClick()
        waitFor(hasTestTag("receipt_item"))
        node("field_name").performTextReplacement("Limes")
        waitFor(hasTestTag("receipt_apply") and isEnabled())
        node("receipt_apply").performClick()
        waitFor(hasTestTag("receipt_review"))
        row("receipt_edit_51").assertTextContains("Limes").assertIsDisplayed()
        node("back").performClick()
        node("receipt_keep").performClick()
        row("receipt_edit_50").assertTextContains("Bread")
        node("back").performClick()
        node("receipt_discard").performClick()
        waitFor(hasTestTag("add_food_screen"))
        assertTrue(inventory().batches.isEmpty())
        assertTrue(FakeServer.requests.isEmpty())
    }

    @Test
    fun deletingFilteredStockAfterImportLeavesThePrintedBatch() {
        val old = stock()
        val estimated = ExpiryDate(checkNotNull(today().plusDays(6)), ExpirySource.ESTIMATED)
        val batch = Batch("estimate", butter.id, 1000, "fridge", today(), estimated)
        start(old + Change("extra", 3, "test", ChangeBody.BatchAdded(batch)))
        val printed = inventory().batch("old")
        node("tab_my_fridge").performClick()
        waitFor(hasTestTag("filter_category"))
        node("my_fridge_screen").performScrollToNode(hasTestTag("filter_category"))
        node("filter_category").performClick()
        waitFor(hasTestTag("filter_estimate_choice"))
        node("filter_estimate_choice").performClick()
        waitFor(hasTestTag("food_butter/fridge") and isEnabled())
        openScanner()
        read(listOf("BUTTER 4.99"))
        doubleSave()
        waitFor(hasTestTag("filter_estimated"))
        node("filter_estimated").assertIsSelected()
        waitFor(hasTestTag("food_butter/fridge") and isEnabled())
        assertEquals(3, checkedLog().inventory.batches.size)
        node("food_menu_butter/fridge").performClick()
        node("menu_delete").performClick()
        waitFor(hasTestTag("list_no_match"))
        assertEquals(listOf(printed), checkedLog().inventory.batches)
    }
}
