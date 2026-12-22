// Check food choices, dates and the values that the add form saves.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.AfterDateClass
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
import com.cvke.fridge.lookup.ScanSource
import com.cvke.fridge.lookup.Scanned
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddFoodFormTest {
    private val today = date("2026-11-12")
    private val pantry = StorageArea("pantry-1", "Pantry", StorageKind.PANTRY, fixed = false)
    private val areas = listOf(StorageArea.fridge, StorageArea.freezer, pantry)

    private val butter = Food("f-butter", "Butter", null, Category.DAIRY, listOf("butter"), mapOf(StorageKind.FRIDGE to 30, StorageKind.FREEZER to 180), StorageKind.FRIDGE)
    private val hardCheese = Food("f-hard", "Cheese", "hard such as cheddar", Category.DAIRY, listOf("cheese", "cheddar"), mapOf(StorageKind.FRIDGE to 180))
    private val softCheese = Food("f-soft", "Cheese", "soft such as brie", Category.DAIRY, listOf("cheese", "brie"), mapOf(StorageKind.FRIDGE to 7))
    private val peanutButter = Food(
        "f-peanut", "Peanut butter", null, Category.CONDIMENT, listOf("peanut butter"),
        mapOf(StorageKind.PANTRY to 180), StorageKind.PANTRY, afterDate = AfterDateClass.CHECK,
    )
    private val foods = FoodTable(listOf(butter, hardCheese, softCheese, peanutButter))

    private val milk = Product("p-milk", "Whole milk", Category.DAIRY, MeasureUnit.L, null, null)
    private val products = listOf(milk)

    private fun date(text: String) = checkNotNull(CalendarDate.parse(text))

    private fun estimated(text: String) = ExpiryDate(date(text), ExpirySource.ESTIMATED)

    @Test
    fun twoKindsOfCheeseKeepTheirOwnDatesInEitherOrder() {
        for ((first, second) in listOf(hardCheese to softCheese, softCheese to hardCheese)) {
            val known = Product("cheese", "Cheese", first.category, MeasureUnit.PCS, null, first.id)
            val form = AddFoodForm().withSuggestion(Suggestion.OfFood(second), foods, areas)
            val action = checkNotNull(form.action(listOf(known), areas, foods, today))
            assertNull(action.productId)
            assertEquals(second.id, action.foodId)
            assertEquals(foods.estimate(second.id, StorageKind.FRIDGE, today), action.expiry)
        }
    }

    @Test
    fun duplicateNamesCannotSelectOneFoodByItsPosition() {
        val other = milk.copy(id = "earlier", unit = MeasureUnit.ML)
        val index = FoodSuggestions.Products(listOf(other, milk))
        val form = AddFoodForm().withName("Whole milk", foods, areas)
        assertEquals(listOf(other, milk), index.withName(" whole MILK "))
        assertNull(form.product(index))
        val selected = form.selecting(Suggestion.OfProduct(milk), foods, areas)
        assertEquals(milk, selected.product(index))
        assertEquals(milk.id, selected.action(index, areas, foods, today)?.productId)
    }

    @Test
    fun aSavedChoiceConvertsOnlyCompatibleAmountsAndKeepsTheNewPackageDetails() {
        val values = AgainValues("freezer", 750L)
        val shop = AddFoodForm(quantity = "2", quantityEdited = true)
            .withArea("pantry-1").withNote("Tomorrow").withExpiry(ExpiryInput.Printed(today))
        val switched = shop.chooseSaved(milk, values, foods, areas, ',')
        assertEquals("0,75", switched.quantity)
        assertEquals(MeasureUnit.L, switched.unit)
        val action = checkNotNull(switched.action(products, areas, foods, today))
        assertEquals("pantry-1", action.storageAreaId)
        assertEquals("Tomorrow", action.note)
        assertEquals(ExpiryDate(today, ExpirySource.PRINTED), action.expiry)
        val exact = shop.copy(unit = MeasureUnit.ML, quantity = "250").chooseSaved(milk, values, foods, areas, ',')
        assertEquals("0,25", exact.quantity)
        val inexact = shop.copy(unit = MeasureUnit.ML, quantity = "250.1").chooseSaved(milk, values, foods, areas, ',')
        assertEquals("0,75", inexact.quantity)
        val same = shop.copy(unit = MeasureUnit.L).chooseSaved(milk, values, foods, areas, ',')
        assertEquals("2", same.quantity)
    }

    @Test
    fun aGeneratedTypeNameNeedsTheSameFoodTypeToBeOfferedAgain() {
        val cheese = milk.copy(name = "Cheese", foodId = hardCheese.id)
        val second = cheese.copy(id = "second", name = "Cheese (soft such as brie)", foodId = softCheese.id)
        val wrong = second.copy(id = "wrong", foodId = null)
        val saved = FoodSuggestions.Products(listOf(cheese, wrong, second))
        val typed = AddFoodForm().withName("cheese", foods, areas)
        assertEquals(listOf(cheese, second), typed.savedChoices(saved, foods, 6))
        assertEquals(listOf(cheese), typed.savedChoices(saved, foods, 1))
        assertEquals(emptyList<Product>(), typed.copy(barcode = "12345678").savedChoices(saved, foods, 6))
    }

    @Test
    fun selectingARecentFoodDoesNotOverwriteManualValues() {
        val form = AddFoodForm(quantity = "3").withArea("freezer").withExpiry(ExpiryInput.Printed(today))
            .copy(dateType = DateType.USE_BY, quantityEdited = true)
            .withSuggestion(Suggestion.OfProduct(milk), foods, areas).again(AgainValues("fridge", 1000), '.')
        val action = checkNotNull(form.action(products, areas, foods, today))
        assertEquals("freezer", action.storageAreaId)
        assertEquals(3000L, action.quantity)
        assertEquals(ExpiryDate(today, ExpirySource.PRINTED, DateType.USE_BY), action.expiry)
    }

    @Test
    fun aNameOfOneFoodGetsThatFoodAndItsCategory() {
        val form = AddFoodForm().withName("butter", foods, areas)
        assertEquals("f-butter", form.foodId)
        assertEquals(Category.DAIRY, form.category)

        assertEquals(estimated("2026-12-12"), form.estimate(areas, foods, today))
    }

    @Test
    fun aNameOfMoreThanOneFoodNeedsAChoice() {
        val typed = AddFoodForm().withName("Cheese", foods, areas)
        assertNull(typed.foodId)
        assertNull(typed.estimate(areas, foods, today))
        assertEquals(listOf("f-hard", "f-soft"), typed.choices)
        assertEquals(emptyList<Suggestion>(), typed.suggestions(products, foods))

        val selected = typed.withChoice(softCheese, foods, areas)
        assertEquals("Cheese", selected.name)
        assertEquals(estimated("2026-11-19"), selected.estimate(areas, foods, today))

        assertEquals(emptyList<Suggestion>(), selected.suggestions(products, foods))
    }

    @Test
    fun theFoodStaysWhileTheNameFitsIt() {
        val selected = AddFoodForm().withSuggestion(Suggestion.OfFood(hardCheese), foods, areas)
        assertEquals("f-hard", selected.withName("Cheddar", foods, areas).foodId)
        assertNull(selected.withName("Bread", foods, areas).foodId)
        assertNull(selected.withName("", foods, areas).foodId)
    }

    @Test
    fun aCategoryThatThePersonSelectedStays() {
        val form = AddFoodForm(category = Category.LEFTOVERS, categoryChosen = true).withName("Butter", foods, areas)
        assertEquals(Category.LEFTOVERS, form.category)
    }

    @Test
    fun aChangeOfTheStorageAreaGivesANewEstimateAndKeepsAPrintedDate() {
        val form = AddFoodForm().withName("Butter", foods, areas)
        val frozen = form.copy(storageAreaId = "freezer")
        assertEquals(estimated("2027-05-11"), ExpiryChoice.expiry(frozen.expiry, frozen.estimate(areas, foods, today)))

        assertNull(form.copy(storageAreaId = "pantry-1").estimate(areas, foods, today))

        val printed = form.copy(expiry = ExpiryInput.Printed(date("2026-11-20"))).copy(storageAreaId = "freezer")
        assertEquals(
            ExpiryDate(date("2026-11-20"), ExpirySource.PRINTED),
            printed.action(products, areas, foods, today)?.expiry,
        )
    }

    @Test
    fun theNameOfAProductInTheInventoryAddsABatchToIt() {
        val form = AddFoodForm(quantity = "1,5", unit = MeasureUnit.PCS, category = Category.OTHER).withName("  whole   MILK ", foods, areas)
        val action = checkNotNull(form.action(products, areas, foods, today))
        assertEquals("p-milk", action.productId)
        assertEquals("Whole milk", action.name)
        assertEquals(MeasureUnit.L, action.unit)
        assertEquals(Category.DAIRY, action.category)
        assertEquals(1_500L, action.quantity)
        assertEquals(emptyList<Suggestion>(), form.suggestions(products, foods))
    }

    @Test
    fun aNewFoodSavesTheCleanNameAndTheValuesOfTheForm() {
        val form = AddFoodForm(quantity = "250", unit = MeasureUnit.G, storageAreaId = "pantry-1").withName(" Peanut  butter ", foods, areas)
        val action = checkNotNull(form.action(products, areas, foods, today))
        assertNull(action.productId)
        assertEquals("Peanut butter", action.name)
        assertEquals("f-peanut", action.foodId)
        assertEquals(Category.CONDIMENT, action.category)
        assertEquals(estimated("2027-05-11"), action.expiry)
        assertNull(form.copy(expiry = ExpiryInput.None).action(products, areas, foods, today)?.expiry)
    }

    @Test
    fun theNoteOfASelectedProductIsInTheFieldUntilTheNameChanges() {
        val jam = Product("p-jam", "Jam", Category.CONDIMENT, null, null, null, note = "For the cake")
        val all = listOf(milk, jam)
        val selected = AddFoodForm().withName("ja", foods, areas).withSuggestion(Suggestion.OfProduct(jam), foods, areas)
        assertEquals("For the cake", selected.note)

        assertEquals("", selected.withName("Jams", foods, areas).note)
        val typed = selected.withNote("Opened").withName("Jams", foods, areas)
        assertEquals("Opened", typed.note)
        assertEquals("Opened", typed.withSuggestion(Suggestion.OfProduct(jam), foods, areas).note)

        assertEquals("For the cake", AddFoodForm.again(jam, AgainValues(null, null), "fridge", '.').note)

        assertEquals("Opened", AddFoodForm(name = "Jam", note = " Opened \n").action(all, areas, foods, today)?.note)
        assertNull(AddFoodForm(name = "Jam", note = "  ").action(all, areas, foods, today)?.note)
    }

    @Test
    fun aFormWithAProblemSavesNothing() {
        for (name in listOf("  ", "\u200B", "\u2066\u200D", "\u0301")) {
            assertEquals(NameError.EMPTY, AddFoodForm(name = name).nameError())
        }
        for (name in listOf("شاي", "寿司", "Crème", "🥕")) {
            assertNull(AddFoodForm(name = name).nameError())
        }
        assertEquals(NameError.TOO_LONG, AddFoodForm(name = "a".repeat(81)).nameError())
        assertNull(AddFoodForm(name = " ").action(products, areas, foods, today))
        assertNull(AddFoodForm(name = "Rice", quantity = "0").action(products, areas, foods, today))
        assertNull(AddFoodForm(name = "Rice", storageAreaId = "gone").action(products, areas, foods, today))
    }

    @Test
    fun theNextFormKeepsOnlyTheStorageArea() {
        val form = AddFoodForm(quantity = "3", checked = true).withName("Butter", foods, areas).withArea("freezer")
        assertEquals(AddFoodForm(storageAreaId = "freezer"), form.next())
    }

    @Test
    fun theFirstStorageAreaIsTheOpenTabThenTheLastOneUsedThenTheFridge() {
        assertEquals("freezer", AddFoodForm.startArea("pantry-1", "freezer", areas))
        assertEquals("pantry-1", AddFoodForm.startArea("pantry-1", "deleted", areas))
        assertEquals("freezer", AddFoodForm.startArea(null, "freezer", areas))
        assertEquals("freezer", AddFoodForm.startArea("deleted", "freezer", areas))
        assertEquals("fridge", AddFoodForm.startArea(null, null, areas))
    }

    @Test
    fun aFoodSelectsAnAreaOfItsUsualStorageKindAndANameWithNoFoodGoesBackToTheStartArea() {
        val start = AddFoodForm(storageAreaId = "freezer")
        val withButter = start.withName("Butter", foods, areas)
        assertEquals("fridge", withButter.storageAreaId)
        assertEquals("pantry-1", start.withSuggestion(Suggestion.OfFood(peanutButter), foods, areas).storageAreaId)
        assertEquals("freezer", withButter.withName("Bread", foods, areas).storageAreaId)

        assertEquals("freezer", start.withSuggestion(Suggestion.OfFood(softCheese), foods, areas).storageAreaId)
    }

    @Test
    fun theStartAreaStaysWhenItHasTheUsualKindAndAKindWithNoAreaKeepsTheStartArea() {
        val garage = StorageArea("garage", "Garage fridge", StorageKind.FRIDGE, fixed = false)
        val withGarage = areas + garage
        assertEquals("garage", AddFoodForm(storageAreaId = "garage").withName("Butter", foods, withGarage).storageAreaId)
        assertEquals("fridge", AddFoodForm(storageAreaId = "freezer").withName("Butter", foods, withGarage).storageAreaId)

        assertEquals("fridge", AddFoodForm.areaOfKind(StorageKind.FRIDGE, "pantry-1", listOf(garage, StorageArea.fridge)))

        val noPantry = listOf(StorageArea.fridge, StorageArea.freezer)
        assertEquals("freezer", AddFoodForm(storageAreaId = "freezer").withName("Peanut butter", foods, noPantry).storageAreaId)
    }

    @Test
    fun anAreaThatThePersonSelectedStaysWhenTheFoodChanges() {
        val form = AddFoodForm().withArea("freezer").withName("Peanut butter", foods, areas)
        assertEquals("freezer", form.storageAreaId)
        assertEquals("freezer", form.withName("Butter", foods, areas).storageAreaId)
    }

    @Test
    fun aScanWithAFoodGetsTheAreaOfItsUsualStorageKind() {
        val scan = Scanned("1", ScanSource.FOUND, "Skippy", "condiment", "f-peanut")
        assertEquals("pantry-1", AddFoodForm.scanned(scan, "fridge", '.').withUsualArea(foods, areas).storageAreaId)
    }

    @Test
    fun theStorageHintOfAScanComesBeforeTheUsualStorageKindOfTheFood() {
        val scan = Scanned("1", ScanSource.FOUND, "Peanut butter ice", "other", "f-peanut", storageKind = "freezer")
        val form = AddFoodForm.scanned(scan, "fridge", '.').withUsualArea(foods, areas)
        assertEquals("freezer", form.storageAreaId)

        assertEquals("freezer", form.withName("Butter", foods, areas).storageAreaId)
        assertEquals("freezer", form.withName("Bread", foods, areas).storageAreaId)

        assertEquals("pantry-1", form.withArea("pantry-1").withName("Butter", foods, areas).storageAreaId)

        val noPantry = listOf(StorageArea.fridge, StorageArea.freezer)
        val pantryScan = Scanned("2", ScanSource.FOUND, "Cereal", storageKind = "pantry")
        assertEquals("freezer", AddFoodForm.scanned(pantryScan, "freezer", '.').withUsualArea(foods, noPantry).storageAreaId)

        assertNull(form.next().hintKind)
    }

    @Test
    fun theStorageTextOfAScanGoesIntoTheActionAndTheFormHasTheStorageTips() {
        val scan = Scanned("1", ScanSource.FOUND, "Président Butter", "dairy", "f-butter", storageText = "Keep at max. 7°C.")
        val form = AddFoodForm.scanned(scan, "fridge", '.')
        assertEquals("Keep at max. 7°C.", form.action(products, areas, foods, today)?.storageText)
        val advice = checkNotNull(form.storageAdvice(products, foods))
        assertEquals("Keep at max. 7°C.", advice.packageText)
        assertEquals("Butter", advice.general?.foodName)
        assertEquals(listOf(StorageKind.FRIDGE, StorageKind.FREEZER), advice.general?.kinds?.map { it.kind })

        val typed = AddFoodForm().withName("Butter", foods, areas)
        assertNull(typed.storageAdvice(products, foods)?.packageText)
        assertEquals("Butter", typed.storageAdvice(products, foods)?.general?.foodName)
        assertNull(AddFoodForm().withName("Mystery", foods, areas).storageAdvice(products, foods))

        val saved = milk.copy(storageText = "Store cold.")
        assertEquals("Store cold.", AddFoodForm().withName("Whole milk", foods, areas).storageAdvice(listOf(saved), foods)?.packageText)

        assertNull(form.next().storageText)
    }

    @Test
    fun aScanFillsInTheFormAndTheBarcodeGoesIntoTheAction() {
        val scan = Scanned("3017620422003", ScanSource.FOUND, "Nutella", "condiment", null, 400_000, "g")
        val form = AddFoodForm.scanned(scan, "pantry-1", ',')
        assertEquals(
            AddFoodForm(
                name = "Nutella",
                lookup = AddFoodForm.Lookup(emptyList(), Category.CONDIMENT),
                category = Category.CONDIMENT,
                quantity = "400",
                unit = MeasureUnit.G,
                unitSpecified = true,
                storageAreaId = "pantry-1",
                barcode = "3017620422003",
            ),
            form,
        )
        assertEquals("3017620422003", form.action(products, areas, foods, today)?.barcode)

        assertEquals("1,5", AddFoodForm.scanned(scan.copy(quantity = 1_500, unit = "l"), "fridge", ',').quantity)

        assertNull(form.next().barcode)
    }

    @Test
    fun aScanWithNoValuesKeepsTheStartValuesAndTheBarcode() {
        val notFound = AddFoodForm.scanned(Scanned("5449000000996", ScanSource.NOT_FOUND), "fridge", '.')
        assertEquals(AddFoodForm(storageAreaId = "fridge", barcode = "5449000000996"), notFound)

        assertEquals("1", AddFoodForm.scanned(Scanned("1", ScanSource.FOUND, "Rice", quantity = 500_000), "fridge", '.').quantity)
    }

    @Test
    fun theFoodOfAScanGivesTheEstimatedDate() {
        val scanned = AddFoodForm.scanned(Scanned("1", ScanSource.FOUND, "Président Butter", "dairy", "f-butter"), "fridge", '.')
        assertEquals(estimated("2026-12-12"), scanned.estimate(areas, foods, today))
        assertEquals(estimated("2026-12-12"), scanned.action(products, areas, foods, today)?.expiry)
    }

    @Test
    fun thePrintedDateOfAGs1BarcodeIsThePrintedDateOfTheForm() {
        val scan = Scanned("1", ScanSource.FOUND, "Président Butter", "dairy", "f-butter", printedDate = "2027-01-31", printedDateKind = DateKind.BEST_BEFORE)
        val scanned = AddFoodForm.scanned(scan, "fridge", '.')
        assertEquals(ExpiryInput.Printed(checkNotNull(CalendarDate.parse("2027-01-31"))), scanned.expiry)

        assertEquals(DateType.BEST_BEFORE, scanned.dateType)
        assertEquals(ExpiryDate(date("2027-01-31"), ExpirySource.PRINTED, DateType.BEST_BEFORE), scanned.action(products, areas, foods, today)?.expiry)

        val expiration = AddFoodForm.scanned(scan.copy(printedDateKind = DateKind.EXPIRATION), "fridge", '.')
        assertEquals(ExpiryDate(date("2027-01-31"), ExpirySource.PRINTED, DateType.USE_BY), expiration.action(products, areas, foods, today)?.expiry)

        assertEquals(ExpiryInput.Suggested, AddFoodForm.scannedExpiry(scan.copy(printedDate = "2027-02-30")))
        assertNull(AddFoodForm.scannedDateType(scan.copy(printedDate = "2027-02-30")))
        assertNull(AddFoodForm.scannedDateType(null))
    }

    @Test
    fun theDateTypeIsSavedOnlyWithAPrintedDate() {
        val form = AddFoodForm(name = "Butter", foodId = "f-butter", dateType = DateType.USE_BY)

        assertEquals(estimated("2026-12-12"), form.action(products, areas, foods, today)?.expiry)
        assertNull(form.withExpiry(ExpiryInput.None).action(products, areas, foods, today)?.expiry)

        val printed = AddFoodForm(name = "Butter", foodId = "f-butter").withExpiry(ExpiryInput.Printed(date("2026-12-01")))

        assertEquals(ExpiryDate(date("2026-12-01"), ExpirySource.PRINTED), printed.action(products, areas, foods, today)?.expiry)
        val useBy = printed.copy(dateType = DateType.USE_BY)
        assertEquals(ExpiryDate(date("2026-12-01"), ExpirySource.PRINTED, DateType.USE_BY), useBy.action(products, areas, foods, today)?.expiry)

        assertEquals(DateType.USE_BY, useBy.withExpiry(ExpiryInput.Printed(date("2026-12-05"))).dateType)
        val again = useBy.withExpiry(ExpiryInput.Suggested).withExpiry(ExpiryInput.Printed(date("2026-12-05")))
        assertEquals(ExpiryDate(date("2026-12-05"), ExpirySource.PRINTED), again.action(products, areas, foods, today)?.expiry)
    }

    @Test
    fun aScannedDateBringsItsDateTypeAndAReadWithNoLabelWordsKeepsTheSelection() {
        val form = AddFoodForm(name = "Butter")
        val bestBefore = form.withScannedDate(ScannedDate(date("2027-03-12"), DateType.BEST_BEFORE))
        assertEquals(ExpiryDate(date("2027-03-12"), ExpirySource.PRINTED, DateType.BEST_BEFORE), bestBefore.action(products, areas, foods, today)?.expiry)

        val second = bestBefore.withScannedDate(ScannedDate(date("2027-03-13"), null))
        assertEquals(ExpiryDate(date("2027-03-13"), ExpirySource.PRINTED, DateType.BEST_BEFORE), second.action(products, areas, foods, today)?.expiry)

        assertEquals(ExpiryDate(date("2027-03-13"), ExpirySource.PRINTED), form.withScannedDate(ScannedDate(date("2027-03-13"), null)).action(products, areas, foods, today)?.expiry)

        assertNull(bestBefore.next().dateType)
    }

    @Test
    fun suggestionsHaveProductsFirstAndThenFoodsByHowWellTheNameAgrees() {
        val found = FoodSuggestions.find("bu", listOf(Product("p-buns", "Burger buns", Category.BAKERY, null, null, null)), foods)
        assertEquals(
            listOf("Burger buns", "Butter", "Peanut butter"),
            found.map { if (it is Suggestion.OfProduct) it.product.name else (it as Suggestion.OfFood).food.name },
        )
        assertEquals(emptyList<Suggestion>(), FoodSuggestions.find("b", products, foods))
    }
}
