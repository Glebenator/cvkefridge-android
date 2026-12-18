// Select the advice to show before a food reaches its date.
package com.cvke.fridge.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

enum class TipKind(val key: String) {
    FREEZE("freeze"),
    COOK("cook"),
    USE_UP("useUp");

    companion object {
        fun fromKey(key: String): TipKind? = entries.firstOrNull { it.key == key }
    }
}

data class TipSource(val key: String, val name: String, val url: String, val licence: String)

data class BeforeDateTip(val id: String, val kind: TipKind, val foods: List<String>, val text: String, val source: String)

data class BeforeDateTips(val sources: Map<String, TipSource>, val tips: List<BeforeDateTip>, val attribution: String?) {
    fun source(tip: BeforeDateTip): TipSource = sources.getValue(tip.source)

    fun of(product: Product, batch: Batch, kind: StorageKind, today: CalendarDate, foods: FoodTable): List<BeforeDateTip> {
        val food = product.foodId?.let(foods::food) ?: return emptyList()
        val goodUntil = GoodUntil.of(batch, product, kind, foods)
        if (Freshness.of(Freshness.daysLeft(today, goodUntil?.date)) != Freshness.EXPIRING) return emptyList()
        val canFreeze = StorageKind.FREEZER in food.days && FreezeCheck.of(product, batch, kind, today, foods).isPermitted
        return tips.filter { tip -> food.id in tip.foods && (tip.kind != TipKind.FREEZE || canFreeze) }
    }

    companion object {
        fun decode(json: String): BeforeDateTips {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: fail("The table is not an object")
            val sources = root["sources"] as? JsonObject ?: fail("The table has no sources object")
            val tips = root["tips"] as? JsonArray ?: fail("The table has no tips array")
            val attribution = root["attribution"]
            val decodedSources = sources.entries.associate { (key, value) ->
                val source = value as? JsonObject ?: fail("The source $key is not an object")
                key to TipSource(key, source.jsonText("name"), source.jsonText("url"), source.jsonText("licence"))
            }
            return BeforeDateTips(
                sources = decodedSources,
                tips = tips.map { element ->
                    val tip = element as? JsonObject ?: fail("A tip is not an object")
                    val foods = tip["foods"] as? JsonArray ?: fail("The foods of a tip are not an array")
                    val source = tip.jsonText("source")
                    if (source !in decodedSources) fail("Unknown source of a tip: $source")
                    BeforeDateTip(
                        id = tip.jsonText("id"),
                        kind = tip.jsonText("kind").let { TipKind.fromKey(it) ?: fail("Unknown kind of a tip: $it") },
                        foods = foods.map { jsonText(it, "food") },
                        text = tip.jsonText("text"),
                        source = source,
                    )
                },
                attribution = if (attribution == null || attribution is JsonNull) null else jsonText(attribution, "attribution"),
            )
        }
    }
}
