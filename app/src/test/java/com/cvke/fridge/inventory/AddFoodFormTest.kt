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
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.lookup.LookedUpProduct
import com.cvke.fridge.lookup.ScanSource
import com.cvke.fridge.lookup.Scanned
import com.cvke.fridge.lookup.ScannedFoods
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** The form that adds food: the food of a name, the estimated date, and what the form saves. */
class AddFoodFormTest {
    private val today = date("2026-11-12")
    private val pantry = StorageArea("pantry-1", "Pantry", StorageKind.PANTRY, fixed = false)
    private val areas = listOf(StorageArea.fridge, StorageArea.freezer, pantry)

    private val butter = Food("f-butter", "Butter", null, Category.DAIRY, listOf("butter"), mapOf(StorageKind.FRIDGE to 30, StorageKind.FREEZER to 180), StorageKind.FRIDGE)
    private val hardCheese = Food("f-hard", "Cheese", "hard such as cheddar", Category.DAIRY, listOf("cheese", "cheddar"), mapOf(StorageKind.FRIDGE to 180))
    private val softCheese = Food("f-soft", "Cheese", "soft such as brie", Category.DAIRY, listOf("cheese", "brie"), mapOf(StorageKind.FRIDGE to 7))
    // The peanut butter of the real table has the after-date class "check". A food of the class "strict" with days for
    // the pantry only is a shelf-stable form, and a name must state that form (step 9 of the rule of FoodMatch).
    private val peanutButter = Food(
        "f-peanut", "Peanut butter", null, Category.CONDIMENT, listOf("peanut butter"), mapOf(StorageKind.PANTRY to 180), StorageKind.PANTRY,
        afterDate = AfterDateClass.CHECK,
    )
    private val foods = FoodTable(listOf(butter, hardCheese, softCheese, peanutButter))

    private val milk = Product("p-milk", "Whole milk", Category.DAIRY, MeasureUnit.L, null, null)
    private val products = listOf(milk)

    private fun date(text: String) = checkNotNull(CalendarDate.parse(text))

    private fun estimated(text: String) = ExpiryDate(date(text), ExpirySource.ESTIMATED)

    @Test
    fun aNameOfOneFoodGetsThatFoodAndItsCategory() {
        val form = AddFoodForm().withName("butter", foods, areas)
        assertEquals("f-butter", form.foodId)
        assertEquals(Category.DAIRY, form.category)
        // The date is the estimate for the Fridge. It is not today.
        assertEquals(estimated("2026-12-12"), form.estimate(products, areas, foods, today))
    }

    @Test
    fun aNameOfMoreThanOneFoodGetsAFoodOnlyFromAChoiceOfThePerson() {
        val typed = AddFoodForm().withName("Cheese", foods, areas)
        assertNull(typed.foodId)
        assertNull(typed.estimate(products, areas, foods, today))
        // The name fits the two cheeses equally: they are the forms of "Which one is it?", in the order of the table.
        // A food is not in the forms and in the suggestions at the same time.
        assertEquals(listOf(hardCheese, softCheese), typed.forms(products, foods))
        assertEquals(emptyList<Suggestion>(), typed.suggestions(products, foods))
        // The person can save with no choice: the food has no food and no estimate, as before.
        val saved = checkNotNull(typed.action(products, areas, foods, today))
        assertNull(saved.foodId)
        assertNull(saved.expiry)

        // A form that the person selects gives the food. The name stays, and the list of suggestions stays closed.
        val selected = typed.withChoice(softCheese, foods, areas)
        assertEquals("Cheese", selected.name)
        assertEquals("f-soft", selected.foodId)
        assertEquals(estimated("2026-11-19"), selected.estimate(products, areas, foods, today))
        assertEquals(listOf(hardCheese, softCheese), selected.forms(products, foods))
        assertEquals(emptyList<Suggestion>(), selected.suggestions(products, foods))
        // A different form replaces the food. A second tap on the selected form removes the choice.
        assertEquals("f-hard", selected.withChoice(hardCheese, foods, areas).foodId)
        val removed = selected.withChoice(softCheese, foods, areas)
        assertNull(removed.foodId)
        assertNull(removed.estimate(products, areas, foods, today))
        assertEquals(listOf(hardCheese, softCheese), removed.forms(products, foods))

        // A suggestion is a choice of the person also. The form then shows the forms of the name of the food.
        val suggested = AddFoodForm().withSuggestion(Suggestion.OfFood(softCheese), foods, areas)
        assertEquals("Cheese", suggested.name)
        assertEquals(estimated("2026-11-19"), suggested.estimate(products, areas, foods, today))
        assertEquals(listOf(hardCheese, softCheese), suggested.forms(products, foods))
        // The name is complete, so the list of suggestions closes.
        assertEquals(emptyList<Suggestion>(), suggested.suggestions(products, foods))
        // The name of a product in the inventory has no forms: the product has its food.
        val cheese = Product("p-cheese", "Cheese", Category.DAIRY, null, null, "f-hard")
        assertEquals(emptyList<Food>(), typed.forms(listOf(cheese), foods))
        // The form for the next food has no forms.
        assertEquals(emptyList<String>(), typed.next().choices)
    }

    @Test
    fun theFoodStaysWhileTheNameFitsIt() {
        val selected = AddFoodForm().withSuggestion(Suggestion.OfFood(hardCheese), foods, areas)
        assertEquals("f-hard", selected.withName("Cheddar", foods, areas).foodId)
        assertNull(selected.withName("Bread", foods, areas).foodId)
        assertNull(selected.withName("", foods, areas).foodId)
    }

