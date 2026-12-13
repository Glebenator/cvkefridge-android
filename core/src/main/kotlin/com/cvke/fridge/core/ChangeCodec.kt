package com.cvke.fridge.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Reads and writes the changes in `spec/vectors/change-log.json` and the iOS change log.
 *
 * The encoder writes explicit nulls. Older logs can omit product note and storageText, and the dateType,
 * openedDate, frozenDate and thawedDate of an added or edited batch. Only a printed expiry can have a date type.
 */
object ChangeCodec {
    /** @throws IllegalArgumentException for malformed changes, missing required keys or invalid values. */
    fun decode(json: String): Change {
        val root = Json.parseToJsonElement(json).asObject("The change")
        return Change(
            id = root.text("id"),
            at = root.long("at"),
            origin = root.text("origin"),
            body = decodeBody(root.obj("body")),
        )
    }

    /** The JSON text of the change. [decode] gives the same change back. */
    fun encode(change: Change): String = buildJsonObject {
        put("id", change.id)
        put("at", change.at)
        put("origin", change.origin)
        put("body", encodeBody(change.body))
    }.toString()

    private fun decodeBody(body: JsonObject): ChangeBody = when (val type = body.text("type")) {
        "productSaved" -> ChangeBody.ProductSaved(decodeProduct(body.obj("product")))
        "productDeleted" -> ChangeBody.ProductDeleted(body.text("productId"))
        "storageAreaSaved" -> body.obj("area").let {
            ChangeBody.StorageAreaSaved(it.text("id"), it.text("name"), it.enum("kind", StorageKind::fromKey))
        }
        "storageAreaDeleted" -> ChangeBody.StorageAreaDeleted(body.text("storageAreaId"))
        "batchAdded" -> ChangeBody.BatchAdded(decodeBatch(body.obj("batch")))
        "batchEdited" -> ChangeBody.BatchEdited(
            batchId = body.text("batchId"),
            quantity = body.long("quantity"),
            storageAreaId = body.text("storageAreaId"),
            dateAdded = body.date("dateAdded"),
            expiry = body.expiry(),
            openedDate = body.optionalDate("openedDate"),
            frozenDate = body.optionalDate("frozenDate"),
            thawedDate = body.optionalDate("thawedDate"),
        )
        "batchOpened" -> ChangeBody.BatchOpened(body.text("batchId"), body.date("date"))
        "batchFrozen" -> ChangeBody.BatchFrozen(body.text("batchId"), body.text("storageAreaId"), body.date("date"))
        "batchThawed" -> ChangeBody.BatchThawed(body.text("batchId"), body.text("storageAreaId"), body.date("date"))
        "batchUsed" -> ChangeBody.BatchUsed(body.text("batchId"), body.long("quantity"), body.date("date"))
        "batchThrownAway" -> ChangeBody.BatchThrownAway(body.text("batchId"), body.long("quantity"), body.date("date"))
        "batchDeleted" -> ChangeBody.BatchDeleted(body.text("batchId"))
        "changeUndone" -> ChangeBody.ChangeUndone(body.text("changeId"))
        else -> fail("Unknown change type: $type")
    }

    private fun decodeProduct(product: JsonObject) = Product(
        id = product.text("id"),
        name = product.text("name"),
        category = product.enum("category", Category::fromKey),
        unit = product.enumOrNull("unit", MeasureUnit::fromKey),
        barcode = product.textOrNull("barcode"),
        foodId = product.textOrNull("foodId"),
        note = if ("note" in product) product.textOrNull("note") else null,
        storageText = if ("storageText" in product) product.textOrNull("storageText") else null,
    )

    private fun decodeBatch(batch: JsonObject) = Batch(
        id = batch.text("id"),
        productId = batch.text("productId"),
        quantity = batch.long("quantity"),
        storageAreaId = batch.text("storageAreaId"),
        dateAdded = batch.date("dateAdded"),
        expiry = batch.expiry(),
        openedDate = batch.optionalDate("openedDate"),
        frozenDate = batch.optionalDate("frozenDate"),
        thawedDate = batch.optionalDate("thawedDate"),
    )

