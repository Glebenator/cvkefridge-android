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
        frozenDate: String = "null",
        thawedDate: String = "null",
    ) = "{\"id\":$id,\"at\":$at,\"origin\":\"phone-a\",\"body\":{\"type\":$type,\"batch\":{\"id\":\"b-1\"," +
        "\"productId\":\"p-1\",\"quantity\":$quantity,\"storageAreaId\":\"fridge\",\"dateAdded\":$dateAdded," +
        "\"expiryDate\":$expiryDate,\"expirySource\":$expirySource,\"dateType\":$dateType,\"openedDate\":$openedDate," +
        "\"frozenDate\":$frozenDate,\"thawedDate\":$thawedDate}}}"

    /**
     * A `batchEdited` change with no key for the date type, the opened date, the frozen date, and the thawed date, as the
     * apps wrote it before these values.
     */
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
        val thawed = batchAdded(frozenDate = "\"2026-11-11\"", thawedDate = "\"2026-11-20\"")
        assertEquals(thawed, ChangeCodec.encode(ChangeCodec.decode(thawed)))
    }

    @Test
    fun aFrozenChangeAndAThawedChangeHaveTheBatchTheStorageAreaAndTheDate() {
        for (type in listOf("batchFrozen", "batchThawed")) {
            val text = "{\"id\":\"c-3\",\"at\":3,\"origin\":\"phone-a\",\"body\":{\"type\":\"$type\"," +
                "\"batchId\":\"b-1\",\"storageAreaId\":\"freezer\",\"date\":\"2026-11-17\"}}"
            assertEquals(text, ChangeCodec.encode(ChangeCodec.decode(text)))
            assertThrows(IllegalArgumentException::class.java) { ChangeCodec.decode(text.replace(",\"storageAreaId\":\"freezer\"", "")) }
            assertThrows(IllegalArgumentException::class.java) { ChangeCodec.decode(text.replace("2026-11-17", "2026-11-31")) }
        }
        val date = checkNotNull(CalendarDate.parse("2026-11-17"))
        val frozen = ChangeCodec.decode(ChangeCodec.encode(Change("c-3", 3, "phone-a", ChangeBody.BatchFrozen("b-1", "freezer", date))))
        assertEquals(ChangeBody.BatchFrozen("b-1", "freezer", date), frozen.body)
        val thawed = ChangeCodec.decode(ChangeCodec.encode(Change("c-4", 4, "phone-a", ChangeBody.BatchThawed("b-1", "fridge", date))))
        assertEquals(ChangeBody.BatchThawed("b-1", "fridge", date), thawed.body)
    }

    @Test
    fun aChangeFromBeforeTheOptionalValuesOfABatchHasNoneOfThemAndGetsTheKeys() {
        val optional = ",\"dateType\":null,\"openedDate\":null,\"frozenDate\":null,\"thawedDate\":null"
        val old = batchAdded().replace(optional, "")
        val batch = (ChangeCodec.decode(old).body as ChangeBody.BatchAdded).batch
        assertEquals(null, batch.dateType)
        assertEquals(null, batch.openedDate)
        assertEquals(null, batch.frozenDate)
        assertEquals(null, batch.thawedDate)
        // A change from before the frozen date and the thawed date has the two older keys.
        val older = batchAdded(openedDate = "\"2026-11-11\"").replace(",\"frozenDate\":null,\"thawedDate\":null", "")
        assertEquals(batchAdded(openedDate = "\"2026-11-11\""), ChangeCodec.encode(ChangeCodec.decode(older)))
        assertEquals(batchAdded(), ChangeCodec.encode(ChangeCodec.decode(old)))

        val edit = ChangeCodec.decode(oldEdit).body as ChangeBody.BatchEdited
        assertEquals(ExpiryDate(checkNotNull(CalendarDate.parse("2026-11-12")), ExpirySource.PRINTED), edit.expiry)
        assertEquals(null, edit.openedDate)
        assertEquals(null, edit.frozenDate)
        assertEquals(null, edit.thawedDate)
        assertTrue(ChangeCodec.encode(ChangeCodec.decode(oldEdit)).endsWith("$optional}}"))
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
            batchAdded(frozenDate = "\"2026-13-01\""),
            batchAdded(thawedDate = "20261101"),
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
