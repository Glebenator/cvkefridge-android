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
import com.cvke.fridge.core.NoFreezeReason
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** The forms that edit a product and a batch. */
class EditFormsTest {
    private val areas = listOf(StorageArea.fridge, StorageArea.freezer)
    private val butterFood = Food("f-butter", "Butter", null, Category.DAIRY, listOf("butter"), mapOf(StorageKind.FRIDGE to 30, StorageKind.FREEZER to 180))
    private val foods = FoodTable(listOf(butterFood))
    private val butter = Product("p-butter", "Butter", Category.DAIRY, MeasureUnit.G, "4000000000001", "f-butter")
    private val milk = Product("p-milk", "Whole milk", Category.DAIRY, MeasureUnit.L, null, null)
    private val products = listOf(butter, milk)

    private fun date(text: String) = checkNotNull(CalendarDate.parse(text))

    private val today = date("2026-11-10")

    private fun batch(expiry: ExpiryDate?) = Batch("b1", "p-butter", 250_000, "fridge", date("2026-11-01"), expiry)

    @Test
    fun aProductKeepsItsOtherValuesAndItsFoodWhileTheNameFits() {
        val saved = checkNotNull(ProductForm(" Salted  butter ", Category.OTHER, MeasureUnit.PACK).action(butter, products, foods)).product
        assertEquals(butter.copy(name = "Salted butter", category = Category.OTHER, unit = MeasureUnit.PACK), saved)
        assertNull(ProductForm("Margarine", Category.DAIRY, MeasureUnit.G).action(butter, products, foods)?.product?.foodId)
        assertEquals("f-butter", ProductForm("butter", Category.DAIRY, null).action(milk, listOf(milk), foods)?.product?.foodId)
    }

    /** Issue 5, with the real table of foods: a product loses its food when its new name is a different food or form. */
    @Test
    fun aNewNameForADifferentFoodOrFormRemovesTheFoodOfTheProduct() {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        fun renamed(oldName: String, foodId: String, newName: String): String? {
            val product = Product("p-1", oldName, Category.OTHER, null, null, foodId)
            return checkNotNull(ProductForm(newName, Category.OTHER, null).action(product, listOf(product), table)).product.foodId
        }
        // The canned ham (180 days) does not stay for a fresh or a raw ham.
        assertNull(renamed("Ham", "fk-82", "Fresh Ham"))
        assertNull(renamed("Ham", "fk-82", "Raw Ham"))
        // "Pasta, dry, without eggs" does not stay for a pasta with eggs.
        assertNull(renamed("Pasta", "fk-335", "Pasta with eggs"))
        // The commercial bread does not stay for a homemade bread.
        assertNull(renamed("Bread", "fk-195", "Homemade Bread"))
        // "Peanut butter" is not butter. The table has three foods with the name, so the product gets no food.
        assertNull(renamed("Butter", "fk-1", "Peanut butter"))
        // The six cases of the issue.
        assertNull(renamed("Pasta", "fk-335", "Eggs"))
        // "Egg" fits three forms of the eggs: the eggplant goes away, and no form of the eggs comes.
        assertNull(renamed("Eggplant", "fk-284", "Egg"))
        assertNull(renamed("Leftovers", "fk-174", "Raw beef meat"))
        assertNull(renamed("Whole wheat bread", "fk-461", "Flour"))
        assertEquals("fk-353", renamed("Prickly pear", "fk-479", "Pickle"))
        assertNull(renamed("Fatty fish", "fk-146", "Cat food"))
        // The same food in other words stays, and the same name with other letters.
        assertEquals("fk-1", renamed("Butter", "fk-1", "Lurpak salted butter"))
        assertEquals("fk-3", renamed("Cheese", "fk-3", "Extra mature cheddar block"))
        // A product has no record of how it got its food. The food stays only while the words of the new name select
        // it: "Cheddar" fits the block and the shredded cheese, and "Egg" fits three forms of the eggs. This form has
        // no list of forms, so the product then has no food.
        assertNull(renamed("Cheese", "fk-3", "Cheddar"))
        assertNull(renamed("Cheddar block", "fk-3", "Cheddar"))
        assertNull(renamed("Farm free-range egg", "fk-21", "Egg"))
        assertNull(renamed("Free-range eggs in shell", "fk-21", "Eggs"))
        assertEquals("fk-21", renamed("Eggs", "fk-21", "Free-range eggs in shell"))
        assertEquals("fk-82", renamed("Ham from the can", "fk-82", "ham  from the CAN"))
        // A negated word of the new name is against the food, also when the other words are the name of the food.
        assertNull(renamed("Eggs", "fk-21", "Eggs Without Shell"))
        assertNull(renamed("Hummus", "fk-181", "Commercial Hummus, unpasteurized"))
        assertNull(renamed("Pasta", "fk-335", "Pasta without sauce, made with eggs"))
        // The words of the new name select the hot-smoked fish, so the cold-smoked fish does not stay.
        assertNull(renamed("Smoked salmon", "fk-167", "Hot Smoked Salmon Vacuum Pack"))
        // A product with no food gets no food when its name does not change, for example when only the note changes.
        val noFood = Product("p-2", "Butter", Category.DAIRY, null, null, null)
        assertNull(checkNotNull(ProductForm(" butter ", Category.DAIRY, null, "From the market").action(noFood, listOf(noFood), table)).product.foodId)
        assertEquals("fk-26", checkNotNull(ProductForm("Margarine", Category.DAIRY, null).action(noFood, listOf(noFood), table)).product.foodId)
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
        val form = BatchForm.of(original, Locale.ROOT)
        assertEquals("250", form.quantity)
        assertEquals(original.expiry, form.copy(quantity = "100").action(original, butter, areas, foods, today)?.expiry)

        val frozen = form.copy(storageAreaId = "freezer").action(original, butter, areas, foods, today)
        assertEquals(ExpiryDate(date("2027-04-30"), ExpirySource.ESTIMATED), frozen?.expiry)
        val later = form.copy(dateAdded = date("2026-11-05")).action(original, butter, areas, foods, today)
        assertEquals(ExpiryDate(date("2026-12-05"), ExpirySource.ESTIMATED), later?.expiry)
        // The product has no food, so there is no new estimate. The estimated date of the batch stays.
        assertEquals(original.expiry, form.copy(storageAreaId = "freezer").action(original, milk, areas, foods, today)?.expiry)
    }

