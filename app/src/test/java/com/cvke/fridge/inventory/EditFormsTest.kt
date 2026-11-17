package com.cvke.fridge.inventory

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The forms that edit a product and a batch. */
class EditFormsTest {
    private val areas = listOf(StorageArea.fridge, StorageArea.freezer)
    private val butterFood = Food("f-butter", "Butter", null, Category.DAIRY, listOf("butter"), mapOf(StorageKind.FRIDGE to 30, StorageKind.FREEZER to 180))
    private val foods = FoodTable(listOf(butterFood))
    private val butter = Product("p-butter", "Butter", Category.DAIRY, MeasureUnit.G, "4000000000001", "f-butter")
    private val milk = Product("p-milk", "Whole milk", Category.DAIRY, MeasureUnit.L, null, null)
    private val products = listOf(butter, milk)

    private fun date(text: String) = checkNotNull(CalendarDate.parse(text))

    private fun batch(expiry: ExpiryDate?) = Batch("b1", "p-butter", 250_000, "fridge", date("2026-11-01"), expiry)

    @Test
    fun aProductKeepsItsOtherValuesAndItsFoodWhileTheNameFits() {
        val saved = checkNotNull(ProductForm(" Salted  butter ", Category.OTHER, MeasureUnit.PACK).action(butter, products, foods)).product
        assertEquals(butter.copy(name = "Salted butter", category = Category.OTHER, unit = MeasureUnit.PACK), saved)
        assertNull(ProductForm("Margarine", Category.DAIRY, MeasureUnit.G).action(butter, products, foods)?.product?.foodId)
        assertEquals("f-butter", ProductForm("butter", Category.DAIRY, null).action(milk, listOf(milk), foods)?.product?.foodId)
    }

    @Test
    fun theNoteIsSavedWithoutSpacesAtTheEndsAndAnEmptyNoteIsRemoved() {
        val withNote = butter.copy(note = "Opened")
        assertEquals("Opened", ProductForm.of(withNote).note)
        assertEquals("", ProductForm.of(butter).note)
        fun saved(note: String) = ProductForm("Butter", Category.DAIRY, MeasureUnit.G, note).action(withNote, products, foods)?.product?.note
        assertEquals("For the cake,\nnot for toast", saved("  For the cake,\nnot for toast \n"))
        assertNull(saved("   \n "))
        assertNull(saved(""))
        // The other values of the form do not change the note.
        assertEquals("Opened", checkNotNull(ProductForm.of(withNote).copy(name = "Salted butter").action(withNote, products, foods)).product.note)
    }

    @Test
    fun aProductCannotGetTheNameOfAnotherProduct() {
        assertEquals(NameError.IN_USE, ProductForm("whole MILK", Category.DAIRY, null).nameError(butter, products))
        assertNull(ProductForm("BUTTER", Category.DAIRY, null).nameError(butter, products))
        assertEquals(NameError.EMPTY, ProductForm(" ", Category.DAIRY, null).nameError(butter, products))
        assertNull(ProductForm("Whole milk", Category.DAIRY, null).action(butter, products, foods))
    }

    @Test
    fun anEstimatedDateFollowsTheStorageAreaAndTheDateAdded() {
        // The estimated date of the batch is not the date of the table. It stays while the two values stay.
        val original = batch(ExpiryDate(date("2026-11-20"), ExpirySource.ESTIMATED))
        val form = BatchForm.of(original, '.')
        assertEquals("250", form.quantity)
        assertEquals(original.expiry, form.copy(quantity = "100").action(original, butter, areas, foods)?.expiry)

        val frozen = form.copy(storageAreaId = "freezer").action(original, butter, areas, foods)
        assertEquals(ExpiryDate(date("2027-04-30"), ExpirySource.ESTIMATED), frozen?.expiry)
        val later = form.copy(dateAdded = date("2026-11-05")).action(original, butter, areas, foods)
        assertEquals(ExpiryDate(date("2026-12-05"), ExpirySource.ESTIMATED), later?.expiry)
        // The product has no food, so there is no new estimate. The estimated date of the batch stays.
        assertEquals(original.expiry, form.copy(storageAreaId = "freezer").action(original, milk, areas, foods)?.expiry)
    }

    @Test
    fun aPrintedDateAndNoExpiryDateStay() {
        val printed = batch(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED))
        assertEquals(printed.expiry, BatchForm.of(printed, '.').copy(storageAreaId = "freezer").action(printed, butter, areas, foods)?.expiry)

