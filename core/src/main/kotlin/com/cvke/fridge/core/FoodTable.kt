// Read the shared food table and calculate expiry estimates.
package com.cvke.fridge.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

enum class AfterDateClass(val key: String) {
    STRICT("strict"),

    CHECK("check");

    companion object {
        fun fromKey(key: String): AfterDateClass? = entries.firstOrNull { it.key == key }
    }
}

data class Food(
    val id: String,
    val name: String,
    val subtitle: String?,
    val category: Category,
    val keywords: List<String>,
    val days: Map<StorageKind, Int>,
    val usualKind: StorageKind? = null,
    val common: Boolean = false,
    val aliases: List<String> = emptyList(),
    val tips: Map<StorageKind, String> = emptyMap(),
    val openedDays: Map<StorageKind, Int> = emptyMap(),
    val afterDate: AfterDateClass = AfterDateClass.STRICT,
)

data class FoodTable(val foods: List<Food>) {
    private val byId: Map<String, Food> = buildMap(foods.size) { foods.forEach { putIfAbsent(it.id, it) } }

    fun food(id: String): Food? = byId[id]

    fun estimate(foodId: String, kind: StorageKind, dateAdded: CalendarDate): ExpiryDate? {
        val days = food(foodId)?.days?.get(kind) ?: return null
        return dateAdded.plusDays(days)?.let { ExpiryDate(it, ExpirySource.ESTIMATED) }
    }

    fun openedDays(foodId: String?, kind: StorageKind): Int? = foodId?.let(::food)?.openedDays?.get(kind)

    fun freezerDays(foodId: String?): Int? = foodId?.let(::food)?.days?.get(StorageKind.FREEZER)

    companion object {
        fun decode(json: String): FoodTable {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: fail("The table is not an object")
            val list = root["foods"] as? JsonArray ?: fail("The table has no foods array")
            return FoodTable(list.map(::decodeFood))
        }

        private fun decodeFood(element: JsonElement): Food {
            val food = element as? JsonObject ?: fail("A food is not an object")
            val days = food["days"] as? JsonObject ?: fail("A food has no days object")
            fun optional(key: String) = food[key]?.takeUnless { it is JsonNull }
            fun optionalText(key: String) = optional(key)?.let { jsonText(it, key) }

            return Food(
                id = food.jsonText("id"),
                name = food.jsonText("name"),
                subtitle = optionalText("subtitle"),
                category = Category.fromKey(food.jsonText("category")) ?: fail("Unknown category"),
                keywords = food["keywords"]?.let { jsonTexts(it, "keywords", "keyword") }.orEmpty(),
                days = daysOf(days, "days"),
                usualKind = optionalText("usualKind")?.let { StorageKind.fromKey(it) ?: fail("Unknown storage kind: $it") },
                common = optional("common")?.let {
                    (it as? JsonPrimitive)?.takeUnless { value -> value.isString }?.booleanOrNull
                        ?: fail("common is not true or false")
                } ?: false,
                aliases = optional("aliases")?.let { jsonTexts(it, "aliases", "alias") }.orEmpty(),
                tips = when (val tips = optional("tips")) {
                    null -> emptyMap()
                    is JsonObject -> tips.entries.associate { (key, value) ->
                        (StorageKind.fromKey(key) ?: fail("Unknown storage kind: $key")) to jsonText(value, "tip")
                    }
                    else -> fail("tips is not an object")
                },
                openedDays = when (val openedDays = optional("openedDays")) {
                    null -> emptyMap()
                    is JsonObject -> daysOf(openedDays, "openedDays")
                    else -> fail("openedDays is not an object")
                },
                afterDate = optionalText("afterDate")?.let {
                    AfterDateClass.fromKey(it) ?: fail("Unknown after-date class: $it")
                } ?: AfterDateClass.STRICT,
            )
        }

        private fun daysOf(days: JsonObject, name: String): Map<StorageKind, Int> = days.entries.associate { (key, value) ->
            val kind = StorageKind.fromKey(key) ?: fail("Unknown storage kind in $name: $key")
            val count = (value as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
                ?: fail("The $name for $key are not a whole number")
            kind to count
        }
    }
}