    /** Issue 5, with the real table of foods: the food of a suggestion goes away when the name becomes a different food. */
    @Test
    fun aNameForADifferentFoodRemovesTheFoodAndThenTheNameIsLookedUp() {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        fun renamed(foodId: String, name: String): String? =
            AddFoodForm().withSuggestion(Suggestion.OfFood(checkNotNull(table.food(foodId))), table, areas).withName(name, table, areas).foodId
        // The six cases of the issue. A name that identifies one food gets that food: "pickle" is an alias of the
        // pickles. "Egg" fits three forms of the eggs, so the eggplant goes away and no form of the eggs comes.
        assertNull(renamed("fk-335", "Eggs"))
        assertNull(renamed("fk-284", "Egg"))
        assertNull(renamed("fk-174", "Raw beef meat"))
        assertNull(renamed("fk-461", "Flour"))
        assertEquals("fk-353", renamed("fk-479", "Pickle"))
        assertNull(renamed("fk-146", "Cat food"))
        // "Rice" and then "Rice pudding": the white rice (730 days) does not stay.
        val rice = AddFoodForm().withSuggestion(Suggestion.OfFood(checkNotNull(table.food("fk-338"))), table, areas)
        assertEquals("fk-338", rice.withName("rice ", table, areas).foodId)
        assertNull(rice.withName("Rice pudding", table, areas).foodId)
        // "Rice p" fits the forms of the rice equally, and the white rice that the person selected is one of them:
        // it stays (ADR 0019 in the cvkefridge repository). Before that decision, such a name removed the food.
        val typing = rice.withName("Rice p", table, areas)
        assertEquals("fk-338", typing.foodId)
        assertEquals(true, "fk-338" in typing.choices)
        // The whole chicken becomes the chicken thighs, from the alias.
        assertEquals("fk-118", renamed("fk-113", "Chicken thighs"))
        // The same food in other words stays.
        assertEquals("fk-3", renamed("fk-3", "Cheddar"))
        assertEquals("fk-1", renamed("fk-1", "Salted butter"))
    }

    /** The form of a scan keeps the tags of the product: a name edit gets the result of the new name and the tags. */
    @Test
    fun aNameEditAfterAScanUsesTheTagsOfTheScan() {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        val tags = listOf("en:meats", "en:prepared-meats", "en:hot-dogs")
        val scan = Scanned("1", ScanSource.FOUND, "Würstchen", "meat", tags = tags, choices = listOf("fk-98"))
        val form = AddFoodForm.scanned(scan, StorageArea.fridge.id, Locale.UK)
        assertEquals(tags, form.tags)
        // The name has no food of the table. The tag "en:hot-dogs" gave the hot dogs as the one form to select, and
        // it gives them again. The app gives no food by itself.
        val longer = form.withName("Würstchen XXL", table, areas)
        assertNull(longer.foodId)
        assertEquals(listOf("fk-98"), longer.choices)
        // The person selects the hot dogs. They stay while the tags give them.
        val chosen = form.withChoice(checkNotNull(table.food("fk-98")), table, areas)
        assertEquals("fk-98", chosen.withName("Würstchen XXL", table, areas).foodId)
        assertEquals("fk-98", chosen.withName("Würstchen XXL", table, areas).withName("Würstchen", table, areas).foodId)
        // A name that names the food gets it by itself.
        assertEquals("fk-98", form.withName("Hot dogs XXL", table, areas).foodId)
        // With no tags, the name alone gives no food and no form.
        val noTags = form.copy(tags = emptyList()).withName("Würstchen XXL", table, areas)
        assertNull(noTags.foodId)
        assertEquals(emptyList<String>(), noTags.choices)
        // With the tag of a second food ("en:sausages"), the two tags name two foods, and a name with no word of a food
        // gets no food and no form, in each order of the tags.
        val twoFoods = form.copy(tags = tags + "en:sausages").withName("Würstchen XXL", table, areas)
        assertNull(twoFoods.foodId)
        assertEquals(emptyList<String>(), twoFoods.choices)
        // A name that is the name of a different food gets no food: the name edit of a scan uses the rule for a scan
        // with the tags, and the tofu is not a food of these tags. The person selects it from the suggestions.
        val tofu = form.withName("Tofu", table, areas)
        assertNull(tofu.foodId)
        assertEquals("fk-168", tofu.suggestions(emptyList(), table).filterIsInstance<Suggestion.OfFood>().first().food.id)
        // A name that conflicts with the tags gets no food: "Sausages" is a different food with several forms.
        assertNull(form.withName("Sausages", table, areas).foodId)
        // A name that contradicts the food clears it: the eggs in the shell are not eggs without shell.
        val eggTags = listOf("en:eggs", "en:chicken-eggs")
        val eggs = AddFoodForm.scanned(Scanned("2", ScanSource.FOUND, "Free Range Large Eggs", "dairy", "fk-21", tags = eggTags), StorageArea.fridge.id, Locale.UK)
        assertEquals("fk-21", eggs.withName("Free Range Large Eggs 12", table, areas).foodId)
        assertNull(eggs.withName("Eggs without shell", table, areas).foodId)
        // The form for the next food has no tags.
        assertEquals(emptyList<String>(), form.next().tags)
    }

