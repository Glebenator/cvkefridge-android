package com.cvke.fridge.core

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** Finds the `spec/` folder of the repository and loads the vector files in it. */
internal object SpecFiles {
    private fun fail(message: String): Nothing = throw AssertionError(message)

    private val dir: File by lazy {
        val path = System.getProperty("spec.dir") ?: error("The system property spec.dir is not set")
        File(path).also { check(it.isDirectory) { "The spec folder is missing: $it" } }
    }

    /** The text of a file in `spec/`, for example `foods.json`. */
    fun text(path: String): String = File(dir, path).also { check(it.isFile) { "The file is missing: $it" } }.readText()

    /** The cases of a vector file. [section] is null for a file with one list `cases`. The list cannot be empty. */
    fun cases(file: String, section: String? = "cases"): List<JsonObject> {
        val root = Json.parseToJsonElement(text("vectors/$file")).jsonObject
        val list = root[section ?: "cases"] as? JsonArray ?: fail("$file has no section $section")
        if (list.isEmpty()) fail("$file section $section has no cases")
        return list.map { it.jsonObject }
    }

    /** Fails when [actual] is not the complete `expect` value of the [case]. */
    fun check(file: String, case: JsonObject, actual: JsonElement) {
        val expected = case.getValue("expect")
        if (expected != actual) {
            val label = case["name"]?.jsonPrimitive?.content ?: JsonObject(case - "expect").toString()
            fail("$file, case $label\n  expected: $expected\n  actual:   $actual")
        }
    }

    fun json(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.associate { it.first to element(it.second) })

    fun element(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Enum<*> -> error("Use the key of the enum")
        is List<*> -> JsonArray(value.map(::element))
        else -> error("No JSON for $value")
    }

    fun JsonObject.str(key: String): String = getValue(key).jsonPrimitive.content

    fun JsonObject.strOrNull(key: String): String? = (getValue(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    fun JsonObject.long(key: String): Long = getValue(key).jsonPrimitive.long

    fun JsonObject.list(key: String): List<JsonObject> = getValue(key).jsonArray.map { it.jsonObject }

    fun JsonObject.obj(key: String): JsonObject = getValue(key).jsonObject

    fun dateOf(text: String): CalendarDate = CalendarDate.parse(text) ?: fail("Not a date: $text")

    fun JsonObject.dateAt(key: String): CalendarDate = dateOf(str(key))

    /** The text of an optional key: null when the key is missing or its value is null. */
    private fun JsonObject.optional(key: String): String? = if (key in this) strOrNull(key) else null

    /**
     * A batch in the form of the vector files. A missing `dateType`, `openedDate`, `frozenDate`, or `thawedDate` key is
     * null.
     */
    fun JsonObject.batch(): Batch {
        val expiryDate = strOrNull("expiryDate")
        val expirySource = strOrNull("expirySource")
        val dateType = optional("dateType")?.let { DateType.fromKey(it) ?: fail("Unknown date type: $it") }
        return Batch(
            id = str("id"),
            productId = str("productId"),
            quantity = long("quantity"),
            storageAreaId = str("storageAreaId"),
            dateAdded = dateOf(str("dateAdded")),
            expiry = if (expiryDate == null) null else ExpiryDate(dateOf(expiryDate), ExpirySource.fromKey(expirySource!!)!!, dateType),
            openedDate = optional("openedDate")?.let(::dateOf),
            frozenDate = optional("frozenDate")?.let(::dateOf),
            thawedDate = optional("thawedDate")?.let(::dateOf),
        )
    }

    /** A product in the form of the vector files. */
    fun JsonObject.product(): Product = Product(
        id = str("id"),
        name = str("name"),
        category = Category.fromKey(str("category")) ?: fail("Unknown category in $this"),
        unit = strOrNull("unit")?.let { MeasureUnit.fromKey(it) ?: fail("Unknown unit: $it") },
        barcode = optional("barcode"),
        foodId = optional("foodId"),
        note = optional("note"),
        storageText = optional("storageText"),
    )

    /** A storage area in the form of the vector files. They have no `fixed` key. */
    fun JsonObject.storageArea(): StorageArea = StorageArea(str("id"), str("name"), kindAt("kind"), fixed = false)

    /** The storage kind at the [key]. */
    fun JsonObject.kindAt(key: String): StorageKind = StorageKind.fromKey(str(key)) ?: fail("Unknown storage kind in $this")
}
