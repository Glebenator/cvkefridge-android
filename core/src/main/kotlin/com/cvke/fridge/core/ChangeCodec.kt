package com.cvke.fridge.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Reads and writes a [Change] as JSON, in the shape of the `changes` in `spec/vectors/change-log.json`.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/ChangeCodec.swift` must read the same JSON. The two apps do
 * not need to write the same bytes.
 *
 * A key with the value null must be in the JSON. The exceptions are the `note` and the `storageText` of a product, and
 * the `dateType`, the `openedDate`, the `frozenDate`, and the `thawedDate` of a batch and of a `batchEdited` body:
 * changes from before these values do not have the keys, and a missing key is null. [encode] always writes these keys. A batch and a `batchEdited` body have
 * `expiryDate` and `expirySource`: both are null, or both have a value. A `dateType` that is not null needs the
 * source `printed`.
 */
object ChangeCodec {
    /**
     * The change in the JSON text.
     *
     * @throws IllegalArgumentException for an unknown type, a bad date, an unknown value of an enum, only one of the
     * two expiry fields, a date type for a date that is not printed, a missing key, a value of the wrong JSON type, or
     * text that is not JSON.
     */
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
                put("product", buildJsonObject {
                    put("id", body.product.id)
                    put("name", body.product.name)
                    put("category", body.product.category.key)
                    put("unit", body.product.unit?.key)
                    put("barcode", body.product.barcode)
                    put("foodId", body.product.foodId)
                    put("note", body.product.note)
                    put("storageText", body.product.storageText)
                })
            }
            is ChangeBody.ProductDeleted -> {
                put("type", "productDeleted")
                put("productId", body.productId)
            }
            is ChangeBody.StorageAreaSaved -> {
                put("type", "storageAreaSaved")
                put("area", buildJsonObject {
                    put("id", body.id)
                    put("name", body.name)
                    put("kind", body.kind.key)
                })
            }
            is ChangeBody.StorageAreaDeleted -> {
                put("type", "storageAreaDeleted")
                put("storageAreaId", body.storageAreaId)
            }
            is ChangeBody.BatchAdded -> {
                put("type", "batchAdded")
                put("batch", buildJsonObject {
                    put("id", body.batch.id)
                    put("productId", body.batch.productId)
                    put("quantity", body.batch.quantity)
                    put("storageAreaId", body.batch.storageAreaId)
                    put("dateAdded", body.batch.dateAdded.text)
                    put("expiryDate", body.batch.expiry?.date?.text)
                    put("expirySource", body.batch.expiry?.source?.key)
                    put("dateType", body.batch.expiry?.dateType?.key)
                    put("openedDate", body.batch.openedDate?.text)
                    put("frozenDate", body.batch.frozenDate?.text)
                    put("thawedDate", body.batch.thawedDate?.text)
                })
            }
            is ChangeBody.BatchEdited -> {
                put("type", "batchEdited")
                put("batchId", body.batchId)
                put("quantity", body.quantity)
                put("storageAreaId", body.storageAreaId)
                put("dateAdded", body.dateAdded.text)
                put("expiryDate", body.expiry?.date?.text)
                put("expirySource", body.expiry?.source?.key)
                put("dateType", body.expiry?.dateType?.key)
                put("openedDate", body.openedDate?.text)
                put("frozenDate", body.frozenDate?.text)
                put("thawedDate", body.thawedDate?.text)
            }
            is ChangeBody.BatchOpened -> {
                put("type", "batchOpened")
                put("batchId", body.batchId)
                put("date", body.date.text)
            }
            is ChangeBody.BatchFrozen -> {
                put("type", "batchFrozen")
                put("batchId", body.batchId)
                put("storageAreaId", body.storageAreaId)
                put("date", body.date.text)
            }
            is ChangeBody.BatchThawed -> {
                put("type", "batchThawed")
                put("batchId", body.batchId)
                put("storageAreaId", body.storageAreaId)
                put("date", body.date.text)
            }
            is ChangeBody.BatchUsed -> {
                put("type", "batchUsed")
                put("batchId", body.batchId)
                put("quantity", body.quantity)
                put("date", body.date.text)
            }
            is ChangeBody.BatchThrownAway -> {
                put("type", "batchThrownAway")
                put("batchId", body.batchId)
                put("quantity", body.quantity)
                put("date", body.date.text)
            }
            is ChangeBody.BatchDeleted -> {
                put("type", "batchDeleted")
                put("batchId", body.batchId)
            }
            is ChangeBody.ChangeUndone -> {
                put("type", "changeUndone")
                put("changeId", body.changeId)
            }
        }
    }

    private fun fail(message: String): Nothing = throw IllegalArgumentException(message)

    private fun JsonElement.asObject(name: String): JsonObject = this as? JsonObject ?: fail("$name is not an object")

    private fun JsonObject.value(key: String): JsonElement = this[key] ?: fail("The key $key is missing")

    private fun JsonObject.obj(key: String): JsonObject = value(key).asObject(key)

    private fun JsonObject.text(key: String): String = textOrNull(key) ?: fail("$key is null")

    private fun JsonObject.textOrNull(key: String): String? = when (val element = value(key)) {
        JsonNull -> null
        is JsonPrimitive -> if (element.isString) element.content else fail("$key is not text")
        else -> fail("$key is not text")
    }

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