    /** A name edit gives a food with the rule for a scan. Spaces and capital letters alone give no food. */
    @Test
    fun aNameEditGivesAFoodOnlyWhenTheWordsIdentifyItAndASpaceGivesNone() {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        // A scan with no category from its tags has no food. A space at the end does not give it one.
        val scanned = AddFoodForm.scanned(Scanned("1", ScanSource.FOUND, "Butter"), StorageArea.fridge.id, Locale.UK)
        assertNull(scanned.foodId)
        val spaced = scanned.withName("Butter ", table, areas)
        assertNull(spaced.foodId)
        assertNull(spaced.withName(" butter", table, areas).foodId)
        assertNull(spaced.estimate(emptyList(), areas, table, today))
        // The person can select the food from the suggestions.
        val butter = spaced.suggestions(emptyList(), table).filterIsInstance<Suggestion.OfFood>().first { it.food.id == "fk-1" }
        assertEquals("fk-1", spaced.withSuggestion(butter, table, areas).foodId)
        // A different name that identifies one food gets it.
        assertEquals("fk-1", AddFoodForm().withName("Butter", table, areas).foodId)
        assertEquals("fk-33", AddFoodForm().withName("Yoghurt", table, areas).foodId)
        // A name that fits several forms gets no food: the eggs, the cheddar, and the smoked salmon.
        assertNull(AddFoodForm().withName("Egg", table, areas).foodId)
        assertNull(AddFoodForm().withName("Cheddar", table, areas).foodId)
        assertNull(AddFoodForm().withName("Smoked salmon", table, areas).foodId)
        // The form that the person selected stays for its alias.
        val smoked = AddFoodForm().withSuggestion(Suggestion.OfFood(checkNotNull(table.food("fk-167"))), table, areas)
        assertEquals("fk-167", smoked.withName("Smoked salmon", table, areas).foodId)
        assertNull(smoked.withName("Hot Smoked Salmon Vacuum Pack", table, areas).foodId)
    }

    /** Review 4, finding 6: a name that the person typed before the app read the table of foods gets its result with the table. */
    @Test
    fun aNameThatWasTypedBeforeTheTableWasReadGetsItsResultWhenTheTableIsThere() {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        val empty = FoodTable(emptyList())
        // The screens show the form with a table that has no foods: no food, no forms, and no suggestions.
        val early = AddFoodForm().withName("Eggs", empty, areas)
        assertNull(early.foodId)
        assertEquals(emptyList<String>(), early.choices)
        // With the table, the same name has its forms. A name edit with the same name does not compute it again.
        assertEquals(emptyList<String>(), early.withName("Eggs", table, areas).choices)
        assertEquals(listOf("fk-21", "fk-22", "fk-23"), early.withTable(table, areas).choices)
        // A name that identifies one food gets the food, its category, and its storage area.
        val butter = AddFoodForm().withName("Butter", empty, areas).withTable(table, areas)
        assertEquals("fk-1", butter.foodId)
        assertEquals(Category.DAIRY, butter.category)
        // A scan before the table has no food. With the table, it gets the result of its name and its tags.
        val scan = AddFoodForm.scanned(ScannedFoods.found("1", LookedUpProduct("Butter", null, null, listOf("en:dairies", "en:butters"), null), empty, hints), StorageArea.fridge.id, Locale.UK)
        assertNull(scan.foodId)
        assertEquals("fk-1", scan.withTable(table, areas).foodId)
        // A form with a food, a form with forms, a form with no name, and a table with no foods: no change.
        val chosen = AddFoodForm().withSuggestion(Suggestion.OfFood(checkNotNull(table.food("fk-3"))), table, areas)
        assertEquals(chosen, chosen.withTable(table, areas))
        val listed = AddFoodForm().withName("Eggs", table, areas)
        assertEquals(listed, listed.withTable(table, areas))
        assertEquals(AddFoodForm(), AddFoodForm().withTable(table, areas))
        assertEquals(early, early.withTable(empty, areas))
        // A note that the person typed stays.
        assertEquals("cold", early.withNote("cold").withTable(table, areas).note)
    }

    private val hints = StorageHints(afterOpening = emptyList(), tags = emptyMap())

    /** The form of a product that Open Food Facts found, as the scan gives it. */
    private fun scanned(table: FoodTable, name: String, vararg tags: String): AddFoodForm =
        AddFoodForm.scanned(ScannedFoods.found("1", LookedUpProduct(name, null, null, tags.toList(), null), table, hints), StorageArea.fridge.id, Locale.UK)

