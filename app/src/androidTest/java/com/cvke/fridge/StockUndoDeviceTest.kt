// Check Undo on the food screen and at the save lock with a real inventory file.
package com.cvke.fridge

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.household.HouseholdLog
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.NoticeMessage
import com.cvke.fridge.ui.FormWrite
import com.cvke.fridge.ui.FridgeUiState
import com.cvke.fridge.ui.FridgeViewModel
import com.cvke.fridge.ui.Notice
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StockUndoDeviceTest : DeviceTest() {
    private val food = Product("soup", "Soup", Category.MEALS, MeasureUnit.CUP, null, null)
    private lateinit var pot: Batch
    private lateinit var model: FridgeViewModel

    private fun node(tag: String) = rule.onNodeWithTag(tag)

    private fun openFood() {
        val date = today()
        pot = Batch("pot", food.id, 6000, "fridge", date, ExpiryDate(date.plusDays(4)!!, ExpirySource.PRINTED))
        start(listOf(
            Change("food", 1, "home", ChangeBody.ProductSaved(food)),
            Change("purchase", 2, "home", ChangeBody.BatchAdded(pot)),
        ))
        scenario!!.onActivity { model = ViewModelProvider(it)[FridgeViewModel::class.java] }
        node("tab_my_fridge").performClick()
        waitFor(hasTestTag("area_fridge"))
        node("area_fridge").performClick()
        waitFor(hasTestTag("food_soup/fridge") and isEnabled())
        node("food_soup/fridge").performClick()
        waitFor(hasTestTag("food_list"))
    }

    private fun tapOnFood(tag: String) {
        node("food_list").performScrollToNode(hasTestTag(tag))
        node(tag).performClick()
    }

    private fun undoNotice(): Notice {
        waitFor(hasText("Undo"))
        return checkNotNull(model.notice.value).also { checkNotNull(it.undo) }
    }

    private fun splitFour(): Notice {
        tapOnFood("batch_split_pot")
        waitFor(hasTestTag("split_dialog"))
        node("field_quantity").performScrollTo().performTextReplacement("4")
        node("split_move_freezer").performScrollTo().performClick()
        node("split_confirm").performClick()
        return undoNotice()
    }

    private fun editPot() {
        tapOnFood("batch_menu_pot")
        node("menu_edit_batch").performClick()
        waitFor(hasTestTag("edit_batch_screen"))
    }

    private fun setBestBefore() {
        node("date_type_bestBefore").performScrollTo().performSemanticsAction(SemanticsActions.OnClick).assertIsSelected()
    }

    private fun addWithNote(): Notice {
        val add = InventoryAction.AddFood(food.id, food.name, food.category, food.unit, null, 1000, "fridge", null, note = "Extra")
        scenario!!.onActivity { model.perform(add) }
        return undoNotice()
    }

    private fun checkedLog() = runBlocking {
        val log = changeLog.read()
        val checked = HouseholdLog.check(log)
        assertEquals(BackupLog.from(log).inventory, checked.inventory)
        assertEquals(log, HouseholdLog.check(emptyList()).merge(checked).changes)
        checked
    }

    @Test
    fun savingANoteEndsUndoForOpenedToday() {
        openFood()
        tapOnFood("batch_open_pot")
        undoNotice()
        tapOnFood("food_add_note")
        waitFor(hasTestTag("food_note_field"))
        node("food_note_field").performTextInput("For lunch")
        node("food_note_save").performScrollTo().performClick()
        waitFor(hasTestTag("food_note"))
        assertNull(model.notice.value)
        rule.onNodeWithText("Undo").assertDoesNotExist()
        val saved = checkedLog()
        assertEquals(4, saved.changes.size)
        assertEquals("For lunch", saved.inventory.product(food.id)!!.note)
        assertEquals(today(), saved.inventory.batch(pot.id)!!.openedDate)
    }

    @Test
    fun savingTheRemainderDateEndsSplitUndoAndKeepsBothPortions() {
        openFood()
        splitFour()
        editPot()
        setBestBefore()
        node("save").performClick()
        waitUntilGone(hasTestTag("edit_batch_screen"))
        assertNull(model.notice.value)
        rule.onNodeWithText("Undo").assertDoesNotExist()
        val saved = checkedLog()
        assertEquals(5, saved.changes.size)
        assertEquals(listOf(2000L, 4000L), saved.inventory.activeBatches.map { it.quantity }.sorted())
        assertEquals(DateType.BEST_BEFORE, saved.inventory.batch(pot.id)!!.dateType)
    }

    @Test
    fun undoWhileEditingBlocksTheOldRemainderAcrossRotationAndAllowsAFreshEdit() {
        openFood()
        splitFour()
        editPot()
        node("field_quantity").assertTextContains("2")
        rule.onNodeWithText("Undo").performClick()
        waitFor(hasTestTag("edit_changed"))
        node("save").assertIsNotEnabled()
        scenario!!.recreate()
        waitFor(hasTestTag("edit_changed"))
        node("save").assertIsNotEnabled()
        node("edit_close").performClick()
        waitFor(hasTestTag("food_list"))
        val restored = checkedLog()
        assertEquals(6, restored.changes.size)
        assertEquals(listOf(pot), restored.inventory.batches)
        editPot()
        node("field_quantity").assertTextContains("6")
        setBestBefore()
        node("save").performClick()
        waitUntilGone(hasTestTag("edit_batch_screen"))
        val edited = checkedLog()
        assertEquals(7, edited.changes.size)
        assertEquals(6000L, edited.inventory.batches.single().quantity)
        assertEquals(DateType.BEST_BEFORE, edited.inventory.batches.single().dateType)
    }

    @Test
    fun undoBeforeQueuedBatchAndProductSavesRejectsBothOldValuesAtTheLock() {
        openFood()
        val split = splitFour()
        val edit = ChangeBody.BatchEdited(pot.id, 2000, pot.storageAreaId, pot.dateAdded, pot.expiry, null, null, null)
        scenario!!.onActivity {
            model.noticeAction(split)
            model.perform(InventoryAction.EditBatch(edit), "old-batch")
        }
        rule.waitUntil(10_000) { model.formWrite.value == FormWrite.Failed("old-batch", NoticeMessage.StockChanged) }
        val restored = checkedLog()
        assertEquals(6, restored.changes.size)
        assertEquals(listOf(pot), restored.inventory.batches)
        val addition = addWithNote()
        scenario!!.onActivity {
            model.noticeAction(addition)
            model.perform(InventoryAction.SaveProduct(food.copy(name = "Soup pot", note = "Extra")), "old-food")
        }
        rule.waitUntil(10_000) { model.formWrite.value == FormWrite.Failed("old-food", NoticeMessage.StockChanged) }
        val saved = checkedLog()
        assertEquals(10, saved.changes.size)
        assertEquals(restored.inventory, saved.inventory)
    }

    @Test
    fun undoingAnAdditionCannotRestoreItsNoteFromEitherOpenEditor() {
        openFood()
        addWithNote()
        node("edit_food").performClick()
        waitFor(hasTestTag("edit_food_screen"))
        rule.onNodeWithText("Undo").performClick()
        waitFor(hasTestTag("edit_changed"))
        node("save").assertIsNotEnabled()
        node("edit_close").performClick()
        waitFor(hasTestTag("food_list"))
        assertEquals(food, checkedLog().inventory.products.single())
        addWithNote()
        tapOnFood("food_note")
        waitFor(hasTestTag("food_note_field"))
        node("food_note_field").assertTextContains("Extra")
        rule.onNodeWithText("Undo").performClick()
        waitFor(hasTestTag("edit_changed"))
        node("edit_close").performClick()
        node("food_note_save").assertDoesNotExist()
        val saved = checkedLog()
        assertEquals(10, saved.changes.size)
        assertEquals(food, saved.inventory.products.single())
        assertEquals(listOf(pot), saved.inventory.batches)
    }

    private fun deleteFoodWithPhoto(): File {
        openFood()
        tapOnFood("photo_choose")
        waitFor(hasTestTag("food_photo"))
        val photo = File(checkNotNull(model.photos.value[food.id]).path)
        scenario!!.onActivity { model.perform(InventoryAction.DeleteProduct(food.id)) }
        return photo
    }

    @Test
    fun deletingAProductKeepsItsPhotoUntilASilentSaveEndsUndo() {
        val photo = deleteFoodWithPhoto()
        val offer = undoNotice()
        assertTrue(photo.isFile)
        scenario!!.onActivity { model.noticeAction(offer) }
        rule.waitUntil(10_000) { (model.state.value as? FridgeUiState.Ready)?.inventory?.product(food.id) == food }
        assertTrue(photo.isFile)
        scenario!!.onActivity { model.perform(InventoryAction.DeleteProduct(food.id)) }
        rule.waitUntil(10_000) { model.notice.value?.message is NoticeMessage.Deleted }
        val latest = checkNotNull(model.notice.value)
        assertTrue(photo.isFile)
        scenario!!.onActivity {
            model.noticeShown(offer.id)
            model.noticeAction(offer)
            assertSame(latest, model.notice.value)
            model.perform(InventoryAction.SaveStorageArea(null, "Shelf", StorageKind.PANTRY), "shelf")
            model.noticeAction(latest)
        }
        rule.waitUntil(10_000) { model.formWrite.value == FormWrite.Saved("shelf") }
        rule.waitUntil(10_000) { !photo.exists() }
        assertNull(model.notice.value)
        val saved = checkedLog()
        assertEquals(6, saved.changes.size)
        assertNull(saved.inventory.product(food.id))
    }

    @Test
    fun aNewPurchaseReleasesTheDeletedPhotoAndKeepsItsOwnUndo() {
        val photo = deleteFoodWithPhoto()
        val deletion = undoNotice()
        assertTrue(photo.isFile)
        val add = InventoryAction.AddFood(null, "Bread", Category.OTHER, null, null, 1000, "fridge", null)
        scenario!!.onActivity { model.perform(add) }
        rule.waitUntil(10_000) { model.notice.value?.message is NoticeMessage.Added }
        val purchase = checkNotNull(model.notice.value)
        rule.waitUntil(10_000) { !photo.exists() }
        scenario!!.onActivity {
            model.noticeAction(deletion)
            assertSame(purchase, model.notice.value)
            model.noticeAction(purchase)
        }
        rule.waitUntil(10_000) { (model.state.value as? FridgeUiState.Ready)?.inventory?.products?.isEmpty() == true }
        val saved = checkedLog()
        assertEquals(7, saved.changes.size)
        assertTrue(saved.inventory.products.isEmpty())
    }

    @Test
    fun aQueuedUndoAndDuplicateTapsCannotPassAnotherSaveOrClearItsNotice() {
        openFood()
        val split = splitFour()
        val date = ExpiryDate(today().plusDays(7)!!, ExpirySource.CHOSEN)
        val edit = ChangeBody.BatchEdited(pot.id, 2000, pot.storageAreaId, pot.dateAdded, date, null, null, null)
        val take = InventoryAction.Take(food.id, listOf(pot.id), 1000, Outcome.USED)
        scenario!!.onActivity {
            model.perform(InventoryAction.EditBatch(edit))
            model.noticeAction(split)
            model.perform(split.undo!!)
            model.perform(take)
        }
        rule.waitUntil(10_000) { model.notice.value?.message is NoticeMessage.Taken }
        val newer = checkNotNull(model.notice.value)
        val used = checkedLog()
        assertEquals(6, used.changes.size)
        assertEquals(1000L, used.inventory.batch(pot.id)!!.quantity)
        assertEquals(5000L, used.inventory.activeBatches.sumOf { it.quantity })
        scenario!!.onActivity {
            model.noticeShown(split.id)
            model.noticeAction(split)
            model.perform(split.undo!!)
            assertSame(newer, model.notice.value)
            model.noticeAction(newer)
            model.noticeAction(newer)
            model.perform(newer.undo!!)
            model.perform(InventoryAction.SaveProduct(food.copy(note = "Checked")), "note")
        }
        rule.waitUntil(10_000) { model.formWrite.value == FormWrite.Saved("note") }
        val restored = checkedLog()
        assertEquals(8, restored.changes.size)
        assertEquals(date, restored.inventory.batch(pot.id)!!.expiry)
        assertEquals(6000L, restored.inventory.activeBatches.sumOf { it.quantity })
        assertEquals(0, restored.inventory.history.size)
        assertEquals("Checked", restored.inventory.product(food.id)!!.note)
    }
}
