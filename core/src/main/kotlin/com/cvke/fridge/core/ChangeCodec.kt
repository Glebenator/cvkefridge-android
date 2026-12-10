package com.cvke.fridge.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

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
        val reader = FastJsonReader(json)
        val change = reader.readChangeOrNull()
        return change ?: decodeDom(json)
    }

    /** The JSON text of the change. [decode] gives the same change back. */
    fun encode(change: Change): String {
        val sb = StringBuilder(224)
        encodeTo(change, sb)
        return sb.toString()
    }

    /** Appends the JSON text of the [change] to [out]. */
    fun encodeTo(change: Change, out: StringBuilder) {
        out.append("{\"id\":")
        appendJsonString(out, change.id)
        out.append(",\"at\":")
        out.append(change.at)
        out.append(",\"origin\":")
        appendJsonString(out, change.origin)
        out.append(",\"body\":")
        encodeBodyTo(change.body, out)
        out.append('}')
    }

    private fun encodeBodyTo(body: ChangeBody, out: StringBuilder) {
        when (body) {
            is ChangeBody.ProductSaved -> {
                val p = body.product
                out.append("{\"type\":\"productSaved\",\"product\":{\"id\":")
                appendJsonString(out, p.id)
                out.append(",\"name\":")
                appendJsonString(out, p.name)
                out.append(",\"category\":\"")
                out.append(p.category.key)
                out.append("\",\"unit\":")
                appendNullableEnum(out, p.unit?.key)
                out.append(",\"barcode\":")
                appendNullableJsonString(out, p.barcode)
                out.append(",\"foodId\":")
                appendNullableJsonString(out, p.foodId)
                out.append(",\"note\":")
                appendNullableJsonString(out, p.note)
                out.append(",\"storageText\":")
                appendNullableJsonString(out, p.storageText)
                out.append("}}")
            }
            is ChangeBody.ProductDeleted -> {
                out.append("{\"type\":\"productDeleted\",\"productId\":")
                appendJsonString(out, body.productId)
                out.append('}')
            }
            is ChangeBody.StorageAreaSaved -> {
                out.append("{\"type\":\"storageAreaSaved\",\"area\":{\"id\":")
                appendJsonString(out, body.id)
                out.append(",\"name\":")
                appendJsonString(out, body.name)
                out.append(",\"kind\":\"")
                out.append(body.kind.key)
                out.append("\"}}")
            }
            is ChangeBody.StorageAreaDeleted -> {
                out.append("{\"type\":\"storageAreaDeleted\",\"storageAreaId\":")
                appendJsonString(out, body.storageAreaId)
                out.append('}')
            }
            is ChangeBody.BatchAdded -> {
                val b = body.batch
                out.append("{\"type\":\"batchAdded\",\"batch\":{\"id\":")
                appendJsonString(out, b.id)
                out.append(",\"productId\":")
                appendJsonString(out, b.productId)
                out.append(",\"quantity\":")
                out.append(b.quantity)
                out.append(",\"storageAreaId\":")
                appendJsonString(out, b.storageAreaId)
                out.append(",\"dateAdded\":\"")
                b.dateAdded.appendTo(out)
                out.append("\",\"expiryDate\":")
                appendNullableDate(out, b.expiry?.date)
                out.append(",\"expirySource\":")
                appendNullableEnum(out, b.expiry?.source?.key)
                out.append(",\"dateType\":")
                appendNullableEnum(out, b.expiry?.dateType?.key)
                out.append(",\"openedDate\":")
                appendNullableDate(out, b.openedDate)
                out.append(",\"frozenDate\":")
                appendNullableDate(out, b.frozenDate)
                out.append(",\"thawedDate\":")
                appendNullableDate(out, b.thawedDate)
                out.append("}}")
            }
            is ChangeBody.BatchEdited -> {
                out.append("{\"type\":\"batchEdited\",\"batchId\":")
                appendJsonString(out, body.batchId)
                out.append(",\"quantity\":")
                out.append(body.quantity)
                out.append(",\"storageAreaId\":")
                appendJsonString(out, body.storageAreaId)
                out.append(",\"dateAdded\":\"")
                body.dateAdded.appendTo(out)
                out.append("\",\"expiryDate\":")
                appendNullableDate(out, body.expiry?.date)
                out.append(",\"expirySource\":")
                appendNullableEnum(out, body.expiry?.source?.key)
                out.append(",\"dateType\":")
                appendNullableEnum(out, body.expiry?.dateType?.key)
                out.append(",\"openedDate\":")
                appendNullableDate(out, body.openedDate)
                out.append(",\"frozenDate\":")
                appendNullableDate(out, body.frozenDate)
                out.append(",\"thawedDate\":")
                appendNullableDate(out, body.thawedDate)
                out.append('}')
            }
            is ChangeBody.BatchOpened -> {
                out.append("{\"type\":\"batchOpened\",\"batchId\":")
                appendJsonString(out, body.batchId)
                out.append(",\"date\":\"")
                body.date.appendTo(out)
                out.append("\"}")
            }
            is ChangeBody.BatchFrozen -> {
                out.append("{\"type\":\"batchFrozen\",\"batchId\":")
                appendJsonString(out, body.batchId)
                out.append(",\"storageAreaId\":")
                appendJsonString(out, body.storageAreaId)
                out.append(",\"date\":\"")
                body.date.appendTo(out)
                out.append("\"}")
            }
            is ChangeBody.BatchThawed -> {
                out.append("{\"type\":\"batchThawed\",\"batchId\":")
                appendJsonString(out, body.batchId)
                out.append(",\"storageAreaId\":")
                appendJsonString(out, body.storageAreaId)
                out.append(",\"date\":\"")
                body.date.appendTo(out)
                out.append("\"}")
            }
            is ChangeBody.BatchUsed -> {
                out.append("{\"type\":\"batchUsed\",\"batchId\":")
                appendJsonString(out, body.batchId)
                out.append(",\"quantity\":")
                out.append(body.quantity)
                out.append(",\"date\":\"")
                body.date.appendTo(out)
                out.append("\"}")
            }
            is ChangeBody.BatchThrownAway -> {
                out.append("{\"type\":\"batchThrownAway\",\"batchId\":")
                appendJsonString(out, body.batchId)
                out.append(",\"quantity\":")
                out.append(body.quantity)
                out.append(",\"date\":\"")
                body.date.appendTo(out)
                out.append("\"}")
            }
            is ChangeBody.BatchDeleted -> {
                out.append("{\"type\":\"batchDeleted\",\"batchId\":")
                appendJsonString(out, body.batchId)
                out.append('}')
            }
            is ChangeBody.ChangeUndone -> {
                out.append("{\"type\":\"changeUndone\",\"changeId\":")
                appendJsonString(out, body.changeId)
                out.append('}')
            }
        }
    }

    private fun appendNullableEnum(out: StringBuilder, key: String?) {
        if (key == null) {
            out.append("null")
        } else {
            out.append('"')
            out.append(key)
            out.append('"')
        }
    }

    private fun appendNullableDate(out: StringBuilder, date: CalendarDate?) {
        if (date == null) {
            out.append("null")
        } else {
            out.append('"')
            date.appendTo(out)
            out.append('"')
        }
    }

    private fun appendNullableJsonString(out: StringBuilder, value: String?) {
        if (value == null) out.append("null") else appendJsonString(out, value)
    }

    private fun appendJsonString(out: StringBuilder, value: String) {
        out.append('"')
        var last = 0
        val len = value.length
        for (i in 0 until len) {
            val c = value[i]
            val code = c.code
            if (code >= 0x20 && c != '"' && c != '\\') continue
            if (i > last) out.append(value, last, i)
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> {
                    out.append("\\u00")
                    out.append(HEX[(code ushr 4) and 0xF])
                    out.append(HEX[code and 0xF])
                }
            }
            last = i + 1
        }
        if (last < len) out.append(value, last, len)
        out.append('"')
    }

    private val HEX = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f')

    /**
     * Direct streaming JSON reader for [Change]. Returns null only when `"type"` is not the first key of `body`,
     * letting [decodeDom] handle arbitrary key order without buffering.
     */
    private class FastJsonReader(private val s: String) {
        private val len = s.length
        private var pos = 0

        fun readChangeOrNull(): Change? {
            skipWs()
            if (pos >= len || s[pos] != '{') fail("The change is not an object")
            pos++
            var id: String? = null
            var at = 0L
            var origin: String? = null
            var body: ChangeBody? = null
            var seen = 0

            skipWs()
            if (pos < len && s[pos] == '}') {
                pos++
            } else {
                while (true) {
                    val key = readString("key")
                    expect(':')
                    when (key) {
                        "id" -> {
                            id = readString("id")
                            seen = seen or 1
                        }
                        "at" -> {
                            at = readLong("at")
                            seen = seen or 2
                        }
                        "origin" -> {
                            origin = readString("origin")
                            seen = seen or 4
                        }
                        "body" -> {
                            body = readBodyOrNull() ?: return null
                            seen = seen or 8
                        }
                        else -> skipValue()
                    }
                    skipWs()
                    if (pos >= len) fail("Unexpected end of JSON")
                    when (s[pos]) {
                        ',' -> pos++
                        '}' -> {
                            pos++
                            break
                        }
                        else -> fail("Expected ',' or '}' in change")
                    }
                }
            }
            skipWs()
            if (pos != len) fail("Trailing characters after JSON")
            if (seen != 15) fail("Missing required key in change")
            return Change(id!!, at, origin!!, body!!)
        }

        private fun readBodyOrNull(): ChangeBody? {
            skipWs()
            if (pos >= len || s[pos] != '{') fail("body is not an object")
            pos++
            skipWs()
            if (pos >= len || s[pos] == '}') fail("The key type is missing")
            val firstKey = readString("key")
            expect(':')
            if (firstKey != "type") return null
            val type = readString("type")
            return when (type) {
                "productSaved" -> readProductSaved()
                "productDeleted" -> readSingleStringBody("productId", ChangeBody::ProductDeleted)
                "storageAreaSaved" -> readStorageAreaSaved()
                "storageAreaDeleted" -> readSingleStringBody("storageAreaId", ChangeBody::StorageAreaDeleted)
                "batchAdded" -> readBatchAdded()
                "batchEdited" -> readBatchEdited()
                "batchOpened" -> readBatchOpened()
                "batchFrozen" -> readBatchMoved(frozen = true)
                "batchThawed" -> readBatchMoved(frozen = false)
                "batchUsed" -> readBatchTake(used = true)
                "batchThrownAway" -> readBatchTake(used = false)
                "batchDeleted" -> readSingleStringBody("batchId", ChangeBody::BatchDeleted)
                "changeUndone" -> readSingleStringBody("changeId", ChangeBody::ChangeUndone)
                else -> fail("Unknown change type: $type")
            }
        }

        private fun readProductSaved(): ChangeBody.ProductSaved {
            var product: Product? = null
            while (nextObjectEntry()) {
                val key = readString("key")
                expect(':')
                if (key == "product") product = readProduct() else skipValue()
            }
            return ChangeBody.ProductSaved(product ?: fail("The key product is missing"))
        }

        private fun readProduct(): Product {
            expect('{')
            var id: String? = null
            var name: String? = null
            var category: Category? = null
            var unit: MeasureUnit? = null
            var barcode: String? = null
            var foodId: String? = null
            var note: String? = null
            var storageText: String? = null
            var seen = 0

            skipWs()
            if (pos < len && s[pos] == '}') {
                pos++
            } else {
                while (true) {
                    val key = readString("key")
                    expect(':')
                    when (key) {
                        "id" -> {
                            id = readString("id")
                            seen = seen or 1
                        }
                        "name" -> {
                            name = readString("name")
                            seen = seen or 2
                        }
                        "category" -> {
                            val raw = readString("category")
                            category = Category.fromKey(raw) ?: fail("Unknown value of category: $raw")
                            seen = seen or 4
                        }
                        "unit" -> {
                            val raw = readNullableString("unit")
                            unit = raw?.let { MeasureUnit.fromKey(it) ?: fail("Unknown value of unit: $it") }
                            seen = seen or 8
                        }
                        "barcode" -> {
                            barcode = readNullableString("barcode")
                            seen = seen or 16
                        }
                        "foodId" -> {
                            foodId = readNullableString("foodId")
                            seen = seen or 32
                        }
                        "note" -> note = readNullableString("note")
                        "storageText" -> storageText = readNullableString("storageText")
                        else -> skipValue()
                    }
                    skipWs()
                    if (pos >= len) fail("Unexpected end of JSON")
                    when (s[pos]) {
                        ',' -> pos++
                        '}' -> {
                            pos++
                            break
                        }
                        else -> fail("Expected ',' or '}' in product")
                    }
                }
            }
            if (seen != 63) fail("Missing required key in product")
            return Product(id!!, name!!, category!!, unit, barcode, foodId, note, storageText)
        }

        private fun readStorageAreaSaved(): ChangeBody.StorageAreaSaved {
            var area: ChangeBody.StorageAreaSaved? = null
            while (nextObjectEntry()) {
                val key = readString("key")
                expect(':')
                if (key == "area") area = readArea() else skipValue()
            }
            return area ?: fail("The key area is missing")
        }

        private fun readArea(): ChangeBody.StorageAreaSaved {
            expect('{')
            var id: String? = null
            var name: String? = null
            var kind: StorageKind? = null
            var seen = 0

            skipWs()
            if (pos < len && s[pos] == '}') {
                pos++
            } else {
                while (true) {
                    val key = readString("key")
                    expect(':')
                    when (key) {
                        "id" -> {
                            id = readString("id")
                            seen = seen or 1
                        }
                        "name" -> {
                            name = readString("name")
                            seen = seen or 2
                        }
                        "kind" -> {
                            val raw = readString("kind")
                            kind = StorageKind.fromKey(raw) ?: fail("Unknown value of kind: $raw")
                            seen = seen or 4
                        }
                        else -> skipValue()
                    }
                    skipWs()
                    if (pos >= len) fail("Unexpected end of JSON")
                    when (s[pos]) {
                        ',' -> pos++
                        '}' -> {
                            pos++
                            break
                        }
                        else -> fail("Expected ',' or '}' in area")
                    }
                }
            }
            if (seen != 7) fail("Missing required key in area")
            return ChangeBody.StorageAreaSaved(id!!, name!!, kind!!)
        }

        private fun readBatchAdded(): ChangeBody.BatchAdded {
            var batch: Batch? = null
            while (nextObjectEntry()) {
                val key = readString("key")
                expect(':')
                if (key == "batch") batch = readBatch() else skipValue()
            }
            return ChangeBody.BatchAdded(batch ?: fail("The key batch is missing"))
        }

        private fun readBatch(): Batch {
            expect('{')
            var id: String? = null
            var productId: String? = null
            var quantity = 0L
            var storageAreaId: String? = null
            var dateAdded: CalendarDate? = null
            var expiryDate: CalendarDate? = null
            var expirySource: ExpirySource? = null
            var dateType: DateType? = null
            var openedDate: CalendarDate? = null
            var frozenDate: CalendarDate? = null
            var thawedDate: CalendarDate? = null
            var seen = 0

            skipWs()
            if (pos < len && s[pos] == '}') {
                pos++
            } else {
                while (true) {
                    val key = readString("key")
                    expect(':')
                    when (key) {
                        "id" -> {
                            id = readString("id")
                            seen = seen or 1
                        }
                        "productId" -> {
                            productId = readString("productId")
                            seen = seen or 2
                        }
                        "quantity" -> {
                            quantity = readLong("quantity")
                            seen = seen or 4
                        }
                        "storageAreaId" -> {
                            storageAreaId = readString("storageAreaId")
                            seen = seen or 8
                        }
                        "dateAdded" -> {
                            dateAdded = readDate("dateAdded")
                            seen = seen or 16
                        }
                        "expiryDate" -> {
                            expiryDate = readNullableDate("expiryDate")
                            seen = seen or 32
                        }
                        "expirySource" -> {
                            val raw = readNullableString("expirySource")
                            expirySource = raw?.let { ExpirySource.fromKey(it) ?: fail("Unknown value of expirySource: $it") }
                            seen = seen or 64
                        }
                        "dateType" -> {
                            val raw = readNullableString("dateType")
                            dateType = raw?.let { DateType.fromKey(it) ?: fail("Unknown value of dateType: $it") }
                        }
                        "openedDate" -> openedDate = readNullableDate("openedDate")
                        "frozenDate" -> frozenDate = readNullableDate("frozenDate")
                        "thawedDate" -> thawedDate = readNullableDate("thawedDate")
                        else -> skipValue()
                    }
                    skipWs()
                    if (pos >= len) fail("Unexpected end of JSON")
                    when (s[pos]) {
                        ',' -> pos++
                        '}' -> {
                            pos++
                            break
                        }
                        else -> fail("Expected ',' or '}' in batch")
                    }
                }
            }
            if (seen != 127) fail("Missing required key in batch")
            return Batch(
                id!!,
                productId!!,
                quantity,
                storageAreaId!!,
                dateAdded!!,
                buildExpiry(expiryDate, expirySource, dateType),
                openedDate,
                frozenDate,
                thawedDate,
            )
        }

        private fun readBatchEdited(): ChangeBody.BatchEdited {
            var batchId: String? = null
            var quantity = 0L
            var storageAreaId: String? = null
            var dateAdded: CalendarDate? = null
            var expiryDate: CalendarDate? = null
            var expirySource: ExpirySource? = null
            var dateType: DateType? = null
            var openedDate: CalendarDate? = null
            var frozenDate: CalendarDate? = null
            var thawedDate: CalendarDate? = null
            var seen = 0

            while (nextObjectEntry()) {
                val key = readString("key")
                expect(':')
                when (key) {
                    "batchId" -> {
                        batchId = readString("batchId")
                        seen = seen or 1
                    }
                    "quantity" -> {
                        quantity = readLong("quantity")
                        seen = seen or 2
                    }
                    "storageAreaId" -> {
                        storageAreaId = readString("storageAreaId")
                        seen = seen or 4
                    }
                    "dateAdded" -> {
                        dateAdded = readDate("dateAdded")
                        seen = seen or 8
                    }
                    "expiryDate" -> {
                        expiryDate = readNullableDate("expiryDate")
                        seen = seen or 16
                    }
                    "expirySource" -> {
                        val raw = readNullableString("expirySource")
                        expirySource = raw?.let { ExpirySource.fromKey(it) ?: fail("Unknown value of expirySource: $it") }
                        seen = seen or 32
                    }
                    "dateType" -> {
                        val raw = readNullableString("dateType")
                        dateType = raw?.let { DateType.fromKey(it) ?: fail("Unknown value of dateType: $it") }
                    }
                    "openedDate" -> openedDate = readNullableDate("openedDate")
                    "frozenDate" -> frozenDate = readNullableDate("frozenDate")
                    "thawedDate" -> thawedDate = readNullableDate("thawedDate")
                    else -> skipValue()
                }
            }
            if (seen != 63) fail("Missing required key in batchEdited")
            return ChangeBody.BatchEdited(
                batchId!!,
                quantity,
                storageAreaId!!,
                dateAdded!!,
                buildExpiry(expiryDate, expirySource, dateType),
                openedDate,
                frozenDate,
                thawedDate,
            )
        }

        private fun readBatchOpened(): ChangeBody.BatchOpened {
            var batchId: String? = null
            var date: CalendarDate? = null
            var seen = 0

            while (nextObjectEntry()) {
                val key = readString("key")
                expect(':')
                when (key) {
                    "batchId" -> {
                        batchId = readString("batchId")
                        seen = seen or 1
                    }
                    "date" -> {
                        date = readDate("date")
                        seen = seen or 2
                    }
                    else -> skipValue()
                }
            }
            if (seen != 3) fail("Missing required key in batchOpened")
            return ChangeBody.BatchOpened(batchId!!, date!!)
        }

        private fun readBatchMoved(frozen: Boolean): ChangeBody {
            var batchId: String? = null
            var storageAreaId: String? = null
            var date: CalendarDate? = null
            var seen = 0

            while (nextObjectEntry()) {
                val key = readString("key")
                expect(':')
                when (key) {
                    "batchId" -> {
                        batchId = readString("batchId")
                        seen = seen or 1
                    }
                    "storageAreaId" -> {
                        storageAreaId = readString("storageAreaId")
                        seen = seen or 2
                    }
                    "date" -> {
                        date = readDate("date")
                        seen = seen or 4
                    }
                    else -> skipValue()
                }
            }
            if (seen != 7) fail(if (frozen) "Missing required key in batchFrozen" else "Missing required key in batchThawed")
            return if (frozen) {
                ChangeBody.BatchFrozen(batchId!!, storageAreaId!!, date!!)
            } else {
                ChangeBody.BatchThawed(batchId!!, storageAreaId!!, date!!)
            }
        }

        private fun readBatchTake(used: Boolean): ChangeBody {
            var batchId: String? = null
            var quantity = 0L
            var date: CalendarDate? = null
            var seen = 0

            while (nextObjectEntry()) {
                val key = readString("key")
                expect(':')
                when (key) {
                    "batchId" -> {
                        batchId = readString("batchId")
                        seen = seen or 1
                    }
                    "quantity" -> {
                        quantity = readLong("quantity")
                        seen = seen or 2
                    }
                    "date" -> {
                        date = readDate("date")
                        seen = seen or 4
                    }
                    else -> skipValue()
                }
            }
            if (seen != 7) fail("Missing required key in batch take")
            return if (used) ChangeBody.BatchUsed(batchId!!, quantity, date!!) else ChangeBody.BatchThrownAway(batchId!!, quantity, date!!)
        }

        private inline fun <T : ChangeBody> readSingleStringBody(field: String, build: (String) -> T): T {
            var value: String? = null
            while (nextObjectEntry()) {
                val key = readString("key")
                expect(':')
                if (key == field) value = readString(field) else skipValue()
            }
            return build(value ?: fail("The key $field is missing"))
        }

        private fun buildExpiry(date: CalendarDate?, source: ExpirySource?, dateType: DateType?): ExpiryDate? {
            if (date == null && source == null) {
                if (dateType != null) fail("A dateType needs a printed expiry date")
                return null
            }
            if (date == null || source == null) fail("expiryDate and expirySource must both have a value, or both be null")
            if (dateType != null && source != ExpirySource.PRINTED) fail("A dateType needs a printed expiry date")
            return ExpiryDate(date, source, dateType)
        }

        /** Advances past `,` to the next entry in an open object, or consumes `}` and returns false. */
        private fun nextObjectEntry(): Boolean {
            skipWs()
            if (pos >= len) fail("Unexpected end of JSON")
            return when (s[pos]) {
                ',' -> {
                    pos++
                    true
                }
                '}' -> {
                    pos++
                    false
                }
                else -> fail("Expected ',' or '}'")
            }
        }

        private fun expect(ch: Char) {
            skipWs()
            if (pos >= len || s[pos] != ch) fail("Expected '$ch'")
            pos++
        }

        private fun skipWs() {
            while (pos < len) {
                val c = s[pos]
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++ else break
            }
        }

        private fun readNullableString(name: String): String? {
            skipWs()
            if (pos < len && s[pos] == 'n') {
                consumeNull(name)
                return null
            }
            return readString(name)
        }

        private fun readString(name: String): String {
            skipWs()
            if (pos >= len || s[pos] != '"') fail("$name is not text")
            pos++
            val start = pos
            while (pos < len) {
                val c = s[pos]
                if (c == '"') {
                    val result = s.substring(start, pos)
                    pos++
                    return result
                }
                if (c == '\\') return readEscapedString(start)
                if (c.code < 0x20) fail("Unescaped control character in $name")
                pos++
            }
            fail("Unterminated string for $name")
        }

        private fun readEscapedString(start: Int): String {
            val sb = StringBuilder(pos - start + 16)
            sb.append(s, start, pos)
            while (pos < len) {
                val c = s[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (pos >= len) fail("Unterminated escape")
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > len) fail("Short unicode escape")
                                var code = 0
                                for (i in 0 until 4) {
                                    val digit = hexValue(s[pos++])
                                    if (digit < 0) fail("Invalid unicode escape")
                                    code = (code shl 4) or digit
                                }
                                sb.append(code.toChar())
                            }
                            else -> fail("Invalid escape: \\$esc")
                        }
                    }
                    c.code < 0x20 -> fail("Unescaped control character")
                    else -> sb.append(c)
                }
            }
            fail("Unterminated string")
        }

        private fun hexValue(c: Char): Int = when (c) {
            in '0'..'9' -> c - '0'
            in 'a'..'f' -> c - 'a' + 10
            in 'A'..'F' -> c - 'A' + 10
            else -> -1
        }

        private fun readNullableDate(name: String): CalendarDate? {
            skipWs()
            if (pos < len && s[pos] == 'n') {
                consumeNull(name)
                return null
            }
            return readDate(name)
        }

        private fun readDate(name: String): CalendarDate {
            skipWs()
            if (pos >= len || s[pos] != '"') fail("$name is not text")
            // Fast path: 10-character unescaped ASCII date "YYYY-MM-DD" without allocating a String.
            if (pos + 11 < len && s[pos + 11] == '"' && s[pos + 5] == '-' && s[pos + 8] == '-') {
                val p = pos + 1
                val d0 = s[p] - '0'
                val d1 = s[p + 1] - '0'
                val d2 = s[p + 2] - '0'
                val d3 = s[p + 3] - '0'
                val m0 = s[p + 5] - '0'
                val m1 = s[p + 6] - '0'
                val dy0 = s[p + 8] - '0'
                val dy1 = s[p + 9] - '0'
                if ((d0 or d1 or d2 or d3 or m0 or m1 or dy0 or dy1) >= 0 &&
                    d0 <= 9 && d1 <= 9 && d2 <= 9 && d3 <= 9 && m0 <= 9 && m1 <= 9 && dy0 <= 9 && dy1 <= 9
                ) {
                    val year = d0 * 1000 + d1 * 100 + d2 * 10 + d3
                    val month = m0 * 10 + m1
                    val day = dy0 * 10 + dy1
                    pos += 12
                    return CalendarDate.of(year, month, day) ?: fail("$name is not a date")
                }
            }
            val text = readString(name)
            return CalendarDate.parse(text) ?: fail("$name is not a date: $text")
        }

        private fun readLong(name: String): Long {
            skipWs()
            if (pos >= len) fail("$name is not a whole number")
            val start = pos
            var negative = false
            if (s[pos] == '-') {
                negative = true
                pos++
                if (pos >= len) fail("$name is not a whole number")
            }
            val digitStart = pos
            val first = s[pos]
            if (first !in '0'..'9') fail("$name is not a whole number")
            if (first == '0') {
                pos++
                if (pos < len && s[pos] in '0'..'9') fail("$name has leading zero")
            } else {
                pos++
                while (pos < len && s[pos] in '0'..'9') pos++
            }
            if (pos < len && (s[pos] == '.' || s[pos] == 'e' || s[pos] == 'E')) {
                fail("$name is not a whole number")
            }
            val count = pos - digitStart
            if (count <= 18) {
                var value = 0L
                for (i in digitStart until pos) {
                    value = value * 10L + (s[i] - '0')
                }
                return if (negative) -value else value
            }
            return s.substring(start, pos).toLongOrNull() ?: fail("$name is not a whole number")
        }

        private fun consumeNull(name: String) {
            if (pos + 4 <= len && s[pos] == 'n' && s[pos + 1] == 'u' && s[pos + 2] == 'l' && s[pos + 3] == 'l') {
                pos += 4
            } else {
                fail("$name is invalid")
            }
        }

        private fun skipValue(depth: Int = 0) {
            if (depth > 128) fail("JSON nesting too deep")
            skipWs()
            if (pos >= len) fail("Unexpected end of JSON")
            when (s[pos]) {
                '"' -> readString("value")
                '{' -> {
                    pos++
                    skipWs()
                    if (pos < len && s[pos] == '}') {
                        pos++
                        return
                    }
                    while (true) {
                        readString("key")
                        expect(':')
                        skipValue(depth + 1)
                        skipWs()
                        if (pos >= len) fail("Unexpected end of JSON")
                        when (s[pos]) {
                            ',' -> pos++
                            '}' -> {
                                pos++
                                return
                            }
                            else -> fail("Expected ',' or '}'")
                        }
                    }
                }
                '[' -> {
                    pos++
                    skipWs()
                    if (pos < len && s[pos] == ']') {
                        pos++
                        return
                    }
                    while (true) {
                        skipValue(depth + 1)
                        skipWs()
                        if (pos >= len) fail("Unexpected end of JSON")
                        when (s[pos]) {
                            ',' -> pos++
                            ']' -> {
                                pos++
                                return
                            }
                            else -> fail("Expected ',' or ']'")
                        }
                    }
                }
                't' -> {
                    if (pos + 4 <= len && s.regionMatches(pos, "true", 0, 4)) pos += 4 else fail("Invalid token")
                }
                'f' -> {
                    if (pos + 5 <= len && s.regionMatches(pos, "false", 0, 5)) pos += 5 else fail("Invalid token")
                }
                'n' -> consumeNull("value")
                '-', in '0'..'9' -> skipNumber()
                else -> fail("Unexpected token in JSON")
            }
        }

        private fun skipNumber() {
            if (s[pos] == '-') pos++
            if (pos >= len || s[pos] !in '0'..'9') fail("Invalid number")
            if (s[pos] == '0') {
                pos++
            } else {
                while (pos < len && s[pos] in '0'..'9') pos++
            }
            if (pos < len && s[pos] == '.') {
                pos++
                if (pos >= len || s[pos] !in '0'..'9') fail("Invalid number")
                while (pos < len && s[pos] in '0'..'9') pos++
            }
            if (pos < len && (s[pos] == 'e' || s[pos] == 'E')) {
                pos++
                if (pos < len && (s[pos] == '+' || s[pos] == '-')) pos++
                if (pos >= len || s[pos] !in '0'..'9') fail("Invalid number")
                while (pos < len && s[pos] in '0'..'9') pos++
            }
        }
    }

    /** Fallback decoder for JSON objects whose `body` does not put `"type"` first. */
    private fun decodeDom(json: String): Change {
        val root = Json.parseToJsonElement(json).asObject("The change")
        return Change(
            id = root.text("id"),
            at = root.long("at"),
            origin = root.text("origin"),
            body = decodeBody(root.obj("body")),
        )
    }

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