    /** ADR 0019 in the cvkefridge repository: words that fit several forms give the forms, and the person selects one. */
    @Test
    fun aScanThatFitsSeveralFormsHasNoFoodUntilThePersonSelectsOne() {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        val form = scanned(table, "Mature Cheddar", "en:dairies", "en:cheeses", "en:cheddar-cheese").withUsualArea(table, areas)
        // "cheddar" is the hard cheese (180 days) and the shredded cheese (30 days). No form is selected in advance.
        assertEquals(listOf("fk-3", "fk-5"), form.choices)
        assertEquals(listOf("fk-3", "fk-5"), form.forms(emptyList(), table).map { it.id })
        assertNull(form.foodId)
        assertNull(form.estimate(emptyList(), areas, table, today))
        assertNull(form.storageAdvice(emptyList(), table))
        assertEquals(Category.DAIRY, form.category)
        // The person can save with no choice.
        assertNull(checkNotNull(form.action(emptyList(), areas, table, today)).foodId)
        // The choice gives the food and the estimate. The name of the product stays.
        val shredded = form.withChoice(checkNotNull(table.food("fk-5")), table, areas)
        assertEquals("Mature Cheddar", shredded.name)
        assertEquals("fk-5", shredded.foodId)
        assertEquals(estimated("2026-12-12"), shredded.estimate(emptyList(), areas, table, today))
        // The food that the person selected stays while the list has it, and it goes away with the list.
        assertEquals("fk-5", shredded.withName("Mature Cheddar 350 g", table, areas).foodId)
        assertEquals("fk-5", shredded.withName("Mature Gouda", table, areas).foodId)
        assertNull(shredded.withName("Tomatoes", table, areas).foodId)
        // "Butter" is a food of the category of the tags, and the tag for the cheddar is against it: no food.
        assertNull(shredded.withName("Butter", table, areas).foodId)
        // When the words select one form, the form gets that food, and there is no list.
        val block = form.withName("Mature Cheddar Block", table, areas)
        assertEquals("fk-3", block.foodId)
        assertEquals(emptyList<String>(), block.choices)
        assertEquals("fk-3", shredded.withName("Mature Cheddar Block", table, areas).foodId)
    }

    /** A scan with no tags: the name gives a list, also of one food, and never a food by itself. */
    @Test
    fun aScanWithNoTagsGetsAFoodOnlyFromTheChoiceOfThePerson() {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        val form = scanned(table, "Butter")
        assertNull(form.foodId)
        assertEquals(listOf("fk-1"), form.choices)
        assertNull(form.estimate(emptyList(), areas, table, today))
        // A name edit does not go around the rule for a scan: "Salted butter" gives the list again, and no food.
        val salted = form.withName("Salted butter", table, areas)
        assertNull(salted.foodId)
        assertEquals(listOf("fk-1"), salted.choices)
        // The butter is in the row of the forms, and not in the suggestions.
        assertEquals(false, salted.suggestions(emptyList(), table).any { it is Suggestion.OfFood && it.food.id == "fk-1" })
        // The person selects the butter. It stays while the list has it.
        val chosen = salted.withChoice(checkNotNull(table.food("fk-1")), table, areas)
        assertEquals("fk-1", chosen.foodId)
        assertEquals(Category.DAIRY, chosen.category)
        assertEquals("fk-1", chosen.withName("Salted butter 250 g", table, areas).foodId)
        // "Peanut butter" is a different food with three forms: the butter goes away, and the forms are the new list.
        val peanut = chosen.withName("Peanut butter", table, areas)
        assertNull(peanut.foodId)
        assertEquals(listOf("fk-387", "fk-488", "fk-489"), peanut.choices)
        // A scan that found no product is a typed name: the name gives the food.
        val notFound = AddFoodForm.scanned(Scanned("1", ScanSource.NOT_FOUND), StorageArea.fridge.id, Locale.UK)
        assertEquals("fk-1", notFound.withName("Butter", table, areas).foodId)
    }

    /** A name edit after a scan uses the rule for a scan: a food that the app gave stays only while the words give it. */
    @Test
    fun aNameEditAfterAScanDoesNotKeepAFoodThatTheWordsNoLongerGive() {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        // "Fresh pasta" (1 day) with the tag for fresh pasta. "Dry pasta" conflicts with the tag: no food, and no list.
        val pasta = scanned(table, "Fresh pasta", "en:pastas", "en:fresh-pastas")
        assertEquals("fk-332", pasta.foodId)
        val dry = pasta.withName("Dry pasta", table, areas)
        assertNull(dry.foodId)
        assertEquals(emptyList<String>(), dry.choices)
        // "Egg" is a different food than the eggplant of the tags: no food, and not the eggs.
        val eggplant = scanned(table, "Eggplant", "en:plant-based-foods", "en:vegetables", "en:eggplants")
        assertEquals("fk-284", eggplant.foodId)
        val egg = eggplant.withName("Egg", table, areas)
        assertNull(egg.foodId)
        assertEquals(emptyList<String>(), egg.choices)
        assertEquals("fk-284", egg.withName("Eggplant", table, areas).foodId)
        // The eggs in the shell of the scan do not stay for "Eggs": the name fits three forms, and the person selects.
        val eggs = scanned(table, "Free Range Large Eggs", "en:eggs", "en:chicken-eggs")
        assertEquals("fk-21", eggs.foodId)
        val general = eggs.withName("Eggs", table, areas)
        assertNull(general.foodId)
        assertEquals(listOf("fk-21", "fk-22", "fk-23"), general.choices)
    }

