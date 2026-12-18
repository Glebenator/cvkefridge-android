// Check that edits cannot reinterpret stock or past use.
package com.cvke.fridge

import androidx.compose.ui.test.*
import androidx.test.core.app.ActivityScenario
import com.cvke.fridge.core.*
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class EditProtectionDeviceTest : DeviceTest() {
    private fun tap(tag: String) = rule.onNodeWithTag(tag).performClick()

    @Test
    fun retryKeepsTheWholeDamagedLogAndCanReloadARestoredCopy() {
        check(app.packageName == "com.cvke.fridge.debug")
        val product = Product("p", "Soup", Category.LEFTOVERS, null, null, null)
        val valid = listOf(
            Change("p", 0, "local", ChangeBody.ProductSaved(product)),
            Change("b", 1, "local", ChangeBody.BatchAdded(Batch("b", "p", 1000, "fridge", today(), null))),
        )
        runBlocking { changeLog.replace(valid) }
        val file = File(app.filesDir, "changes.jsonl")
        file.appendText("{\"id\":\"broken\"")
        val damaged = file.readBytes()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor(hasTestTag("load_failed"))
        rule.onNodeWithText("Try again").performClick()
        waitFor(hasTestTag("load_failed"))
        assertArrayEquals(damaged, file.readBytes())
        runBlocking { changeLog.replace(valid) }
        rule.onNodeWithText("Try again").performClick()
        waitFor(hasTestTag("add_food"))
        assertEquals("b", inventory().activeBatches.single().id)
    }

    @Test
    fun reminderCannotSilentlyDiscardAnOpenForm() {
        seed()
        tap("add_food")
        waitFor(hasTestTag("field_name"))
        rule.onNodeWithTag("field_name").performTextInput("Unfinished soup")
        scenario!!.onActivity { it.startActivity(com.cvke.fridge.reminder.ReminderNotifier.showAttentionIntent(it)) }
        rule.waitUntil(10000) {
            rule.onAllNodes(hasTestTag("entry_keep_editing") or hasTestTag("my_fridge_screen")).fetchSemanticsNodes().isNotEmpty()
        }
        tap("entry_keep_editing")
        rule.onNodeWithTag("field_name").assertTextContains("Unfinished soup")
    }

    @Test
    fun reminderReviewExcludesOlderExpiredStock() {
        val product = Product("p", "Soup", Category.LEFTOVERS, null, null, null)
        fun lot(id: String, day: Int) = ChangeBody.BatchAdded(
            Batch(id, "p", 1000, "fridge", today(), ExpiryDate(today().plusDays(day)!!, ExpirySource.PRINTED)),
        )
        val changes = listOf(ChangeBody.ProductSaved(product), lot("past", -4), lot("due", 0))
        start(changes.mapIndexed { index, body -> Change("c-$index", index.toLong(), "test", body) },
            com.cvke.fridge.reminder.ReminderNotifier.showAttentionIntent(app))
        waitFor(hasTestTag("food_menu_p/fridge"))
        tap("food_menu_p/fridge")
        tap("menu_used")
        rule.waitUntil(10000) { rule.onAllNodes(hasTestTag("take_confirm") or hasText("Undo")).fetchSemanticsNodes().isNotEmpty() }
        if (rule.onAllNodes(hasTestTag("take_confirm")).fetchSemanticsNodes().isNotEmpty()) tap("take_confirm")
        waitFor(hasText("Undo"))
        assertEquals("due", inventory().history.single().batchId)
    }

    private fun seed() {
        val bodies = listOf(
            ChangeBody.StorageAreaSaved("garage", "Garage", StorageKind.FREEZER),
            ChangeBody.ProductSaved(Product("p", "Stew", Category.LEFTOVERS, MeasureUnit.PCS, null, null)),
            ChangeBody.BatchAdded(Batch("b", "p", 2000, "garage", today(), null, frozenDate = today())),
            ChangeBody.BatchUsed("b", 1000, today()),
        )
        start(bodies.mapIndexed { index, body -> Change("c-$index", index.toLong(), "test", body) })
    }

    @Test
    fun canRenameAStockedFreezerWithoutChangingItsKind() {
        seed()
        tap("tab_my_fridge")
        tap("my_fridge_menu")
        tap("menu_storage_areas")
        waitFor(hasTestTag("area_menu_garage"))
        tap("area_menu_garage")
        tap("menu_edit_area")
        rule.onNodeWithTag("kind_fridge").assertDoesNotExist()
        rule.onNodeWithTag("field_area_name").performTextReplacement("Basement")
        tap("area_save")
        waitUntilGone(hasTestTag("area_dialog"))
        val area = inventory().storageAreas.single { it.id == "garage" }
        assertEquals("Basement", area.name)
        assertEquals(StorageKind.FREEZER, area.kind)
    }

    @Test
    fun editingAProductCannotRelabelStockAndHistory() {
        seed()
        tap("tab_my_fridge")
        waitFor(hasTestTag("area_garage"))
        tap("area_garage")
        waitFor(hasTestTag("food_p/garage") and isEnabled())
        tap("food_p/garage")
        waitFor(hasTestTag("edit_food"))
        tap("edit_food")
        waitFor(hasTestTag("edit_food_screen"))
        rule.onNodeWithTag("field_unit").assertDoesNotExist()
        rule.onNodeWithTag("field_name").performTextReplacement("Beef stew")
        tap("save")
        waitUntilGone(hasTestTag("edit_food_screen"))
        assertEquals(MeasureUnit.PCS, inventory().products.single().unit)
        assertEquals(1000L, inventory().history.single().quantity)
    }

    @Test
    fun undatedFoodIsNotReportedAsFresh() {
        start(listOf(
            Change("p", 0, "test", ChangeBody.ProductSaved(Product("p", "Soup", Category.LEFTOVERS, null, null, null))),
            Change("b", 1, "test", ChangeBody.BatchAdded(Batch("b", "p", 1000, "fridge", today(), null))),
        ))
        rule.onNodeWithText("All fresh").assertDoesNotExist()
        rule.onNodeWithTag("undated").performScrollTo().performClick()
        waitFor(hasTestTag("food_p/fridge"))
    }
}