    private fun encodeBody(body: ChangeBody): JsonObject = buildJsonObject {
        when (body) {
            is ChangeBody.ProductSaved -> {
                put("type", "productSaved")
                putJsonObject("product") {
                    put("id", body.product.id)
                    put("name", body.product.name)
                    put("category", body.product.category.key)
                    put("unit", body.product.unit?.key)
                    put("barcode", body.product.barcode)
                    put("foodId", body.product.foodId)
                    put("note", body.product.note)
                    put("storageText", body.product.storageText)
                }
            }
            is ChangeBody.ProductDeleted -> putId("productDeleted", "productId", body.productId)
            is ChangeBody.StorageAreaSaved -> {
                put("type", "storageAreaSaved")
                putJsonObject("area") {
                    put("id", body.id)
                    put("name", body.name)
                    put("kind", body.kind.key)
                }
            }
            is ChangeBody.StorageAreaDeleted -> putId("storageAreaDeleted", "storageAreaId", body.storageAreaId)
            is ChangeBody.BatchAdded -> {
                put("type", "batchAdded")
                putJsonObject("batch") {
                    val batch = body.batch
                    put("id", batch.id)
                    put("productId", batch.productId)
                    putBatchFields(
                        batch.quantity, batch.storageAreaId, batch.dateAdded, batch.expiry,
                        batch.openedDate, batch.frozenDate, batch.thawedDate,
                    )
                }
            }
            is ChangeBody.BatchEdited -> {
                put("type", "batchEdited")
                put("batchId", body.batchId)
                putBatchFields(
                    body.quantity, body.storageAreaId, body.dateAdded, body.expiry,
                    body.openedDate, body.frozenDate, body.thawedDate,
                )
            }
            is ChangeBody.BatchOpened -> putAction("batchOpened", body.batchId, body.date)
            is ChangeBody.BatchFrozen -> putAction("batchFrozen", body.batchId, body.date, storageAreaId = body.storageAreaId)
            is ChangeBody.BatchThawed -> putAction("batchThawed", body.batchId, body.date, storageAreaId = body.storageAreaId)
            is ChangeBody.BatchUsed -> putAction("batchUsed", body.batchId, body.date, quantity = body.quantity)
            is ChangeBody.BatchThrownAway -> putAction("batchThrownAway", body.batchId, body.date, quantity = body.quantity)
            is ChangeBody.BatchDeleted -> putId("batchDeleted", "batchId", body.batchId)
            is ChangeBody.ChangeUndone -> putId("changeUndone", "changeId", body.changeId)
        }
    }

    private fun JsonObjectBuilder.putId(type: String, key: String, id: String) { put("type", type); put(key, id) }

    private fun JsonObjectBuilder.putBatchFields(
        quantity: Long, storageAreaId: String, dateAdded: CalendarDate, expiry: ExpiryDate?,
        openedDate: CalendarDate?, frozenDate: CalendarDate?, thawedDate: CalendarDate?,
    ) {
        put("quantity", quantity)
        put("storageAreaId", storageAreaId)
        put("dateAdded", dateAdded.text)
        put("expiryDate", expiry?.date?.text)
        put("expirySource", expiry?.source?.key)
        put("dateType", expiry?.dateType?.key)
        put("openedDate", openedDate?.text)
        put("frozenDate", frozenDate?.text)
        put("thawedDate", thawedDate?.text)
    }

    private fun JsonObjectBuilder.putAction(
        type: String, batchId: String, date: CalendarDate, storageAreaId: String? = null, quantity: Long? = null,
    ) {
        put("type", type)
        put("batchId", batchId)
        if (storageAreaId != null) put("storageAreaId", storageAreaId)
        if (quantity != null) put("quantity", quantity)
        put("date", date.text)
    }

    private fun JsonElement.asObject(name: String): JsonObject = this as? JsonObject ?: fail("$name is not an object")

    private fun JsonObject.value(key: String): JsonElement = this[key] ?: fail("The key $key is missing")

    private fun JsonObject.obj(key: String): JsonObject = value(key).asObject(key)

    private fun JsonObject.text(key: String): String = textOrNull(key) ?: fail("$key is null")

    private fun JsonObject.textOrNull(key: String): String? = value(key).takeUnless { it is JsonNull }?.let { jsonText(it, key) }

    private fun JsonObject.long(key: String): Long {
        val element = value(key) as? JsonPrimitive
        return element?.takeUnless { it.isString }?.longOrNull ?: fail("$key is not a whole number")
    }

    private fun JsonObject.date(key: String): CalendarDate = dateOrNull(key) ?: fail("$key is null")

    private fun JsonObject.dateOrNull(key: String): CalendarDate? =
        textOrNull(key)?.let { CalendarDate.parse(it) ?: fail("$key is not a date: $it") }

    private fun <T> JsonObject.enum(key: String, fromKey: (String) -> T?): T = enumOrNull(key, fromKey) ?: fail("$key is null")

    private fun <T> JsonObject.enumOrNull(key: String, fromKey: (String) -> T?): T? =
        textOrNull(key)?.let { fromKey(it) ?: fail("Unknown value of $key: $it") }

    /** The expiry date with its date type. A missing `dateType` key is null. */
    private fun JsonObject.expiry(): ExpiryDate? {
        val date = dateOrNull("expiryDate")
        val source = enumOrNull("expirySource", ExpirySource::fromKey)
        val dateType = if ("dateType" in this) enumOrNull("dateType", DateType::fromKey) else null
        if (date == null && source == null) {
            if (dateType != null) fail("A dateType needs a printed expiry date")
            return null
        }
        if (date == null || source == null) fail("expiryDate and expirySource must both have a value, or both be null")
        if (dateType != null && source != ExpirySource.PRINTED) fail("A dateType needs a printed expiry date")
        return ExpiryDate(date, source, dateType)
    }

    /** The opened date, the frozen date, or the thawed date at the [key]. A missing key is null. */
    private fun JsonObject.optionalDate(key: String): CalendarDate? = if (key in this) dateOrNull(key) else null
}

internal fun fail(message: String): Nothing = throw IllegalArgumentException(message)

internal fun JsonObject.jsonText(key: String): String = jsonText(this[key], key)

internal fun jsonText(element: JsonElement?, name: String): String =
    (element as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail("$name is not text")

internal fun jsonTexts(element: JsonElement?, name: String, item: String = "$name has a value that"): List<String> =
    (element as? JsonArray ?: fail("$name is not an array")).map { jsonText(it, item) }