    /**
     * The name identifies the food, and the tags only refine. A name edit after a scan has no rule of its own: the
     * food stays only while the new name identifies it.
     */
    @Test
    fun aNameThatDoesNotIdentifyTheFoodDoesNotKeepTheFoodOfTheTags() {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        // The name has the name of the food, and the scan gives the food. "wieners" is an alias of the hot dogs.
        val form = scanned(table, "Hot Dogs", "en:meats", "en:hot-dogs")
        assertEquals("fk-98", form.foodId)
        assertEquals("fk-98", form.withName("Hot Dogs XXL", table, areas).foodId)
        assertEquals("fk-98", form.withName("Wieners", table, areas).foodId)
        // "Würstchen" does not name the hot dogs. The tags give them: the form has no food, and one form to select.
        // In "Wiener Würstchen" the last word can be the noun of a different product: the person confirms the food.
        for (name in listOf("Würstchen", "Würstchen 6 Stück", "Wiener Würstchen")) {
            val edited = form.withName(name, table, areas)
            assertNull(name, edited.foodId)
            assertEquals(name, listOf("fk-98"), edited.choices)
            assertNull(name, edited.estimate(emptyList(), areas, table, today))
        }
        // A name that names a different product gets no food and no form.
        for (name in listOf("Tomato soup", "Carrot soup", "chocolate cake", "Bratwurst", "Hot Dogs Tomato Soup", "Hot Dogs with Tomato Soup")) {
            val edited = form.withName(name, table, areas)
            assertNull(name, edited.foodId)
            assertEquals(name, emptyList<String>(), edited.choices)
        }
        // The scanned name back gives the food back.
        assertEquals("fk-98", form.withName("Tomato soup", table, areas).withName("Hot Dogs", table, areas).foodId)
        // A food that the person selected from the one form stays while the list has it, and goes with a different product.
        val scan = scanned(table, "Würstchen", "en:meats", "en:hot-dogs")
        assertNull(scan.foodId)
        assertEquals(listOf("fk-98"), scan.choices)
        val chosen = scan.withChoice(checkNotNull(table.food("fk-98")), table, areas)
        assertEquals("fk-98", chosen.foodId)
        assertEquals("fk-98", chosen.withName("Würstchen XXL", table, areas).foodId)
        assertNull(chosen.withName("Tomato soup", table, areas).foodId)
        // The list of forms is the same: a different name gets the list only when it names no different product.
        val cheddar = scanned(table, "Mature Cheddar", "en:dairies", "en:cheeses", "en:cheddar-cheese")
        assertEquals(listOf("fk-3", "fk-5"), cheddar.choices)
        assertEquals(listOf("fk-3", "fk-5"), cheddar.withName("Mature Cheddar 350 g", table, areas).choices)
        assertEquals(listOf("fk-3", "fk-5"), cheddar.withName("Cheddar", table, areas).choices)
        assertEquals(emptyList<String>(), cheddar.withName("Tomato soup", table, areas).choices)
    }

    /** A second tap on a form removes the food, the estimate, and the category of the food. */
    @Test
    fun aSecondTapOnAFormGivesBackTheCategoryThatTheFormHadBeforeTheChoice() {
        val typed = AddFoodForm(startAreaId = pantry.id, storageAreaId = pantry.id).withName("Cheese", foods, areas)
        assertEquals(Category.OTHER, typed.category)
        val selected = typed.withChoice(softCheese, foods, areas)
        assertEquals(Category.DAIRY, selected.category)
        assertEquals(Category.OTHER, selected.categoryBefore)
        // The second tap: no food, no estimate, and the category of before the choice.
        val removed = selected.withChoice(softCheese, foods, areas)
        assertNull(removed.foodId)
        assertNull(removed.estimate(products, areas, foods, today))
        assertEquals(Category.OTHER, removed.category)
        assertNull(removed.categoryBefore)
        assertEquals(typed, removed)
        // A tap on a different form keeps the first category for the tap that removes the food.
        val other = selected.withChoice(hardCheese, foods, areas)
        assertEquals(Category.OTHER, other.categoryBefore)
        assertEquals(Category.OTHER, other.withChoice(hardCheese, foods, areas).category)
        // A food of a different category in the list: the category of before stays the one to go back to.
        val meatCheese = hardCheese.copy(id = "f-meat", category = Category.MEAT)
        val more = FoodTable(foods.foods + meatCheese)
        val three = AddFoodForm().withName("Cheese", more, areas)
        assertEquals(Category.MEAT, three.withChoice(softCheese, more, areas).withChoice(meatCheese, more, areas).category)
        assertEquals(Category.OTHER, three.withChoice(softCheese, more, areas).withChoice(meatCheese, more, areas).withChoice(meatCheese, more, areas).category)
        // A category that the person selected stays, before the choice and after it.
        val own = typed.copy(category = Category.SNACKS, categoryChosen = true)
        assertEquals(Category.SNACKS, own.withChoice(softCheese, foods, areas).category)
        assertEquals(Category.SNACKS, own.withChoice(softCheese, foods, areas).withChoice(softCheese, foods, areas).category)
        // A name edit that removes the food that the person selected gives the category back also.
        val renamed = selected.withName("Mystery", foods, areas)
        assertNull(renamed.foodId)
        assertEquals(Category.OTHER, renamed.category)
        assertNull(renamed.categoryBefore)
        // A food from the suggestions is a choice of the person also.
        val suggested = AddFoodForm().withName("Chee", foods, areas).withSuggestion(Suggestion.OfFood(softCheese), foods, areas)
        assertEquals(Category.DAIRY, suggested.category)
        assertEquals(Category.OTHER, suggested.withChoice(softCheese, foods, areas).category)
        // The category of a scan is the category of before the choice.
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        val scan = scanned(table, "Mature Cheddar", "en:dairies", "en:cheeses", "en:cheddar-cheese").copy(category = Category.SNACKS)
        val block = checkNotNull(table.food("fk-3"))
        assertEquals(Category.DAIRY, scan.withChoice(block, table, areas).category)
        assertEquals(Category.SNACKS, scan.withChoice(block, table, areas).withChoice(block, table, areas).category)
    }