        val none = batch(null)
        val form = BatchForm.of(none, '.')
        assertNull(form.copy(storageAreaId = "freezer").action(none, butter, areas, foods)?.expiry)
        // The person can select the estimated date for a batch that has no expiry date.
        assertEquals(
            ExpiryDate(date("2026-12-01"), ExpirySource.ESTIMATED),
            form.copy(expiry = ExpiryInput.Suggested).action(none, butter, areas, foods)?.expiry,
        )
    }

    @Test
    fun anEditKeepsTheOpenedDateAndTheDateTypeOfAPrintedDate() {
        val opened = date("2026-11-03")
        val useBy = batch(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED, DateType.USE_BY)).copy(openedDate = opened)
        val form = BatchForm.of(useBy, '.')
        val same = checkNotNull(form.copy(quantity = "100").action(useBy, butter, areas, foods))
        assertEquals(useBy.expiry, same.expiry)
        assertEquals(opened, same.openedDate)
        // A new printed date comes from the same package, so it keeps the date type.
        val corrected = form.copy(expiry = ExpiryInput.Printed(date("2026-11-22"))).action(useBy, butter, areas, foods)
        assertEquals(ExpiryDate(date("2026-11-22"), ExpirySource.PRINTED, DateType.USE_BY), corrected?.expiry)
        // An estimated date and a chosen date have no date type. The opened date stays.
        val estimated = checkNotNull(form.copy(expiry = ExpiryInput.Suggested).action(useBy, butter, areas, foods))
        assertEquals(ExpiryDate(date("2026-12-01"), ExpirySource.ESTIMATED), estimated.expiry)
        assertEquals(opened, estimated.openedDate)
        assertNull(form.copy(expiry = ExpiryInput.None).action(useBy, butter, areas, foods)?.expiry)

        // A printed date for a batch that had no printed date has no date type.
        val chosen = batch(ExpiryDate(date("2026-11-20"), ExpirySource.CHOSEN))
        val printed = BatchForm.of(chosen, '.').copy(expiry = ExpiryInput.Printed(date("2026-11-25"))).action(chosen, butter, areas, foods)
        assertEquals(ExpiryDate(date("2026-11-25"), ExpirySource.PRINTED), printed?.expiry)
        assertNull(printed?.openedDate)
    }

    @Test
    fun theEditFormChangesTheDateTypeAndCorrectsOrRemovesTheOpenedDate() {
        val original = batch(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED)).copy(openedDate = date("2026-11-03"))
        val form = BatchForm.of(original, '.')
        assertNull(form.dateType)
        assertEquals(date("2026-11-03"), form.openedDate)

        // The person says what the package says, and corrects the opened date.
        val changed = checkNotNull(form.copy(dateType = DateType.BEST_BEFORE, openedDate = date("2026-11-05")).action(original, butter, areas, foods))
        assertEquals(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED, DateType.BEST_BEFORE), changed.expiry)
        assertEquals(date("2026-11-05"), changed.openedDate)
        // "Not known" removes the date type, and "Not opened" removes the opened date.
        val useBy = original.copy(expiry = ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED, DateType.USE_BY))
        val removed = checkNotNull(BatchForm.of(useBy, '.').copy(dateType = null, openedDate = null).action(useBy, butter, areas, foods))
        assertEquals(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED), removed.expiry)
        assertNull(removed.openedDate)
        // A batch that is not opened can get an opened date in the form.
        val closed = batch(null)
        assertEquals(date("2026-11-10"), BatchForm.of(closed, '.').copy(openedDate = date("2026-11-10")).action(closed, butter, areas, foods)?.openedDate)
    }

    @Test
    fun aScannedDateBringsItsDateTypeToTheEditForm() {
        val useBy = batch(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED, DateType.USE_BY))
        val form = BatchForm.of(useBy, '.')
        val bestBefore = form.withScannedDate(ScannedDate(date("2026-11-25"), DateType.BEST_BEFORE)).action(useBy, butter, areas, foods)
        assertEquals(ExpiryDate(date("2026-11-25"), ExpirySource.PRINTED, DateType.BEST_BEFORE), bestBefore?.expiry)
        // A read with no label words keeps the date type of the form.
        val noWords = form.withScannedDate(ScannedDate(date("2026-11-25"), null)).action(useBy, butter, areas, foods)
        assertEquals(ExpiryDate(date("2026-11-25"), ExpirySource.PRINTED, DateType.USE_BY), noWords?.expiry)
        // A date that is not a printed date removes the date type of the form.
        assertNull(form.withExpiry(ExpiryInput.Suggested).dateType)
        assertEquals(DateType.USE_BY, form.withExpiry(ExpiryInput.Printed(date("2026-11-21"))).dateType)
    }

    @Test
    fun theOpenedDaysOfTheFormAreForItsStorageArea() {
        val juice = Food("f-juice", "Juice", null, Category.BEVERAGE, emptyList(), emptyMap(), openedDays = mapOf(StorageKind.FRIDGE to 7))
        val product = Product("p-juice", "Juice", Category.BEVERAGE, MeasureUnit.L, null, "f-juice")
        val table = FoodTable(listOf(juice))
        val form = BatchForm.of(batch(null), '.')
        assertEquals(7, form.openedDays(product, areas, table))
        // The table has no opened days for the freezer, and none for a product with no food.
        assertNull(form.copy(storageAreaId = "freezer").openedDays(product, areas, table))
        assertNull(form.openedDays(milk, areas, table))
        assertNull(form.copy(storageAreaId = "gone").openedDays(product, areas, table))
    }

    @Test
    fun aBatchFormWithAProblemSavesNothing() {
        val original = batch(null)
        assertNull(BatchForm.of(original, ',').copy(quantity = "").action(original, butter, areas, foods))
        assertNull(BatchForm.of(original, ',').copy(storageAreaId = "gone").action(original, butter, areas, foods))
        assertEquals(1_500L, BatchForm.of(original, ',').copy(quantity = "1,5").action(original, butter, areas, foods)?.quantity)
    }
}
