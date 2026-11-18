package com.cvke.fridge.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What a before-date tip says to do.
 *
 * @property key The text of the value in the shared specification.
 */
enum class TipKind(val key: String) {
    FREEZE("freeze"),
    COOK("cook"),
    USE_UP("useUp");

    companion object {
        fun fromKey(key: String): TipKind? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A named source of before-date tips.
 *
 * @property key The key of the source in the table. A tip names its source with it.
 * @property licence The licence that permits the copy of the words of the source.
 */
data class TipSource(val key: String, val name: String, val url: String, val licence: String)

/**
 * A short text from a named source about what to do with a food before its date.
 *
 * @property foods The identifiers of the foods of the table of foods that show the tip.
 * @property text The words of the source. The app shows them as they are.
 * @property source The key of its [TipSource].
 */
data class BeforeDateTip(val id: String, val kind: TipKind, val foods: List<String>, val text: String, val source: String)

/**
 * The table of the before-date tips, and the rule that uses it. Rule 10 of `spec/rules.md`.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/BeforeDateTips.swift` must give the same results for the same
 * input.
 *
 * @property sources The sources, in the order of the table, by key.
 * @property tips The tips, in the order of the table.
 * @property attribution The statement that the licences of the sources ask for, or null. An app that shows a tip
 *   must show it with its other licences.
 */
data class BeforeDateTips(val sources: Map<String, TipSource>, val tips: List<BeforeDateTip>, val attribution: String?) {
    /** The source of [tip]. */
    fun source(tip: BeforeDateTip): TipSource = sources.getValue(tip.source)

    /**
     * The tips that [batch] of [product] shows on [today], in the order of the table. [kind] is the storage kind of
     * the storage area of the batch. A tip shows when the food of the product is in [foods] and in the list of the
     * tip, and the batch is expiring with its good-until date. A tip of the kind [TipKind.FREEZE] also needs days for
     * the freezer, and a batch that the freeze check permits (see [FreezeCheck]).
     */
    fun of(product: Product, batch: Batch, kind: StorageKind, today: CalendarDate, foods: FoodTable): List<BeforeDateTip> {
        val food = product.foodId?.let(foods::food) ?: return emptyList()
        val goodUntil = GoodUntil.of(batch, product, kind, foods)
        if (Freshness.of(Freshness.daysLeft(today, goodUntil?.date)) != Freshness.EXPIRING) return emptyList()
        val canFreeze = StorageKind.FREEZER in food.days && FreezeCheck.of(product, batch, kind, today, foods).isPermitted
        return tips.filter { tip -> food.id in tip.foods && (tip.kind != TipKind.FREEZE || canFreeze) }
    }

    companion object {
        /**
         * Reads the format of `spec/before-date-tips.json`: an object with a `sources` object and a `tips` array.
         * `attribution` can be absent. Other top-level keys have no effect.
         *
         * @throws IllegalArgumentException when the text is not in this format, a tip has an unknown kind, or a tip
         *   names a source that is not in `sources`.
         */
        fun decode(json: String): BeforeDateTips {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: fail("The table is not an object")
            val sources = root["sources"] as? JsonObject ?: fail("The table has no sources object")
            val tips = root["tips"] as? JsonArray ?: fail("The table has no tips array")
            val attribution = root["attribution"]
            val decodedSources = sources.entries.associate { (key, value) ->
                val source = value as? JsonObject ?: fail("The source $key is not an object")
                key to TipSource(key, text(source["name"], "name"), text(source["url"], "url"), text(source["licence"], "licence"))
            }
            return BeforeDateTips(
                sources = decodedSources,
                tips = tips.map { element ->
                    val tip = element as? JsonObject ?: fail("A tip is not an object")
                    val foods = tip["foods"] as? JsonArray ?: fail("The foods of a tip are not an array")
                    val source = text(tip["source"], "source")
                    if (source !in decodedSources) fail("Unknown source of a tip: $source")
                    BeforeDateTip(
                        id = text(tip["id"], "id"),
                        kind = text(tip["kind"], "kind").let { TipKind.fromKey(it) ?: fail("Unknown kind of a tip: $it") },
                        foods = foods.map { text(it, "food") },
                        text = text(tip["text"], "text"),
                        source = source,
                    )
                },
                attribution = if (attribution == null || attribution is JsonNull) null else text(attribution, "attribution"),
            )
        }

        private fun text(element: JsonElement?, name: String): String {
            val primitive = element as? JsonPrimitive
            if (primitive == null || !primitive.isString) fail("$name is not text")
            return primitive.content
        }

        private fun fail(message: String): Nothing = throw IllegalArgumentException(message)
    }
}
