package com.cvke.fridge.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * What the table of foods says about a food after its date. Rule 1 and rule 9.1 of `spec/rules.md`.
 *
 * @property key The text of the value in the shared specification.
 */
enum class AfterDateClass(val key: String) {
    /** The food is not good to eat after its date, and the senses do not show if it is safe. */
    STRICT("strict"),

    /** The food is often still good after its date, and the person can check it. */
    CHECK("check");

    companion object {
        fun fromKey(key: String): AfterDateClass? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A food of the table of foods.
 *
 * @property subtitle More text for the name, or null.
 * @property days The days that the food keeps, for each storage kind where it can be kept.
 * @property usualKind The storage kind where people usually keep the food when they bring it home, or null. The food can
 *   have no days for it. It gives no estimate.
 * @property common True for a food that people add often. The suggestions show it first.
 * @property aliases Other names for the food, in lowercase. They give no estimate.
 * @property tips For a storage kind, a short text of the source about how to keep the food in that kind. The food can
 *   have no days for the kind. They give no estimate.
 * @property openedDays For a storage kind, the days that the food stays good after its package is opened. The table
 *   has them for the pantry and the fridge only. Rule 5.2 uses them.
 * @property afterDate The after-date class. Rule 9 uses it.
 */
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

/**
 * The table of foods, and the expiry estimate from it.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/FoodTable.swift` must give the same results for the same input.
 */
data class FoodTable(val foods: List<Food>) {
    private val byId: Map<String, Food> = buildMap { foods.forEach { putIfAbsent(it.id, it) } }

    /** The food with this identifier. If two foods have it, the first one. */
    fun food(id: String): Food? = byId[id]

    /**
     * The estimated expiry date: [dateAdded] plus the days of the food for [kind]. It is null when the food is not in
     * the table, or has no days for [kind]. The category has no effect.
     */
    fun estimate(foodId: String, kind: StorageKind, dateAdded: CalendarDate): ExpiryDate? {
        val days = food(foodId)?.days?.get(kind) ?: return null
        return dateAdded.plusDays(days)?.let { ExpiryDate(it, ExpirySource.ESTIMATED) }
    }

    /**
     * The opened days of the food with the identifier [foodId] for [kind] (rule 4), or null. It is null when [foodId]
     * is null, when the food is not in the table, and when the food has no opened days for [kind].
     */
    fun openedDays(foodId: String?, kind: StorageKind): Int? = foodId?.let(::food)?.openedDays?.get(kind)

    /**
     * The days of the food for the freezer, or null: with no [foodId], for a food that is not in the table, and for a
     * food with no days for the freezer. Step 2 of rule 5.2 uses them for a batch with a frozen date. With null, that
     * step uses [GoodUntil.defaultFreezerDays].
     */
    fun freezerDays(foodId: String?): Int? = foodId?.let(::food)?.days?.get(StorageKind.FREEZER)

    companion object {
        /**
         * Reads the format of `spec/foods.json`: an object with a `foods` array. Other top-level keys have no effect.
         * `subtitle`, `keywords`, `usualKind`, `common`, `aliases`, `tips`, `openedDays`, and `afterDate` can be
         * absent. A food with no `afterDate` is [AfterDateClass.STRICT]. A `days` key, a `tips` key, an `openedDays`
         * key, or a `usualKind` that is not a storage kind is an error. An `afterDate` that is not `strict` or `check`
         * is an error.
         *
         * @throws IllegalArgumentException when the text is not in this format.
         */
        fun decode(json: String): FoodTable {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: fail("The table is not an object")
            val list = root["foods"] as? JsonArray ?: fail("The table has no foods array")
            return FoodTable(list.map(::decodeFood))
        }

        private fun decodeFood(element: JsonElement): Food {
            val food = element as? JsonObject ?: fail("A food is not an object")
            val days = food["days"] as? JsonObject ?: fail("A food has no days object")
            val subtitle = food["subtitle"]
            val keywords = food["keywords"]
            val usualKind = food["usualKind"]
            val common = food["common"]
            val aliases = food["aliases"]
            val tips = food["tips"]
            val openedDays = food["openedDays"]
            val afterDate = food["afterDate"]
            return Food(
                id = text(food["id"], "id"),
                name = text(food["name"], "name"),
                subtitle = if (subtitle == null || subtitle is JsonNull) null else text(subtitle, "subtitle"),
                category = Category.fromKey(text(food["category"], "category")) ?: fail("Unknown category"),
                keywords = when (keywords) {
                    null -> emptyList()
                    is JsonArray -> keywords.map { text(it, "keyword") }
                    else -> fail("keywords is not an array")
                },
                days = daysOf(days, "days"),
                usualKind = if (usualKind == null || usualKind is JsonNull) {
                    null
                } else {
                    text(usualKind, "usualKind").let { StorageKind.fromKey(it) ?: fail("Unknown storage kind: $it") }
                },
                common = when (common) {
                    null, is JsonNull -> false
                    else -> (common as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: fail("common is not true or false")
                },
                aliases = when (aliases) {
                    null, is JsonNull -> emptyList()
                    is JsonArray -> aliases.map { text(it, "alias") }
                    else -> fail("aliases is not an array")
                },
                tips = when (tips) {
                    null, is JsonNull -> emptyMap()
                    is JsonObject -> tips.entries.associate { (key, value) ->
                        (StorageKind.fromKey(key) ?: fail("Unknown storage kind: $key")) to text(value, "tip")
                    }
                    else -> fail("tips is not an object")
                },
                openedDays = when (openedDays) {
                    null, is JsonNull -> emptyMap()
                    is JsonObject -> daysOf(openedDays, "openedDays")
                    else -> fail("openedDays is not an object")
                },
                afterDate = if (afterDate == null || afterDate is JsonNull) {
                    AfterDateClass.STRICT
                } else {
                    text(afterDate, "afterDate").let { AfterDateClass.fromKey(it) ?: fail("Unknown after-date class: $it") }
                },
            )
        }

        /** A number of days for each storage kind. */
        private fun daysOf(days: JsonObject, name: String): Map<StorageKind, Int> = days.entries.associate { (key, value) ->
            val kind = StorageKind.fromKey(key) ?: fail("Unknown storage kind in $name: $key")
            val count = (value as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
                ?: fail("The $name for $key are not a whole number")
            kind to count
        }

        private fun text(element: JsonElement?, name: String): String {
            val primitive = element as? JsonPrimitive
            if (primitive == null || !primitive.isString) fail("$name is not text")
            return primitive.content
        }

        private fun fail(message: String): Nothing = throw IllegalArgumentException(message)
    }
}
