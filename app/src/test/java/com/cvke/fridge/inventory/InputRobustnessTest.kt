package com.cvke.fridge.inventory

import com.cvke.fridge.core.*
import com.cvke.fridge.lookup.*
import com.cvke.fridge.reminder.ReminderRules
import com.cvke.fridge.ui.FoodFilter
import com.cvke.fridge.ui.InventoryContent
import java.io.File
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.random.Random
import org.junit.Test
import kotlin.system.measureTimeMillis

class InputRobustnessTest {
    private val today = CalendarDate.parse("2026-11-18")!!
    private val areas = listOf(StorageArea.fridge, StorageArea.freezer)
    private val product = Product("p", "Milk", Category.DAIRY, MeasureUnit.PCS, null, null)
    private val batch = Batch("b", product.id, 1000, areas.first().id, today, ExpiryDate(today, ExpirySource.PRINTED))
    private val emptyFoods = FoodTable(emptyList())
    private val shortFoods = FoodTable(listOf(Food("milk", "Milk", null, Category.DAIRY, listOf("dairy"), mapOf(StorageKind.FRIDGE to 3))))
    private val inventory = Inventory(listOf(product), areas, listOf(batch), emptyList(), emptyList())
    private val names = listOf("", "  ", "\t\n", "A\nB\tC", "👩‍👩‍👧‍👧", "é", "e\u0301", "عربي", "עברית", "\u200B", "\uD800", "\uDC00", "I", "ı", "İ", "１２", "\"{%}/\\", "Milk", "mILK")
    private val quantities = listOf("0", "-1", ".5", ",5", "1,234", "1.234", "1.2345", "1e3", "١٢", "१२", "１２",
        Int.MAX_VALUE.toString(), Int.MIN_VALUE.toString(), Long.MAX_VALUE.toString(), Long.MIN_VALUE.toString(),
        "NaN", "Infinity", "+1", "1 000", "1,000.00", "1.000,00", "")
    private val printed = listOf("01/02/03", "01/02/27", "2000-02-29", "2028-02-29", "2027-02-29", "0000-01-01",
        "9999-12-31", "10000-01-01", "13/13/27", "32/01/27", "00/01/27", "12 janvier 2027",
        "13 März 2027", "17 agosto 2027", "١٢/١٠/٢٠٢٧", "BEST BEFORE 27 JA 04")

    @Test fun formsAndActions() {
        val request = TakeRequest(product.id, listOf(batch.id), Outcome.USED)
        val source = TakeSource.of(inventory, request, shortFoods)!!
        val content = InventoryContent.of(inventory, today, shortFoods)
        sample(82001) { random, i ->
            val name = if (i % 3 == 0) names.random(random) else names.random(random) + "a".repeat(random.nextInt(100))
            val amount = if (i % 2 == 0) quantities.random(random) else QuantityText.format(random.nextLong(1, 100_000_000), if (i % 4 == 1) ',' else '.')
            val parsed = QuantityText.parse(amount) as? TypedQuantity.Value
            if (i % 2 != 0) check(parsed != null)
            if (parsed != null) check(parsed.thousandths in 1..99_999_999)
            val add = AddFoodForm(quantity = amount).withName(name, shortFoods, areas)
            check(add.name == name)
            check(add.suggestions(inventory.products, shortFoods).size <= 4)
            val addAction = add.action(inventory.products, areas, shortFoods, today)
            check((addAction == null) == (add.nameError() != null || parsed == null))
            if (addAction != null) {
                var id = 0
                val planned = InventoryActions.plan(addAction, inventory, today, shortFoods) { "new-${id++}" }
                check(planned is Planned.Changes)
                check(planned.bodies.filterIsInstance<ChangeBody.BatchAdded>().single().batch.quantity == parsed!!.thousandths)
            }
            val productForm = ProductForm.of(product).copy(name = name)
            val editProduct = productForm.action(product, inventory.products, shortFoods)
            check((editProduct == null) == (productForm.nameError(product, inventory.products) != null))
            val date = today.plusDays(random.nextInt(-50, 51))!!
            val edit = BatchForm.of(batch, '.').copy(quantity = amount, dateAdded = date, openedDate = date, thawedDate = date)
            val editBatch = edit.action(batch, product, areas, shortFoods, today)
            check((editBatch == null) == (parsed == null))
            if (editBatch != null) check(editBatch.quantity == parsed!!.thousandths)
            val take = source.check(amount)
            check((take is TakeCheck.Quantity) == (parsed != null && parsed.thousandths <= batch.quantity))
            val search = content.filtered(FoodFilter(query = name))
            check(search == content.filtered(FoodFilter(query = name)))
        }
    }

