package com.cvke.fridge.core

import com.cvke.fridge.core.SpecFiles.json
import com.cvke.fridge.core.SpecFiles.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodTableVectorsTest {
    private val file = "food-table.json"

    @Test
    fun theRealTableHasTheFactsOfTheVectorFile() {
        val table = FoodTable.decode(SpecFiles.text("foods.json"))
        val expect = Json.parseToJsonElement(SpecFiles.text("vectors/$file")).jsonObject.getValue("expect").jsonObject

        assertEquals(expect.getValue("count"), SpecFiles.element(table.foods.size))
        val withDays = StorageKind.entries.associate { kind -> kind.key to table.foods.count { kind in it.days } }
        assertEquals(expect.getValue("withDays"), SpecFiles.element(JsonObject(withDays.mapValues { SpecFiles.element(it.value) })))
        val usual = StorageKind.entries.associate { kind -> kind.key to table.foods.count { it.usualKind == kind } }
        assertEquals(expect.getValue("withUsualKind"), SpecFiles.element(JsonObject(usual.mapValues { SpecFiles.element(it.value) })))
        assertEquals(expect.getValue("common"), SpecFiles.element(table.foods.count { it.common }))
        assertEquals(expect.getValue("aliases"), SpecFiles.element(table.foods.sumOf { it.aliases.size }))
        val withTips = StorageKind.entries.associate { kind -> kind.key to table.foods.count { kind in it.tips } }
        assertEquals(expect.getValue("withTips"), SpecFiles.element(JsonObject(withTips.mapValues { SpecFiles.element(it.value) })))
        val withOpened = StorageKind.entries.associate { kind -> kind.key to table.foods.count { kind in it.openedDays } }
        assertEquals(expect.getValue("withOpenedDays"), JsonObject(withOpened.mapValues { SpecFiles.element(it.value) }))
        val classes = AfterDateClass.entries.associate { entry -> entry.key to table.foods.count { it.afterDate == entry } }
        assertEquals(expect.getValue("afterDate"), JsonObject(classes.mapValues { SpecFiles.element(it.value) }))
        val categories = Category.entries.associate { entry -> entry.key to table.foods.count { it.category == entry } }
        assertEquals(expect.getValue("category"), JsonObject(categories.mapValues { SpecFiles.element(it.value) }))
        // A new fact in the vector file must get a check here.
        val checked = setOf(
            "count", "withDays", "withUsualKind", "common", "aliases", "withTips", "withOpenedDays", "afterDate", "category",
            "samples",
        )
        assertEquals("$file has facts that this test does not check", checked, expect.keys)

        val samples = expect.getValue("samples").jsonArray.map { it.jsonObject }
        assertTrue("$file has no samples", samples.isNotEmpty())
        for (sample in samples) {
            val food = table.food(sample.str("foodId"))
            assertNotNull("$file: the food ${sample.str("foodId")} is missing", food)
            val days = JsonObject(food!!.days.entries.associate { it.key.key to SpecFiles.element(it.value) })
            val actual = json(
                "foodId" to food.id,
                "name" to food.name,
                "category" to food.category.key,
                "days" to days,
                "usualKind" to food.usualKind?.key,
                "common" to food.common,
                "aliases" to JsonArray(food.aliases.map { SpecFiles.element(it) }),
                "tips" to JsonObject(food.tips.entries.associate { it.key.key to SpecFiles.element(it.value) }),
                "openedDays" to JsonObject(food.openedDays.entries.associate { it.key.key to SpecFiles.element(it.value) }),
                "afterDate" to food.afterDate.key,
            )
            assertEquals("$file, sample ${food.id}", sample, actual)
        }
    }

    @Test
    fun aDaysKeyThatIsNotAStorageKindIsAnError() {
        val text = "{\"foods\":[{\"id\":\"a\",\"name\":\"A\",\"category\":\"dairy\",\"days\":{\"shelf\":3}}]}"
        assertThrows(IllegalArgumentException::class.java) { FoodTable.decode(text) }
    }

    @Test
    fun aUsualKindThatIsNotAStorageKindIsAnError() {
        val text = "{\"foods\":[{\"id\":\"a\",\"name\":\"A\",\"category\":\"dairy\",\"days\":{},\"usualKind\":\"shelf\"}]}"
        assertThrows(IllegalArgumentException::class.java) { FoodTable.decode(text) }
    }

    @Test
    fun aTipsKeyThatIsNotAStorageKindIsAnError() {
        val text = "{\"foods\":[{\"id\":\"a\",\"name\":\"A\",\"category\":\"dairy\",\"days\":{},\"tips\":{\"shelf\":\"Dry.\"}}]}"
        assertThrows(IllegalArgumentException::class.java) { FoodTable.decode(text) }
    }

    @Test
    fun anOpenedDaysKeyThatIsNotAStorageKindOrAnUnknownAfterDateClassIsAnError() {
        val opened = "{\"foods\":[{\"id\":\"a\",\"name\":\"A\",\"category\":\"dairy\",\"days\":{},\"openedDays\":{\"shelf\":3}}]}"
        assertThrows(IllegalArgumentException::class.java) { FoodTable.decode(opened) }
        val afterDate = "{\"foods\":[{\"id\":\"a\",\"name\":\"A\",\"category\":\"dairy\",\"days\":{},\"afterDate\":\"safe\"}]}"
        assertThrows(IllegalArgumentException::class.java) { FoodTable.decode(afterDate) }
    }

    @Test
    fun subtitleAndKeywordsCanBeAbsent() {
        val text = "{\"other\":1,\"foods\":[{\"id\":\"a\",\"name\":\"A\",\"category\":\"dairy\",\"days\":{\"fridge\":3}}]}"
        val food = FoodTable.decode(text).food("a")
        assertNotNull(food)
        assertNull(food!!.subtitle)
        assertEquals(emptyList<String>(), food.keywords)
        assertNull(food.usualKind)
        assertEquals(false, food.common)
        assertEquals(emptyList<String>(), food.aliases)
        assertEquals(emptyMap<StorageKind, String>(), food.tips)
        assertEquals(emptyMap<StorageKind, Int>(), food.openedDays)
        // A food with no afterDate key is strict (rule 4).
        assertEquals(AfterDateClass.STRICT, food.afterDate)
    }
}