    /** A product suggestion is a product of the person, and not a food: it stays when a form has the same food. */
    @Test
    fun aProductSuggestionStaysWhenAFormHasTheFoodOfTheProduct() {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        val block = Product("p-block", "Cheddar block", Category.DAIRY, MeasureUnit.G, null, "fk-3", note = "From the market")
        val typed = AddFoodForm().withName("Cheddar", table, areas)
        assertEquals(listOf("fk-3", "fk-5"), typed.forms(listOf(block), table).map { it.id })
        val suggestions = typed.suggestions(listOf(block), table)
        // The product is in the suggestions. No food of the forms is there a second time, by its identifier.
        assertEquals(listOf<Suggestion>(Suggestion.OfProduct(block)), suggestions.filterIsInstance<Suggestion.OfProduct>())
        assertEquals(emptyList<String>(), suggestions.filterIsInstance<Suggestion.OfFood>().map { it.food.id }.filter { it in typed.choices })
        // The suggestion adds a batch to the product, with its name, its unit, and its note. The form of the food makes a new product.
        val toProduct = typed.withSuggestion(Suggestion.OfProduct(block), table, areas)
        assertEquals("Cheddar block", toProduct.name)
        assertEquals("From the market", toProduct.note)
        assertEquals("p-block", checkNotNull(toProduct.action(listOf(block), areas, table, today)).productId)
        assertEquals(emptyList<Food>(), toProduct.forms(listOf(block), table))
        val toFood = typed.withChoice(checkNotNull(table.food("fk-3")), table, areas)
        assertNull(checkNotNull(toFood.action(listOf(block), areas, table, today)).productId)
        assertEquals("Cheddar", checkNotNull(toFood.action(listOf(block), areas, table, today)).name)
    }

    /** A typed name that fits several forms shows the forms, and the suggestions show only the other foods. */
    @Test
    fun aTypedNameThatFitsSeveralFormsShowsTheFormsAndNotTheSameFoodsInTheSuggestions() {
        val table = FoodTable.decode(File("../spec/foods.json").readText())
        val typed = AddFoodForm().withName("Egg", table, areas)
        assertNull(typed.foodId)
        assertEquals(listOf("fk-21", "fk-22", "fk-23"), typed.choices)
        val suggested = typed.suggestions(emptyList(), table).filterIsInstance<Suggestion.OfFood>().map { it.food.id }
        assertEquals(emptyList<String>(), suggested.filter { it in typed.choices })
        assertEquals(true, suggested.isNotEmpty())
        // The choice of the person stays for a name that keeps the list, and goes away for a different food.
        val chosen = typed.withChoice(checkNotNull(table.food("fk-23")), table, areas)
        assertEquals("fk-23", chosen.foodId)
        assertEquals(emptyList<Suggestion>(), chosen.suggestions(emptyList(), table))
        assertEquals("fk-23", chosen.withName("Eggs", table, areas).foodId)
        val eggplant = chosen.withName("Eggplant", table, areas)
        assertEquals("fk-284", eggplant.foodId)
        assertEquals(emptyList<String>(), eggplant.choices)
        // A food that the app gave for a typed name stays only while the words give it.
        val butter = AddFoodForm().withName("Butter", table, areas)
        assertEquals("fk-1", butter.foodId)
        assertEquals("fk-1", butter.withName("Butter salted", table, areas).foodId)
        assertNull(butter.withName("Butter beans", table, areas).foodId)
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
        assertEquals(estimated("2027-05-11"), ExpiryChoice.expiry(frozen.expiry, frozen.estimate(products, areas, foods, today)))
        // The table has no days for butter in a pantry.
        assertNull(form.copy(storageAreaId = "pantry-1").estimate(products, areas, foods, today))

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
        // Another name removes the note of the product. A note that the person typed stays.
        assertEquals("", selected.withName("Jams", foods, areas).note)
        val typed = selected.withNote("Opened").withName("Jams", foods, areas)
        assertEquals("Opened", typed.note)
        assertEquals("Opened", typed.withSuggestion(Suggestion.OfProduct(jam), foods, areas).note)
        // "Add again" also puts the note in the field.
        assertEquals("For the cake", AddFoodForm.again(jam, AgainValues(null, null), "fridge", Locale.ROOT).note)

        // The action has the cleaned note, or null for an empty field.
        assertEquals("Opened", AddFoodForm(name = "Jam", note = " Opened \n").action(all, areas, foods, today)?.note)
        assertNull(AddFoodForm(name = "Jam", note = "  ").action(all, areas, foods, today)?.note)
    }

