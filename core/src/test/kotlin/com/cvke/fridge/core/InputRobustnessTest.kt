package com.cvke.fridge.core

import java.io.File
import java.time.LocalDate
import kotlin.random.Random
import org.junit.Test

class InputRobustnessTest {
    private val spec = File(System.getProperty("spec.dir"))
    private val today = CalendarDate.parse("2026-11-18")!!
    private val fridge = StorageArea.fridge.id
    private val names = listOf("", " ", "a\nb\tc", "👩‍👩‍👧‍👧", "é", "e\u0301", "عربي", "עברית", "\u200b", "\uD800", "\uDC00", "I", "ı", "１２", "\"{%}/\\")
    private val numbers = listOf(0L, -1L, 1L, Long.MIN_VALUE, Long.MAX_VALUE, Int.MAX_VALUE.toLong())

    @Test fun dates() = sample(81001) { random, index ->
        val year = random.nextInt(0, 10002)
        val month = random.nextInt(0, 14)
        val day = random.nextInt(0, 33)
        val text = "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
        val input = if (index % 8 == 0) {
            listOf("0000-01-01", "0001-01-01", "9999-12-31", "10000-01-01", "2000-02-29", "1900-02-29", "٢٠٢٦-01-01", "2026-12-32")[index / 8 % 8]
        } else text
        val expected = runCatching { LocalDate.parse(input) }.getOrNull()?.takeIf { it.year in 1..9999 }
        val actual = CalendarDate.parse(input)
        check(expected?.toString() == actual?.text) { input }
        val delta = if (index % 3 == 0) random.nextInt() else random.nextInt(-1000, 1001)
        val shifted = expected?.plusDays(delta.toLong())?.takeIf { it.year in 1..9999 }
        check(shifted?.toString() == actual?.plusDays(delta)?.text) { "$input + $delta" }
    }

    @Test fun codecAndReplay() = sample(81002) { random, i ->
        val name = names[i % names.size] + if (i % 2 == 0) "" else random.nextInt().toString()
        val product = Product("p", name, Category.OTHER, null, null, null, name)
        val batch = Batch("b", "p", 2, fridge, today, null)
        val amount = numbers.random(random)
        val frozen = ChangeBody.BatchFrozen("b", StorageArea.freezer.id, today)
        val body = when (i % 14) {
            0 -> ChangeBody.BatchAdded(batch.copy(quantity = amount))
            1 -> ChangeBody.BatchEdited("b", amount, fridge, today, null, null, null, null)
            2 -> ChangeBody.BatchUsed("b", amount, today)
            3 -> ChangeBody.BatchThrownAway("b", amount, today)
            4 -> ChangeBody.BatchDeleted("b")
            5 -> frozen
            6 -> ChangeBody.BatchThawed("b", fridge, today)
            7 -> ChangeBody.BatchOpened("missing", today)
            8 -> ChangeBody.ProductDeleted("p")
            9 -> ChangeBody.ProductSaved(product)
            10 -> ChangeBody.StorageAreaSaved("a", name, StorageKind.PANTRY)
            11 -> ChangeBody.StorageAreaDeleted(fridge)
            12 -> ChangeBody.ChangeUndone("missing")
            else -> ChangeBody.ChangeUndone("add")
        }
        val prefix = buildList {
            add(Change("save", 0, "", ChangeBody.ProductSaved(product)))
            add(Change("add", 1, "", ChangeBody.BatchAdded(batch)))
            if (i % 3 == 0) add(Change("freeze", 2, "", frozen))
            if (i % 5 == 0) add(Change("delete", 3, "", ChangeBody.BatchDeleted("b")))
        }
        val change = Change("last", 4, name, body)
        check(ChangeCodec.decode(ChangeCodec.encode(change)) == change)
        val log = prefix + change
        val result = Inventory.replay(log)
        check(result == Inventory.replay((log + change).shuffled(random)))
        check(result.batches.all { it.quantity >= 0 })
        if (result.rejected.any { it.changeId == change.id }) {
            check(result.copy(rejected = emptyList()) == Inventory.replay(prefix).copy(rejected = emptyList()))
        } else if (body is ChangeBody.BatchUsed || body is ChangeBody.BatchThrownAway) {
            check(result.batches.single().quantity + result.history.single().quantity == batch.quantity)
        }
    }

    @Test fun storedJson() = sample(81003) { random, i ->
        val food = """{"id":"x","name":"Apple","category":"produce","days":{"fridge":3}}"""
        val table = """{"foods":[$food,$food],"extra":true}"""
        val change = """{"id":"x","at":0,"origin":"","body":{"type":"productDeleted","productId":"p"}}"""
        if (i % 5 == 0) {
            val decoded = FoodTable.decode(table)
            check(decoded.food("x") === decoded.foods.first())
        } else {
            val invalidFood = when (i % 5) {
                1 -> table.take(random.nextInt(table.length))
                2 -> table.replace("\"Apple\"", "42")
                3 -> table.replace("produce", "unknown")
                else -> table.replace(":3", ":\"3\"")
            }
            rejects { FoodTable.decode(invalidFood) }
        }
        when (i % 5) {
            0 -> check(ChangeCodec.decode(change.dropLast(1) + ",\"extra\":true}") == ChangeCodec.decode(change))
            1 -> rejects { ChangeCodec.decode(change.take(random.nextInt(change.length))) }
            2 -> rejects { ChangeCodec.decode(change.replace("\"p\"", "[]")) }
            3 -> rejects { ChangeCodec.decode(change.replace("productDeleted", "unknown")) }
            else -> rejects { ChangeCodec.decode(change.replace(":0", ":0.5")) }
        }
    }