    @Test
    fun aPrintedDateAndNoExpiryDateStay() {
        val printed = batch(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED))
        assertEquals(printed.expiry, BatchForm.of(printed, Locale.ROOT).copy(storageAreaId = "freezer").action(printed, butter, areas, foods, today)?.expiry)

        val none = batch(null)
        val form = BatchForm.of(none, Locale.ROOT)
        assertNull(form.copy(storageAreaId = "freezer").action(none, butter, areas, foods, today)?.expiry)
        // The person can select the estimated date for a batch that has no expiry date.
        assertEquals(
            ExpiryDate(date("2026-12-01"), ExpirySource.ESTIMATED),
            form.copy(expiry = ExpiryInput.Suggested).action(none, butter, areas, foods, today)?.expiry,
        )
    }

    @Test
    fun anEditKeepsTheOpenedDateAndTheDateTypeOfAPrintedDate() {
        val opened = date("2026-11-03")
        val useBy = batch(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED, DateType.USE_BY)).copy(openedDate = opened)
        val form = BatchForm.of(useBy, Locale.ROOT)
        val same = checkNotNull(form.copy(quantity = "100").action(useBy, butter, areas, foods, today))
        assertEquals(useBy.expiry, same.expiry)
        assertEquals(opened, same.openedDate)
        // A new printed date comes from the same package, so it keeps the date type.
        val corrected = form.copy(expiry = ExpiryInput.Printed(date("2026-11-22"))).action(useBy, butter, areas, foods, today)
        assertEquals(ExpiryDate(date("2026-11-22"), ExpirySource.PRINTED, DateType.USE_BY), corrected?.expiry)
        // An estimated date and a chosen date have no date type. The opened date stays.
        val estimated = checkNotNull(form.copy(expiry = ExpiryInput.Suggested).action(useBy, butter, areas, foods, today))
        assertEquals(ExpiryDate(date("2026-12-01"), ExpirySource.ESTIMATED), estimated.expiry)
        assertEquals(opened, estimated.openedDate)
        assertNull(form.copy(expiry = ExpiryInput.None).action(useBy, butter, areas, foods, today)?.expiry)

        // A printed date for a batch that had no printed date has no date type.
        val chosen = batch(ExpiryDate(date("2026-11-20"), ExpirySource.CHOSEN))
        val printed = BatchForm.of(chosen, Locale.ROOT).copy(expiry = ExpiryInput.Printed(date("2026-11-25"))).action(chosen, butter, areas, foods, today)
        assertEquals(ExpiryDate(date("2026-11-25"), ExpirySource.PRINTED), printed?.expiry)
        assertNull(printed?.openedDate)
    }

    @Test
    fun theEditFormChangesTheDateTypeAndCorrectsOrRemovesTheOpenedDate() {
        val original = batch(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED)).copy(openedDate = date("2026-11-03"))
        val form = BatchForm.of(original, Locale.ROOT)
        assertNull(form.dateType)
        assertEquals(date("2026-11-03"), form.openedDate)

        // The person says what the package says, and corrects the opened date.
        val changed = checkNotNull(form.copy(dateType = DateType.BEST_BEFORE, openedDate = date("2026-11-05")).action(original, butter, areas, foods, today))
        assertEquals(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED, DateType.BEST_BEFORE), changed.expiry)
        assertEquals(date("2026-11-05"), changed.openedDate)
        // "Not known" removes the date type, and "Not opened" removes the opened date.
        val useBy = original.copy(expiry = ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED, DateType.USE_BY))
        val removed = checkNotNull(BatchForm.of(useBy, Locale.ROOT).copy(dateType = null, openedDate = null).action(useBy, butter, areas, foods, today))
        assertEquals(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED), removed.expiry)
        assertNull(removed.openedDate)
        // A batch that is not opened can get an opened date in the form.
        val closed = batch(null)
        assertEquals(date("2026-11-10"), BatchForm.of(closed, Locale.ROOT).copy(openedDate = date("2026-11-10")).action(closed, butter, areas, foods, today)?.openedDate)
    }

    @Test
    fun aScannedDateBringsItsDateTypeToTheEditForm() {
        val useBy = batch(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED, DateType.USE_BY))
        val form = BatchForm.of(useBy, Locale.ROOT)
        val bestBefore = form.withScannedDate(ScannedDate(date("2026-11-25"), DateType.BEST_BEFORE)).action(useBy, butter, areas, foods, today)
        assertEquals(ExpiryDate(date("2026-11-25"), ExpirySource.PRINTED, DateType.BEST_BEFORE), bestBefore?.expiry)
        // A read with no label words keeps the date type of the form.
        val noWords = form.withScannedDate(ScannedDate(date("2026-11-25"), null)).action(useBy, butter, areas, foods, today)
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
        val form = BatchForm.of(batch(null), Locale.ROOT)
        assertEquals(7, form.openedDays(product, areas, table))
        // The table has no opened days for the freezer, and none for a product with no food.
        assertNull(form.copy(storageAreaId = "freezer").openedDays(product, areas, table))
        assertNull(form.openedDays(milk, areas, table))
        assertNull(form.copy(storageAreaId = "gone").openedDays(product, areas, table))
    }

    @Test
    fun aBatchFormWithAProblemSavesNothing() {
        val original = batch(null)
        assertNull(BatchForm.of(original, Locale.GERMANY).copy(quantity = "").action(original, butter, areas, foods, today))
        assertNull(BatchForm.of(original, Locale.GERMANY).copy(storageAreaId = "gone").action(original, butter, areas, foods, today))
        assertEquals(1_500L, BatchForm.of(original, Locale.GERMANY).copy(quantity = "1,5").action(original, butter, areas, foods, today)?.quantity)
    }

    @Test
    fun theFormOfABatchWithAFractionInAnArabicLocaleCanSave() {
        // ar-EG writes the Arabic-Indic digits and the Arabic decimal sign (U+066B).
        val original = batch(null).copy(quantity = 1_500)
        val form = BatchForm.of(original, Locale.forLanguageTag("ar-EG"))
        assertNull(form.quantityError())
        assertEquals(1_500L, form.action(original, butter, areas, foods, today)?.quantity)
    }

    @Test
    fun aFormThatMovesTheBatchToAFreezerGivesItTheFrozenDateOfToday() {
        val original = batch(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED))
        val form = BatchForm.of(original, Locale.ROOT)
        assertNull(form.freezerMove(original, areas))
        val same = checkNotNull(form.copy(quantity = "100").action(original, butter, areas, foods, today))
        assertNull(same.frozenDate)
        assertNull(same.thawedDate)

        val moved = form.copy(storageAreaId = "freezer")
        assertEquals(FreezerMove.INTO, moved.freezerMove(original, areas))
        assertNull(moved.freezeProblem(original, butter, areas, foods, today))
        val frozen = checkNotNull(moved.action(original, butter, areas, foods, today))
        assertEquals(today, frozen.frozenDate)
        assertNull(frozen.thawedDate)
    }

    @Test
    fun aFormDoesNotMoveABatchToAFreezerAfterItsDateOrAfterItWasThawed() {
        // On its date, the batch can go into the freezer. One day after it, the form has a problem and saves nothing.
        val onDate = batch(ExpiryDate(today, ExpirySource.PRINTED))
        assertEquals(today, BatchForm.of(onDate, Locale.ROOT).copy(storageAreaId = "freezer").action(onDate, butter, areas, foods, today)?.frozenDate)
        val late = batch(ExpiryDate(date("2026-11-09"), ExpirySource.ESTIMATED))
        val lateForm = BatchForm.of(late, Locale.ROOT).copy(storageAreaId = "freezer")
        assertEquals(NoFreezeReason.AFTER_DATE, lateForm.freezeProblem(late, butter, areas, foods, today))
        assertNull(lateForm.action(late, butter, areas, foods, today))
        // A new date in the same form does not help: the check is for the batch as it is in the inventory.
        assertNull(lateForm.copy(expiry = ExpiryInput.Printed(date("2026-12-01"))).action(late, butter, areas, foods, today))
        // The form can save other values of a batch that is after its date.
        assertEquals(100_000L, BatchForm.of(late, Locale.ROOT).copy(quantity = "100").action(late, butter, areas, foods, today)?.quantity)

        val thawed = batch(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED)).copy(frozenDate = date("2026-11-02"), thawedDate = today)
        val thawedForm = BatchForm.of(thawed, Locale.ROOT).copy(storageAreaId = "freezer")
        assertEquals(NoFreezeReason.THAWED, thawedForm.freezeProblem(thawed, butter, areas, foods, today))
        assertNull(thawedForm.action(thawed, butter, areas, foods, today))
        // The person removed the two dates in the form: the move was a mistake. The batch can then go into the freezer.
        val removed = checkNotNull(thawedForm.copy(frozenDate = null, thawedDate = null).action(thawed, butter, areas, foods, today))
        assertEquals(today, removed.frozenDate)
        assertNull(removed.thawedDate)
    }

    @Test
    fun aFormThatMovesTheBatchOutOfAFreezerGivesItTheThawedDateOfToday() {
        val frozen = batch(ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED)).copy(storageAreaId = "freezer", frozenDate = date("2026-11-02"))
        val form = BatchForm.of(frozen, Locale.ROOT)
        assertEquals(date("2026-11-02"), form.frozenDate)
        val moved = form.copy(storageAreaId = "fridge")
        assertEquals(FreezerMove.OUT, moved.freezerMove(frozen, areas))
        assertNull(moved.freezeProblem(frozen, butter, areas, foods, today))
        val thawed = checkNotNull(moved.action(frozen, butter, areas, foods, today))
        assertEquals(date("2026-11-02"), thawed.frozenDate)
        assertEquals(today, thawed.thawedDate)
        // A batch that the person added to the freezer has no frozen date. It gets the thawed date also.
        val added = frozen.copy(frozenDate = null)
        val out = checkNotNull(BatchForm.of(added, Locale.ROOT).copy(storageAreaId = "fridge").action(added, butter, areas, foods, today))
        assertNull(out.frozenDate)
        assertEquals(today, out.thawedDate)
        // An edit that does not move the batch keeps the two dates, and the form can remove them.
        val both = frozen.copy(storageAreaId = "fridge", thawedDate = date("2026-11-08"))
        val kept = checkNotNull(BatchForm.of(both, Locale.ROOT).copy(quantity = "100").action(both, butter, areas, foods, today))
        assertEquals(date("2026-11-02") to date("2026-11-08"), kept.frozenDate to kept.thawedDate)
        val cleared = checkNotNull(BatchForm.of(both, Locale.ROOT).copy(frozenDate = null, thawedDate = null).action(both, butter, areas, foods, today))
        assertNull(cleared.frozenDate)
        assertNull(cleared.thawedDate)
    }
}