    @Test
    fun aFormWithAProblemSavesNothing() {
        assertEquals(NameError.EMPTY, AddFoodForm(name = "  ").nameError())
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
    fun theFirstStorageAreaIsTheLastOneUsedThenTheOpenTabThenTheFridge() {
        assertEquals("pantry-1", AddFoodForm.startArea("pantry-1", "freezer", areas))
        assertEquals("freezer", AddFoodForm.startArea(null, "freezer", areas))
        assertEquals("freezer", AddFoodForm.startArea("deleted", "freezer", areas))
        assertEquals("fridge", AddFoodForm.startArea(null, null, areas))
    }

    @Test
    fun aFoodSelectsAnAreaOfItsUsualStorageKindAndANameWithNoFoodGoesBackToTheStartArea() {
        // The last batch went to the freezer. Butter goes to the fridge, and peanut butter to the pantry.
        val start = AddFoodForm(storageAreaId = "freezer")
        val withButter = start.withName("Butter", foods, areas)
        assertEquals("fridge", withButter.storageAreaId)
        assertEquals("pantry-1", start.withSuggestion(Suggestion.OfFood(peanutButter), foods, areas).storageAreaId)
        assertEquals("freezer", withButter.withName("Bread", foods, areas).storageAreaId)
        // Cheese has no usual storage kind.
        assertEquals("freezer", start.withSuggestion(Suggestion.OfFood(softCheese), foods, areas).storageAreaId)
    }

    @Test
    fun theStartAreaStaysWhenItHasTheUsualKindAndAKindWithNoAreaKeepsTheStartArea() {
        val garage = StorageArea("garage", "Garage fridge", StorageKind.FRIDGE, fixed = false)
        val withGarage = areas + garage
        assertEquals("garage", AddFoodForm(storageAreaId = "garage").withName("Butter", foods, withGarage).storageAreaId)
        assertEquals("fridge", AddFoodForm(storageAreaId = "freezer").withName("Butter", foods, withGarage).storageAreaId)
        // The fixed area of a kind comes before an area that the person made.
        assertEquals("fridge", AddFoodForm.areaOfKind(StorageKind.FRIDGE, "pantry-1", listOf(garage, StorageArea.fridge)))
        // No pantry: peanut butter stays in the start area.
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
        assertEquals("pantry-1", AddFoodForm.scanned(scan, "fridge", Locale.ROOT).withUsualArea(foods, areas).storageAreaId)
    }

    @Test
    fun theStorageHintOfAScanComesBeforeTheUsualStorageKindOfTheFood() {
        // The name gives peanut butter, which is usually in the pantry. The scan says that this product is frozen.
        val scan = Scanned("1", ScanSource.FOUND, "Peanut butter ice", "other", "f-peanut", storageKind = "freezer")
        val form = AddFoodForm.scanned(scan, "fridge", Locale.ROOT).withUsualArea(foods, areas)
        assertEquals("freezer", form.storageAreaId)
        // The hint stays when the person changes the name, and when the name has no food.
        assertEquals("freezer", form.withName("Butter", foods, areas).storageAreaId)
        assertEquals("freezer", form.withName("Bread", foods, areas).storageAreaId)
        // An area that the person selected stays.
        assertEquals("pantry-1", form.withArea("pantry-1").withName("Butter", foods, areas).storageAreaId)
        // A hint for a kind with no storage area keeps the start area.
        val noPantry = listOf(StorageArea.fridge, StorageArea.freezer)
        val pantryScan = Scanned("2", ScanSource.FOUND, "Cereal", storageKind = "pantry")
        assertEquals("freezer", AddFoodForm.scanned(pantryScan, "freezer", Locale.ROOT).withUsualArea(foods, noPantry).storageAreaId)
        // The next form has no hint.
        assertNull(form.next().hintKind)
    }

    @Test
    fun theStorageTextOfAScanGoesIntoTheActionAndTheFormHasTheStorageTips() {
        val scan = Scanned("1", ScanSource.FOUND, "Président Butter", "dairy", "f-butter", storageText = "Keep at max. 7°C.")
        val form = AddFoodForm.scanned(scan, "fridge", Locale.ROOT)
        assertEquals("Keep at max. 7°C.", form.action(products, areas, foods, today)?.storageText)
        val advice = checkNotNull(form.storageAdvice(products, foods))
        assertEquals("Keep at max. 7°C.", advice.packageText)
        assertEquals("Butter", advice.general?.foodName)
        assertEquals(listOf(StorageKind.FRIDGE, StorageKind.FREEZER), advice.general?.kinds?.map { it.kind })

        // A typed name of a food of the table has the general advice only. A name with no food has no tips.
        val typed = AddFoodForm().withName("Butter", foods, areas)
        assertNull(typed.storageAdvice(products, foods)?.packageText)
        assertEquals("Butter", typed.storageAdvice(products, foods)?.general?.foodName)
        assertNull(AddFoodForm().withName("Mystery", foods, areas).storageAdvice(products, foods))
        // The form shows the storage text of a product in the inventory with the name.
        val saved = milk.copy(storageText = "Store cold.")
        assertEquals("Store cold.", AddFoodForm().withName("Whole milk", foods, areas).storageAdvice(listOf(saved), foods)?.packageText)
        // The next form has no storage text.
        assertNull(form.next().storageText)
    }

    @Test
    fun aScanFillsInTheFormAndTheBarcodeGoesIntoTheAction() {
        val scan = Scanned("3017620422003", ScanSource.FOUND, "Nutella", "condiment", null, 400_000, "g")
        val form = AddFoodForm.scanned(scan, "pantry-1", Locale.GERMANY)
        assertEquals(
            AddFoodForm(
                name = "Nutella",
                category = Category.CONDIMENT,
                quantity = "400",
                unit = MeasureUnit.G,
                storageAreaId = "pantry-1",
                barcode = "3017620422003",
                productFound = true,
            ),
            form,
        )
        assertEquals("3017620422003", form.action(products, areas, foods, today)?.barcode)
        // The quantity has the decimal sign of the locale.
        assertEquals("1,5", AddFoodForm.scanned(scan.copy(quantity = 1_500, unit = "l"), "fridge", Locale.GERMANY).quantity)
        // The next form has no barcode.
        assertNull(form.next().barcode)
    }

    @Test
    fun aScanWithNoValuesKeepsTheStartValuesAndTheBarcode() {
        val notFound = AddFoodForm.scanned(Scanned("5449000000996", ScanSource.NOT_FOUND), "fridge", Locale.ROOT)
        assertEquals(AddFoodForm(storageAreaId = "fridge", barcode = "5449000000996"), notFound)
        // A quantity with no unit is not reliable.
        assertEquals("1", AddFoodForm.scanned(Scanned("1", ScanSource.FOUND, "Rice", quantity = 500_000), "fridge", Locale.ROOT).quantity)
    }

    @Test
    fun theFoodOfAScanGivesTheEstimatedDate() {
        val scanned = AddFoodForm.scanned(Scanned("1", ScanSource.FOUND, "Président Butter", "dairy", "f-butter"), "fridge", Locale.ROOT)
        assertEquals(estimated("2026-12-12"), scanned.estimate(products, areas, foods, today))
        assertEquals(estimated("2026-12-12"), scanned.action(products, areas, foods, today)?.expiry)
    }

    @Test
    fun thePrintedDateOfAGs1BarcodeIsThePrintedDateOfTheForm() {
        val scan = Scanned("1", ScanSource.FOUND, "Président Butter", "dairy", "f-butter", printedDate = "2027-01-31", printedDateKind = DateKind.BEST_BEFORE)
        val scanned = AddFoodForm.scanned(scan, "fridge", Locale.ROOT)
        assertEquals(ExpiryInput.Printed(checkNotNull(CalendarDate.parse("2027-01-31"))), scanned.expiry)
        // The action saves a printed date, as a typed date, with the date type that the barcode gives.
        assertEquals(DateType.BEST_BEFORE, scanned.dateType)
        assertEquals(ExpiryDate(date("2027-01-31"), ExpirySource.PRINTED, DateType.BEST_BEFORE), scanned.action(products, areas, foods, today)?.expiry)
        // The expiration date of a barcode is a use-by date (ADR 0014).
        val expiration = AddFoodForm.scanned(scan.copy(printedDateKind = DateKind.EXPIRATION), "fridge", Locale.ROOT)
        assertEquals(ExpiryDate(date("2027-01-31"), ExpirySource.PRINTED, DateType.USE_BY), expiration.action(products, areas, foods, today)?.expiry)
        // A text that is not a date gives the estimated date, and no date type.
        assertEquals(ExpiryInput.Suggested, AddFoodForm.scannedExpiry(scan.copy(printedDate = "2027-02-30")))
        assertNull(AddFoodForm.scannedDateType(scan.copy(printedDate = "2027-02-30")))
        assertNull(AddFoodForm.scannedDateType(null))
    }

    @Test
    fun theDateTypeIsSavedOnlyWithAPrintedDate() {
        val form = AddFoodForm(name = "Butter", foodId = "f-butter", dateType = DateType.USE_BY)
        // The date type has no effect on an estimated date, and "No expiry date" has none.
        assertEquals(estimated("2026-12-12"), form.action(products, areas, foods, today)?.expiry)
        assertNull(form.withExpiry(ExpiryInput.None).action(products, areas, foods, today)?.expiry)

        val printed = AddFoodForm(name = "Butter", foodId = "f-butter").withExpiry(ExpiryInput.Printed(date("2026-12-01")))
        // The date type starts as not known. The app does not guess it.
        assertEquals(ExpiryDate(date("2026-12-01"), ExpirySource.PRINTED), printed.action(products, areas, foods, today)?.expiry)
        val useBy = printed.copy(dateType = DateType.USE_BY)
        assertEquals(ExpiryDate(date("2026-12-01"), ExpirySource.PRINTED, DateType.USE_BY), useBy.action(products, areas, foods, today)?.expiry)
        // A new printed date keeps the date type. A date that is not printed removes it, also for a later printed date.
        assertEquals(DateType.USE_BY, useBy.withExpiry(ExpiryInput.Printed(date("2026-12-05"))).dateType)
        val again = useBy.withExpiry(ExpiryInput.Suggested).withExpiry(ExpiryInput.Printed(date("2026-12-05")))
        assertEquals(ExpiryDate(date("2026-12-05"), ExpirySource.PRINTED), again.action(products, areas, foods, today)?.expiry)
    }

    @Test
    fun aScannedDateBringsItsDateTypeAndAReadWithNoLabelWordsKeepsTheSelection() {
        val form = AddFoodForm(name = "Butter")
        val bestBefore = form.withScannedDate(ScannedDate(date("2027-03-12"), DateType.BEST_BEFORE))
        assertEquals(ExpiryDate(date("2027-03-12"), ExpirySource.PRINTED, DateType.BEST_BEFORE), bestBefore.action(products, areas, foods, today)?.expiry)
        // The second read has no label words: the date changes, and the date type of the form stays.
        val second = bestBefore.withScannedDate(ScannedDate(date("2027-03-13"), null))
        assertEquals(ExpiryDate(date("2027-03-13"), ExpirySource.PRINTED, DateType.BEST_BEFORE), second.action(products, areas, foods, today)?.expiry)
        // A form with no selection gets no date type from such a read.
        assertEquals(ExpiryDate(date("2027-03-13"), ExpirySource.PRINTED), form.withScannedDate(ScannedDate(date("2027-03-13"), null)).action(products, areas, foods, today)?.expiry)
        // The next food has no date type.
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
