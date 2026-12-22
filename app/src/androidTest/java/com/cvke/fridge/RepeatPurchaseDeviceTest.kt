// Check the repeat form, saved batches and offline scans through the app screens.
package com.cvke.fridge

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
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
import com.cvke.fridge.scan.ScanRead
import com.google.mlkit.vision.barcode.common.Barcode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatPurchaseDeviceTest : DeviceTest() {
    private val butter = Product("repeat", "Butter", Category.DAIRY, MeasureUnit.CUP, "9520123456788", "fk-1")
    private val shortcut = "add_again_${butter.id}/fridge"

    private fun node(tag: String) = rule.onNodeWithTag(tag)

    private fun stock(used: Long = 500) {
        val day = today()
        val original = Batch(
            "old", butter.id, 6500, "fridge", day.plusDays(-7)!!,
            ExpiryDate(day.plusDays(2)!!, ExpirySource.PRINTED, DateType.USE_BY),
            openedDate = day.plusDays(-2), frozenDate = day.plusDays(-5), thawedDate = day.plusDays(-1),
        )
        start(
            listOf(
                Change("product", 1, "test", ChangeBody.ProductSaved(butter)),
                Change("batch", 2, "test", ChangeBody.BatchAdded(original)),
                Change("used", 3, "test", ChangeBody.BatchUsed(original.id, used, day)),
            ),
        )
    }

    private fun repeatFromCard() {
        waitFor(hasTestTag(shortcut) and hasContentDescription("Add Butter again"))
        node(shortcut).performClick()
        waitFor(hasTestTag("field_quantity") and hasText("6.5"))
        node("field_storage_area").assertTextContains("Fridge")
    }

    private fun doubleTap(tag: String) {
        node(tag).performSemanticsAction(SemanticsActions.OnClick) { submit ->
            submit()
            submit()
        }
    }

    @Test
    fun cancelThenReviewRotateSaveOnceAndUndo() {
        stock()
        val before = inventory()
        node("tab_my_fridge").performClick()
        repeatFromCard()
        node("field_quantity").performScrollTo().performTextReplacement("3")
        node("back").performClick()
        waitUntilGone(hasTestTag("add_food_screen"))
        assertEquals(before, inventory())

        repeatFromCard()
        node("field_storage_area").performScrollTo().performClick()
        node("area_option_freezer").performClick()
        node("field_quantity").performScrollTo().performTextReplacement("2.25")
        checkNotNull(scenario).recreate()
        waitFor(hasTestTag("field_quantity") and hasText("2.25"))
        node("field_storage_area").assertTextContains("Freezer")
        doubleTap("save")
        waitUntilGone(hasTestTag("add_food_screen"))
        waitFor(hasText("Undo"))
        val saved = inventory()
        assertEquals(before.products, saved.products)
        assertEquals(before.batch("old"), saved.batch("old"))
        assertEquals(before.history, saved.history)
        val added = saved.batches.single { it.id != "old" }
        val estimate = ExpiryDate(today().plusDays(180)!!, ExpirySource.ESTIMATED)
        assertEquals(Batch(added.id, butter.id, 2250, "freezer", today(), estimate), added)
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(10_000) { inventory() == before }
    }

    @Test
    fun saveAndAddAnotherAcceptsOnePurchasePerDraft() {
        stock()
        node("tab_my_fridge").performClick()
        repeatFromCard()
        doubleTap("save_another")
        waitFor(hasTestTag("field_name") and hasText(""))
        waitFor(hasTestTag("suggestion_product_repeat"))
        assertEquals(2, inventory().batches.size)
        node("suggestion_product_repeat").performScrollTo().performClick()
        waitFor(hasTestTag("field_quantity") and hasText("6.5"))
        doubleTap("save")
        waitUntilGone(hasTestTag("add_food_screen"))
        val saved = inventory()
        assertEquals(listOf(butter), saved.products)
        assertEquals(listOf(6500L, 6500L), saved.batches.filter { it.id != "old" }.map { it.quantity })
    }

    @Test
    fun scanningFreshFoodAfterFreezingThePreviousPurchaseKeepsTheShorterDate() {
        val day = today()
        val beef = Product("meat", "Ground beef", Category.MEAT, MeasureUnit.PACK, butter.barcode, "fk-43")
        val fresh = Batch("fresh", beef.id, 1000, "fridge", day, null)
        start(
            listOf(
                Change("p", 1, "other", ChangeBody.ProductSaved(beef)),
                Change("b", 2, "other", ChangeBody.BatchAdded(fresh)),
                Change("freeze", 3, "other", ChangeBody.BatchFrozen(fresh.id, "freezer", day)),
            ),
        )
        node("add_food").performClick()
        waitFor(hasTestTag("name_scan"))
        node("name_scan").performClick()
        waitFor(hasTestTag("scan_screen"))
        rule.waitForIdle()
        TestScanReads.read(ScanRead.Code(Barcode.FORMAT_EAN_13, checkNotNull(beef.barcode)))
        waitFor(hasTestTag("save_scan_next"))
        node("field_storage_area").performScrollTo().assertTextContains("Fridge")
        node("save").performClick()
        waitUntilGone(hasTestTag("add_food_screen"))
        val saved = inventory()
        assertEquals("freezer", saved.batch(fresh.id)?.storageAreaId)
        val added = saved.activeBatches.single { it.id != fresh.id }
        assertEquals("fridge", added.storageAreaId)
        assertEquals(ExpiryDate(day.plusDays(1)!!, ExpirySource.ESTIMATED), added.expiry)
    }

    @Test
    fun duplicateOfflineReadsKeepOnlyTheNewPackageDateAndAllowTheNextScan() {
        stock(used = 6500)
        assertTrue(inventory().activeBatches.isEmpty())
        node("add_food").performClick()
        waitFor(hasTestTag("name_scan"))
        node("name_scan").performClick()
        waitFor(hasTestTag("scan_screen"))
        waitUntilGone(hasTestTag("add_food_screen"))
        val date = today().plusDays(8)!!
        val printed = date.text.replace("-", "").takeLast(6)
        val read = ScanRead.Code(Barcode.FORMAT_DATA_MATRIX, "010952012345678815${printed}10L4711")
        rule.waitForIdle()
        TestScanReads.read(read)
        TestScanReads.read(read)
        waitFor(hasTestTag("save_scan_next"))
        node("field_quantity").assertTextContains("6.5")
        node("date_type_bestBefore").performScrollTo().assertIsSelected()
        doubleTap("save_scan_next")
        waitFor(hasTestTag("scan_screen"))
        waitUntilGone(hasTestTag("add_food_screen"))
        val first = inventory().activeBatches.single()
        val expiry = ExpiryDate(date, ExpirySource.PRINTED, DateType.BEST_BEFORE)
        assertEquals(Batch(first.id, butter.id, 6500, "fridge", today(), expiry), first)

        rule.waitForIdle()
        TestScanReads.read(ScanRead.Code(Barcode.FORMAT_EAN_13, "9520123456788"))
        waitFor(hasTestTag("save_scan_next"))
        node("save").performClick()
        waitUntilGone(hasTestTag("add_food_screen"))
        val saved = inventory()
        assertEquals(listOf(butter), saved.products)
        assertEquals(first, saved.batch(first.id))
        val second = saved.activeBatches.single { it.id != first.id }
        val estimate = ExpiryDate(today().plusDays(30)!!, ExpirySource.ESTIMATED)
        assertEquals(first.copy(id = second.id, expiry = estimate), second)
        assertTrue(FakeServer.requests.isEmpty())
    }
}
