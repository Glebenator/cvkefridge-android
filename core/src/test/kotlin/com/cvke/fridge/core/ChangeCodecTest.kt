package com.cvke.fridge.core

import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangeCodecTest {
    /** A `batchAdded` change. Each argument is JSON text. */
    private fun batchAdded(
        id: String = "\"c-1\"",
        at: String = "1",
        type: String = "\"batchAdded\"",
        quantity: String = "1000",
        dateAdded: String = "\"2026-11-10\"",
        expiryDate: String = "\"2026-11-12\"",
        expirySource: String = "\"printed\"",
        dateType: String = "null",
        openedDate: String = "null",
    ) = "{\"id\":$id,\"at\":$at,\"origin\":\"phone-a\",\"body\":{\"type\":$type,\"batch\":{\"id\":\"b-1\"," +
        "\"productId\":\"p-1\",\"quantity\":$quantity,\"storageAreaId\":\"fridge\",\"dateAdded\":$dateAdded," +
        "\"expiryDate\":$expiryDate,\"expirySource\":$expirySource,\"dateType\":$dateType,\"openedDate\":$openedDate}}}"

    /** A `batchEdited` change with no `dateType` key and no `openedDate` key, as the apps wrote it before these values. */
    private val oldEdit = "{\"id\":\"c-2\",\"at\":2,\"origin\":\"phone-a\",\"body\":{\"type\":\"batchEdited\"," +
        "\"batchId\":\"b-1\",\"quantity\":500,\"storageAreaId\":\"fridge\",\"dateAdded\":\"2026-11-10\"," +
        "\"expiryDate\":\"2026-11-12\",\"expirySource\":\"printed\"}}"

    @Test
    fun everyChangeOfTheVectorsSurvivesEncodeAndDecode() {
        var count = 0
        for (case in SpecFiles.cases("change-log.json")) {
            for (element in case.getValue("changes") as JsonArray) {
                val change = ChangeCodec.decode(element.toString())
                val again = ChangeCodec.decode(ChangeCodec.encode(change))
                assertEquals("change ${change.id} of ${case["name"]}", change, again)
                count++
            }
        }
        assertTrue("The vector file has no changes", count > 0)
    }

    @Test
    fun theTextIsTheShapeOfTheVectors() {
        val text = batchAdded()
        assertEquals(text, ChangeCodec.encode(ChangeCodec.decode(text)))
        val opened = batchAdded(dateType = "\"useBy\"", openedDate = "\"2026-11-11\"")
        assertEquals(opened, ChangeCodec.encode(ChangeCodec.decode(opened)))
    }

    @Test
    fun aChangeFromBeforeTheDateTypeAndTheOpenedDateHasNeitherAndGetsTheKeys() {
        val old = batchAdded().replace(",\"dateType\":null,\"openedDate\":null", "")
        val batch = (ChangeCodec.decode(old).body as ChangeBody.BatchAdded).batch
        assertEquals(null, batch.dateType)
        assertEquals(null, batch.openedDate)
        assertEquals(batchAdded(), ChangeCodec.encode(ChangeCodec.decode(old)))

        val edit = ChangeCodec.decode(oldEdit).body as ChangeBody.BatchEdited
        assertEquals(ExpiryDate(checkNotNull(CalendarDate.parse("2026-11-12")), ExpirySource.PRINTED), edit.expiry)
        assertEquals(null, edit.openedDate)
        assertTrue(ChangeCodec.encode(ChangeCodec.decode(oldEdit)).endsWith(",\"dateType\":null,\"openedDate\":null}}"))
    }

    @Test
    fun invalidInputThrows() {
        val bad = listOf(
            "not json",
            "[]",
            batchAdded(type = "\"batchMoved\""),
            batchAdded(dateAdded = "\"2026-02-30\""),
            batchAdded(dateAdded = "\"２０２６-11-10\""),
            batchAdded(expirySource = "\"guessed\""),
            batchAdded(expirySource = "null"),
            batchAdded(expiryDate = "null"),
            batchAdded(quantity = "\"1000\""),
            batchAdded(quantity = "1.5"),
            batchAdded(id = "1"),
            batchAdded(at = "null"),
            batchAdded(dateType = "\"sellBy\""),
            batchAdded(dateType = "\"useBy\"", expirySource = "\"estimated\""),
            batchAdded(dateType = "\"bestBefore\"", expiryDate = "null", expirySource = "null"),
            batchAdded(openedDate = "\"2026-13-01\""),
            batchAdded(openedDate = "20261101"),
            oldEdit.replace("\"expirySource\":\"printed\"", "\"expirySource\":\"chosen\",\"dateType\":\"useBy\""),
        )
        for (text in bad) {
            assertThrows(text, IllegalArgumentException::class.java) { ChangeCodec.decode(text) }
        }
        val noteNotText = "{\"id\":\"c-1\",\"at\":1,\"origin\":\"phone-a\",\"body\":{\"type\":\"productSaved\"," +
            "\"product\":{\"id\":\"p-1\",\"name\":\"Jam\",\"category\":\"condiment\",\"unit\":null," +
            "\"barcode\":null,\"foodId\":null,\"note\":5}}}"
        assertThrows(IllegalArgumentException::class.java) { ChangeCodec.decode(noteNotText) }
        val storageTextNotText = noteNotText.replace("\"note\":5", "\"note\":null,\"storageText\":5")
        assertThrows(IllegalArgumentException::class.java) { ChangeCodec.decode(storageTextNotText) }
        val withoutExpiryKeys = batchAdded().replace(",\"expiryDate\":\"2026-11-12\",\"expirySource\":\"printed\"", "")
        assertThrows(IllegalArgumentException::class.java) { ChangeCodec.decode(withoutExpiryKeys) }
    }
}
