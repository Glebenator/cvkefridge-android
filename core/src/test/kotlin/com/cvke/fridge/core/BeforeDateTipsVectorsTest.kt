package com.cvke.fridge.core

import com.cvke.fridge.core.SpecFiles.batch
import com.cvke.fridge.core.SpecFiles.dateAt
import com.cvke.fridge.core.SpecFiles.json
import com.cvke.fridge.core.SpecFiles.kindAt
import com.cvke.fridge.core.SpecFiles.obj
import com.cvke.fridge.core.SpecFiles.product
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BeforeDateTipsVectorsTest {
    private val file = "before-date-tips.json"
    private val tableFile = "before-date-tips-table.json"

    private fun tips(table: BeforeDateTips, foods: FoodTable, case: JsonObject): JsonObject {
        val shown = table.of(case.obj("product").product(), case.obj("batch").batch(), case.kindAt("storageKind"), case.dateAt("today"), foods)
        return json("tips" to shown.map { it.id })
    }

    @Test
    fun theTipsWithTheTablesOfTheVectorFile() {
        // The vector file has its own table of foods, in the format of foods.json, and its own table of tips.
        val text = SpecFiles.text("vectors/$file")
        val foods = FoodTable.decode(text)
        val table = BeforeDateTips.decode(Json.parseToJsonElement(text).jsonObject.getValue("table").toString())
        for (case in SpecFiles.cases(file)) SpecFiles.check(file, case, tips(table, foods, case))
    }

    @Test
    fun theRealTableHasTheFactsOfTheVectorFile() {
        val table = BeforeDateTips.decode(SpecFiles.text("before-date-tips.json"))
        val kinds = JsonObject(TipKind.entries.associate { kind -> kind.key to SpecFiles.element(table.tips.count { it.kind == kind }) })
        for (case in SpecFiles.cases(tableFile, "facts")) {
            val actual = json(
                "sources" to table.sources.size,
                "tips" to table.tips.size,
                "kinds" to kinds,
                "foods" to table.tips.flatMap { it.foods }.distinct().size,
            )
            SpecFiles.check(tableFile, case, actual)
        }
    }

    @Test
    fun theTipsOfRealBatchesWithTheRealTables() {
        val table = BeforeDateTips.decode(SpecFiles.text("before-date-tips.json"))
        val foods = FoodTable.decode(SpecFiles.text("foods.json"))
        for (case in SpecFiles.cases(tableFile)) SpecFiles.check(tableFile, case, tips(table, foods, case))
    }

    @Test
    fun eachTipOfTheRealTableHasASourceAndTheAttributionIsThere() {
        val table = BeforeDateTips.decode(SpecFiles.text("before-date-tips.json"))
        for (tip in table.tips) assertEquals(tip.source, table.source(tip).key)
        assertNotNull(table.attribution)
    }

    @Test
    fun anUnknownKindOrSourceIsAnErrorAndTheAttributionCanBeAbsent() {
        val sources = "\"sources\":{\"a\":{\"name\":\"A\",\"url\":\"https://example.org\",\"licence\":\"L\"}}"
        fun table(kind: String, source: String) =
            "{$sources,\"tips\":[{\"id\":\"t\",\"kind\":\"$kind\",\"foods\":[\"f\"],\"text\":\"T.\",\"source\":\"$source\"}]}"
        assertThrows(IllegalArgumentException::class.java) { BeforeDateTips.decode(table("bake", "a")) }
        assertThrows(IllegalArgumentException::class.java) { BeforeDateTips.decode(table("cook", "b")) }
        assertNull(BeforeDateTips.decode(table("cook", "a")).attribution)
    }
}