    @Test fun rules() {
        val foods = FoodTable.decode(File(spec, "foods.json").readText())
        val tips = BeforeDateTips.decode(File(spec, "before-date-tips.json").readText())
        val hints = StorageHints.decode(File(spec, "storage-hints.json").readText())
        sample(81004) { random, i ->
            val food = foods.foods.random(random)
            val kind = StorageKind.entries.random(random)
            val product = Product("p", names.random(random), food.category, null, null, food.id)
            val expiry = ExpiryDate(today.plusDays(random.nextInt(-8, 9))!!, ExpirySource.PRINTED, DateType.entries.random(random))
            val batch = Batch("b", product.id, numbers[i % numbers.size], fridge, today, expiry,
                today.plusDays(random.nextInt(-10, 11)).takeIf { random.nextBoolean() },
                today.plusDays(random.nextInt(-10, 11)).takeIf { random.nextBoolean() },
                today.plusDays(random.nextInt(-10, 11)).takeIf { random.nextBoolean() })
            check(batch.isActive == (batch.quantity > 0) && batch.dateType == expiry.dateType)
            check(foods.estimate(food.id, kind, today)?.date == food.days[kind]?.let(today::plusDays))
            val good = GoodUntil.of(batch, product, kind, foods)
            val days = Freshness.daysLeft(today, good?.date)
            val fresh = Freshness.of(days)
            check((fresh == Freshness.EXPIRED) == (days != null && days < 0))
            val freeze = FreezeCheck.of(product, batch, kind, today, foods)
            val later = LaterDateOffer.of(product, batch, kind, today, foods)
            val advice = tips.of(product, batch, kind, today, foods)
            check(fresh == Freshness.EXPIRING || advice.isEmpty())
            check(advice.none { it.kind == TipKind.FREEZE } || freeze.isPermitted)
            check(kind != StorageKind.FREEZER || !freeze.isPermitted)
            check(fresh in listOf(Freshness.EXPIRING, Freshness.EXPIRED) || !later.isOffered)
            check(good?.source != GoodUntilSource.PRINTED || batch.dateType != DateType.USE_BY || !later.isOffered)
            val wanted = numbers.random(random)
            val batches = listOf(batch, batch.copy(id = "b2", quantity = 1))
            val plan = UseFirst.plan(batches, product.id, wanted) { good }
            check(plan.takes.sumOf { it.quantity } + plan.shortfall == wanted.coerceAtLeast(0))
            check(plan.takes.all { take -> take.quantity in 1..batches.single { it.id == take.batchId }.quantity })
            val text = if (i % 2 == 0) "4\u00b0C" else "-18\u00b0C"
            val hint = hints.of("$text ${names.random(random)}", listOf("en:frozen-foods"))
            check(hint == StorageHint(if (i % 2 == 0) StorageKind.FRIDGE else StorageKind.FREEZER, StorageHintSource.STORAGE_TEXT))
        }
    }

    @Test fun largeStoredText() {
        val food = """{"id":"x","name":"Apple","category":"produce","days":{}}"""
        check(FoodTable.decode(List(20_000) { food }.joinToString(",", "{\"foods\":[", "]}")).foods.size == 20_000)
        val change = Change("a", 0, "", ChangeBody.StorageAreaSaved("a", "a".repeat(1_000_000), StorageKind.PANTRY))
        check(ChangeCodec.decode(ChangeCodec.encode(change)) == change)
        val changes = List(20_000) { Change(it.toString(), it.toLong(), "", ChangeBody.ProductDeleted("missing")) }
        val log = changes.joinToString("\n", transform = ChangeCodec::encode)
        val decoded = log.lineSequence().map(ChangeCodec::decode).toList()
        check(decoded == changes)
        check(Inventory.replay(decoded).rejected.size == changes.size)
    }

    @Test fun deeplyNestedFoodTable() = nested { value ->
        check(FoodTable.decode("""{"foods":[],"extra":$value}""").foods.isEmpty())
    }

    @Test fun deeplyNestedChange() = nested { value ->
        val change = Change("x", 0, "", ChangeBody.ProductDeleted("p"))
        val json = ChangeCodec.encode(change)
        check(ChangeCodec.decode(json.dropLast(1) + ",\"extra\":$value}") == change)
    }

    private fun nested(decode: (String) -> Unit) {
        for (depth in listOf(100, 250, 500, 750, 1_000, 2_000, 2_500, 3_000, 3_500, 4_000, 4_500, 5_000, 10_000)) {
            val value = "[".repeat(depth) + "0" + "]".repeat(depth)
            try {
                decode(value)
            } catch (failure: IllegalArgumentException) {
                println("Decoder rejected nesting depth $depth: ${failure.javaClass.simpleName}")
            } catch (failure: StackOverflowError) {
                throw AssertionError("Stack overflow at nesting depth $depth", failure)
            }
        }
    }

    private fun rejects(block: () -> Unit) {
        try {
            block()
            error("Accepted invalid JSON")
        } catch (_: IllegalArgumentException) {
            // The decoder rejected the value.
        }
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
