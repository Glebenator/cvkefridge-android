// Check storage hints against the shared test cases.
package com.cvke.fridge.core

import com.cvke.fridge.core.SpecFiles.json
import com.cvke.fridge.core.SpecFiles.str
import com.cvke.fridge.core.SpecFiles.strOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StorageHintsVectorsTest {
    private val file = "storage-hint.json"
    private val tableFile = "storage-hints-table.json"

    private fun hint(hints: StorageHints, case: JsonObject): JsonObject {
        val tags = case.getValue("tags").jsonArray.map { it.jsonPrimitive.content }
        val hint = hints.of(case.strOrNull("storageText"), tags)
        return json("kind" to hint?.kind?.key, "source" to hint?.source?.key)
    }

    @Test
    fun theTemperaturesOfAText() {
        for (case in SpecFiles.cases(file, "temperatures")) {
            SpecFiles.check(file, case, json("celsius" to StorageHints.temperatures(case.str("text").lowercase())))
        }
    }

    @Test
    fun theStorageHintWithTheTableOfTheVectorFile() {
        val root = Json.parseToJsonElement(SpecFiles.text("vectors/$file")).jsonObject
        val hints = StorageHints.decode(root.getValue("hints").toString())
        for (case in SpecFiles.cases(file)) SpecFiles.check(file, case, hint(hints, case))
    }

    @Test
    fun theRealTableHasTheFactsOfTheVectorFile() {
        val hints = StorageHints.decode(SpecFiles.text("storage-hints.json"))
        val tags = JsonObject(StorageKind.entries.associate { it.key to SpecFiles.element(hints.tags[it].orEmpty().size) })
        for (case in SpecFiles.cases(tableFile, "facts")) {
            SpecFiles.check(tableFile, case, json("afterOpening" to hints.afterOpening.size, "tags" to tags))
        }
    }

    @Test
    fun theStorageHintsOfRealProductsWithTheRealTable() {
        val hints = StorageHints.decode(SpecFiles.text("storage-hints.json"))
        for (case in SpecFiles.cases(tableFile)) SpecFiles.check(tableFile, case, hint(hints, case))
    }

    @Test
    fun aTagsKeyThatIsNotAStorageKindIsAnError() {
        assertThrows(IllegalArgumentException::class.java) {
            StorageHints.decode("{\"afterOpening\":[],\"tags\":{\"shelf\":[\"en:breads\"]}}")
        }
    }

    @Test
    fun aStorageKindCanBeAbsentAndOtherKeysHaveNoEffect() {
        val hints = StorageHints.decode("{\"note\":\"x\",\"afterOpening\":[],\"tags\":{\"freezer\":[\"en:ice-creams\"]}}")
        assertEquals(StorageHint(StorageKind.FREEZER, StorageHintSource.TAGS), hints.of(null, listOf("en:ice-creams")))
        assertEquals(null, hints.of(null, listOf("en:yogurts")))
    }
}