    @Test fun lookupDatesAndReminders() {
        val hints = StorageHints(emptyList(), emptyMap())
        sample(82002) { random, i ->
            val name = names.random(random) + if (i % 2 == 0) "" else "a".repeat(random.nextInt(100))
            val quantity = quantities.random(random) + listOf(" g", " kg", " ml", " L", " dL", " x 200 g").random(random)
            val dateText = printed.random(random)
            val lookup = LookedUpProduct(name, name, quantity, listOf("en:dairies"), name)
            val candidates = PrintedDates.read(listOf(name, dateText), today, DateOrder.entries.random(random))
            check(candidates.map { it.date }.distinct().size == candidates.size)
            val scanned = ScannedFoods.found("1", lookup, shortFoods, hints)
                .withDate(ScannedCode("1", candidates.firstOrNull()?.date, candidates.firstOrNull()?.kind))
            check(scanned.name.length <= Names.MAX_FOOD_LENGTH)
            val form = AddFoodForm.scanned(scanned, areas.first().id, '.')
            check(form.name == scanned.name && form.quantityError() == null)
            check(AddFoodForm.scannedExpiry(scanned) == form.expiry)
            val days = random.nextInt(-10, 11)
            val lead = random.nextInt(-2, 7)
            val expiry = ExpiryDate(today.plusDays(days)!!, ExpirySource.PRINTED)
            val changed = inventory.copy(products = listOf(product.copy(name = name)), batches = listOf(batch.copy(expiry = expiry), batch.copy(id = "c", expiry = expiry)))
            val reminders = ReminderRules.foods(changed, today, lead, shortFoods)
            val expected = days in -1..lead.coerceIn(ReminderRules.leadDayChoices)
            check(reminders.size == if (expected) 1 else 0)
            if (expected) check(reminders.single().daysLeft == days && reminders.single().name == name)
        }
    }

    @Test fun longSearchAndSuggestions() {
        val spec = listOf(File("spec"), File("../spec")).first { it.isDirectory }
        val foods = FoodTable.decode(File(spec, "foods.json").readText())
        val content = InventoryContent.of(inventory, today, foods)
        val slow = mutableListOf<Int>()
        for (length in listOf(10_000, 100_000, 250_000, 400_000, 500_000, 750_000, 1_000_000)) {
            val query = "a".repeat(length)
            val search = measureTimeMillis { check(content.filtered(FoodFilter(query = query)).rows.isEmpty()) }
            val formStart = System.nanoTime()
            val form = AddFoodForm().withName(query, foods, areas)
            val update = (System.nanoTime() - formStart) / 1_000_000
            val suggest = measureTimeMillis { check(form.suggestions(inventory.products, foods).isEmpty()) }
            check(form.action(inventory.products, areas, foods, today) == null)
            println("query length=$length search=${search}ms update=${update}ms suggestions=${suggest}ms foods=${foods.foods.size}")
            if (search + update + suggest >= 3_000) slow += length
        }
        check(slow.isEmpty()) { "Queries at or beyond 3000 ms: $slow" }
    }

    @Test fun duplicatePrintedDateKeepsLabel() {
        val candidates = PrintedDates.read(listOf("2026-11-18", "", "Use by 2026-11-18"), today, DateOrder.DAY_FIRST)
        check(candidates.single().kind == DateKind.USE_BY) { "Candidate: ${candidates.single()}" }
    }

    @Test fun arabicLocaleEditRoundTrip() {
        val separator = DecimalFormatSymbols.getInstance(Locale.forLanguageTag("ar-EG")).decimalSeparator
        val fractional = batch.copy(quantity = 1)
        val form = BatchForm.of(fractional, separator)
        check(form.action(fractional, product, areas, emptyFoods, today)?.quantity == 1L) {
            "Edit form produced ${form.quantity}, parse gave ${QuantityText.parse(form.quantity)}"
        }
    }

    @Test fun earliestPrintedDateReference() {
        val earliest = CalendarDate.parse("0001-01-01")!!
        check(PrintedDates.read(emptyList(), earliest, DateOrder.DAY_FIRST).isEmpty())
    }

    @Test fun quantitySumStaysPositive() {
        val largest = batch.copy(quantity = Long.MAX_VALUE)
        val changed = inventory.copy(batches = listOf(largest, batch.copy(id = "c", quantity = 1)))
        val source = TakeSource.of(changed, TakeRequest(product.id, listOf("b", "c"), Outcome.USED), emptyFoods)!!
        check(source.available > 0 && source.check(".001") == TakeCheck.Quantity(1)) {
            "Available=${source.available}, take=${source.check(".001")}"
        }
    }

    @Test fun nameSurvivesLogByteEncoding() {
        val form = AddFoodForm(name = "\uD800")
        val action = form.action(emptyList(), areas, emptyFoods, today) ?: return
        val plan = InventoryActions.plan(action, Inventory.replay(emptyList()), today, emptyFoods) { "new" } as Planned.Changes
        val body = plan.bodies.filterIsInstance<ChangeBody.ProductSaved>().single()
        val change = Change("c", 0, "", body)
        val actual = ChangeCodec.decode(ChangeCodec.encode(change).encodeToByteArray().decodeToString())
        check(actual == change) { "Name after UTF-8 conversion: ${(actual.body as ChangeBody.ProductSaved).product.name}" }
    }

    private fun sample(seed: Int, block: (Random, Int) -> Unit) {
        val random = Random(seed)
        println("seed=$seed iterations=100000")
        repeat(100_000) { index ->
            try {
                block(random, index)
            } catch (failure: Throwable) {
                throw AssertionError("seed=$seed iteration=$index", failure)
            }
        }
    }
}
