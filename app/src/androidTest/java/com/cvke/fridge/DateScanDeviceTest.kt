package com.cvke.fridge

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.scan.ScanRead
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The date scanner, from the expiry date of a form to a saved printed date with its date type. [TestScanReads] gives the lines of text in
 * the place of the camera and its text recogniser, because the emulator of CI has no camera. From the lines on, the
 * test uses the production code path: the date parser, the confirmation, the form, and the change log. Reading a real
 * package with the camera is not tested here.
 */
class DateScanDeviceTest : DeviceTest() {
    private fun openDateScanner() {
        rule.onNodeWithTag("expiry_scan").performScrollTo().performClick()
        waitFor(hasTestTag("date_scan_screen"))
        rule.onNodeWithTag("date_scan_privacy").assertTextContains("Nothing leaves your phone", substring = true)
        rule.waitForIdle()
    }

    private fun read(vararg lines: String) {
        TestScanReads.read(ScanRead.Lines(lines.toList()))
        waitFor(hasTestTag("date_result"))
    }

    private fun longDate(date: CalendarDate) =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.getDefault()).format(LocalDate.of(date.year, date.month, date.day))

    private fun mediumDate(date: CalendarDate) =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault()).format(LocalDate.of(date.year, date.month, date.day))

    @Test
    fun theReadDateGoesIntoTheAddFormOnlyAfterThePersonSelectsIt() {
        start(emptyList())
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").performTextInput("Oat drink")
        Espresso.closeSoftKeyboard()
        openDateScanner()

        // One date: the panel asks if it is the date on the package, with the label. Nothing is saved.
        read("Best before", "27 JA 30", "Meilleur avant")
        rule.onNodeWithText("Is this the date on the package?").assertIsDisplayed()
        rule.onNodeWithText("Label: Best before", substring = true).assertExists()
        assertTrue(inventory().batches.isEmpty())

        // "Scan again" reads again. Day and month that can change places give two dates to select from.
        rule.onNodeWithTag("date_scan_again").performClick()
        rule.waitForIdle()
        read("USE BY 03/04/27")
        rule.onNodeWithText("Which date is on the package?").assertIsDisplayed()
        val april = checkNotNull(CalendarDate.of(2027, 4, 3))
        rule.onNodeWithTag("date_candidate_0").assertExists()
        rule.onNodeWithTag("date_candidate_1").assertExists()
        rule.onNodeWithText(longDate(april), substring = true).performScrollTo().performClick()

        // The form has the date as a printed date, and saves it as a typed date. The label words "USE BY" give the
        // date type (ADR 0014 in the cvkefridge repository), and the person can change it.
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_expiry").performScrollTo().assertTextContains(mediumDate(april), substring = true)
        rule.onNodeWithTag("date_type_useBy").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("total_items") and hasText("1"))
        assertEquals(ExpiryDate(april, ExpirySource.PRINTED, DateType.USE_BY), inventory().batches.single().expiry)
    }

    @Test
    fun theEditFormGetsTheScannedDateAndADateLongAgoHasAWarning() {
        start(SampleInventory.changes(today()))
        rule.onNodeWithTag("tab_my_fridge").performClick()
        val yoghurt = hasTestTag("food_sample-yoghurt/fridge")
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(yoghurt)
        rule.onNode(yoghurt).performClick()
        waitFor(hasTestTag("food_screen"))
        rule.onNodeWithTag("batch_menu_sample-batch-5").performClick()
        rule.onNodeWithTag("menu_edit_batch").performClick()
        waitFor(hasTestTag("edit_batch_screen"))
        openDateScanner()

        // A date more than 30 days ago can be a wrong read: the panel says so. The person can still use it.
        val longAgo = checkNotNull(today().plusDays(-40))
        read("EXP ${longAgo.text}")
        rule.onNodeWithTag("date_long_ago", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("date_use").performScrollTo().performClick()

        waitFor(hasTestTag("edit_batch_screen"))
        rule.onNodeWithTag("field_expiry").performScrollTo().assertTextContains(mediumDate(longAgo), substring = true)
        rule.onNodeWithTag("date_type_useBy").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("save").performClick()
        waitFor(hasTestTag("food_screen"))
        // "EXP" is an expiration date, which is a use-by date.
        assertEquals(ExpiryDate(longAgo, ExpirySource.PRINTED, DateType.USE_BY), inventory().batches.single { it.id == "sample-batch-5" }.expiry)
    }
}
