// Check the state of the food forms.
package com.cvke.fridge.ui

import androidx.compose.runtime.saveable.SaverScope
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.AddFoodForm
import com.cvke.fridge.inventory.BatchForm
import com.cvke.fridge.inventory.DateCandidate
import com.cvke.fridge.inventory.DateKind
import com.cvke.fridge.inventory.ExpiryInput
import com.cvke.fridge.inventory.NoticeMessage
import com.cvke.fridge.inventory.ProductForm
import com.cvke.fridge.inventory.StorageAreaForm
import com.cvke.fridge.inventory.TakeRequest
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormStateTest {
    private val day = checkNotNull(CalendarDate.parse("2028-02-29"))

    private inline fun <reified T> checkRestore(value: T) {
        val saved = with(jsonSaver<T>()) { SaverScope { it is String }.save(value) }
        assertEquals(value, jsonSaver<T>().restore(checkNotNull(saved)))
    }

    @Test
    fun aSecondTapCannotSubmitAnActiveOrCompletedFormButAFailureCanBeRetried() {
        val write = MutableStateFlow<FormWrite>(FormWrite.Idle)
        assertTrue(write.beginSave("portion"))
        assertFalse(write.beginSave("portion"))
        assertFalse(write.beginSave("other"))
        assertEquals(FormWrite.Saving("portion"), write.value)
        write.value = FormWrite.Failed("portion", NoticeMessage.SaveFailed)
        assertTrue(write.beginSave("portion"))
        write.value = FormWrite.Saved("portion")
        assertFalse(write.beginSave("portion"))
        assertTrue(write.beginSave("next draft"))
        assertFalse(write.beginSave("next draft"))
    }

    @Test
    fun aRestoredSplitMatchesOnlyTheSameQuantityDatesAndUnit() {
        val item = Product("p", "Milk", Category.DAIRY, MeasureUnit.L, null, "fk-27")
        val expiry = ExpiryDate(day, ExpirySource.ESTIMATED)
        val batch = Batch("b", item.id, 1250, "fridge", day, expiry)
        fun snapshot(stock: Batch, product: Product = item) =
            SplitSource.of(BatchLine(stock, StorageArea.fridge, null, null, Freshness.NO_EXPIRY_DATE), product)
        val value = snapshot(batch)
        checkRestore<SplitSource?>(value)
        checkRestore<SplitSource?>(null)
        checkRestore(SplitDraft("portion", "move_freezer", text = "0,625", checked = true))
        assertNotEquals(value, snapshot(batch.copy(quantity = 1249)))
        assertNotEquals(value, snapshot(batch.copy(expiry = expiry.copy(date = day.plusDays(1)!!))))
        assertNotEquals(value, snapshot(batch.copy(expiry = expiry.copy(source = ExpirySource.CHOSEN))))
        assertNotEquals(value, snapshot(batch.copy(openedDate = day)))
        assertNotEquals(value, snapshot(batch, item.copy(unit = MeasureUnit.ML)))
    }

    @Test
    fun restoringFormsPreservesDateSourcesAndOptionalFields() {
        for (expiry in listOf(ExpiryInput.Suggested, ExpiryInput.None, ExpiryInput.Printed(day), ExpiryInput.Chosen(day))) {
            val type = DateType.USE_BY.takeIf { expiry is ExpiryInput.Printed }
            checkRestore(AddFoodForm(name = "Milk", expiry = expiry, dateType = type, hintKind = StorageKind.FRIDGE, unit = null))
            checkRestore(BatchForm("1,5", "area", day, expiry, type, openedDate = day, frozenDate = day))
        }
        checkRestore(ProductForm("Milk", Category.DAIRY, MeasureUnit.L, note = "Line 1\nLine 2", checked = true))
        checkRestore<StorageAreaForm?>(StorageAreaForm(null, "Shelf", StorageKind.PANTRY))
        checkRestore<StorageAreaForm?>(null)
    }

    @Test
    fun restoringSelectionsKeepsMultipleValuesAndClosedDialogs() {
        checkRestore(FoodFilter("area", Category.DAIRY, setOf(Freshness.EXPIRING, Freshness.EXPIRED), "milk"))
        checkRestore(FoodFilter("area", Category.DAIRY, setOf(Freshness.EXPIRING), "milk", reminderLeadDays = 1, estimatedOnly = true))
        checkRestore(FoodFilter(freshness = setOf(Freshness.NO_EXPIRY_DATE)))
        checkRestore<TakeRequest?>(TakeRequest("milk", listOf("one", "two"), Outcome.THROWN_AWAY))
        checkRestore<TakeRequest?>(null)
        checkRestore<List<DateCandidate>?>(listOf(DateCandidate(day, DateKind.BEST_BEFORE, "02/28", null, monthOnly = true)))
        checkRestore<List<DateCandidate>?>(null)
    }
}
