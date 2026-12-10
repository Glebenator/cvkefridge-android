package com.cvke.fridge.data

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import java.io.FileOutputStream
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Crash-recovery and whole-action atomicity tests for [ChangeLogJournal]. */
class ChangeLogJournalTest {
    private val today = checkNotNull(CalendarDate.parse("2026-12-09"))

    private fun productSaved(id: String, name: String, at: Long) = Change(
        id = id,
        at = at,
        origin = "phone-1",
        body = ChangeBody.ProductSaved(Product("p-$id", name, Category.DAIRY, MeasureUnit.PCS, null, null)),
    )

    private fun batchAdded(id: String, productId: String, at: Long) = Change(
        id = id,
        at = at,
        origin = "phone-1",
        body = ChangeBody.BatchAdded(Batch("b-$id", productId, 1_000L, "fridge", today, null)),
    )

    @Test
    fun interruptedAppendMidLineOrMidMultiChangeActionDropsOnlyIncompleteAction() {
        val journal = Files.createTempFile("cvke-journal", ".journal").toFile()
        try {
            val baseLength = 123L
            val baseCrc = 0x12345678
            val firstAction = listOf(productSaved("c1", "Milk", 1L))
            val secondAction = listOf(productSaved("c2", "Crème fraîche", 2L), batchAdded("c3", "p-c2", 3L))

            val header = ChangeLogJournal.encodeHeader(baseLength, baseCrc)
            val frame1 = ChangeLogJournal.encodeFrame(firstAction)
            val frame2 = ChangeLogJournal.encodeFrame(secondAction)

            // Truncate frame2 right in the middle (after first change / mid-UTF-8 byte of second action).
            val cutAt = frame2.size / 2
            FileOutputStream(journal).use { out ->
                out.write(header)
                out.write(frame1)
                out.write(frame2, 0, cutAt)
            }

            val recovered = ArrayList<Change>()
            val scan = ChangeLogJournal.readValidFrames(journal, baseLength, baseCrc, recovered)
            assertTrue(scan.headerMatched)
            assertEquals((header.size + frame1.size).toLong(), scan.validOffset)
            // Neither change of the interrupted secondAction is replayed; firstAction survives intact.
            assertEquals(firstAction, recovered)
        } finally {
            journal.delete()
        }
    }

    @Test
    fun corruptedByteInFramePayloadFailsCrcAndIsIgnored() {
        val journal = Files.createTempFile("cvke-journal-crc", ".journal").toFile()
        try {
            val header = ChangeLogJournal.encodeHeader(0L, 0)
            val frame1 = ChangeLogJournal.encodeFrame(listOf(productSaved("c1", "Eggs", 1L)))
            val frame2 = ChangeLogJournal.encodeFrame(listOf(productSaved("c2", "Butter", 2L)))
            // Flip a bit in frame2's payload.
            frame2[frame2.lastIndex - 2] = (frame2[frame2.lastIndex - 2].toInt() xor 0xFF).toByte()

            FileOutputStream(journal).use { out ->
                out.write(header)
                out.write(frame1)
                out.write(frame2)
            }

            val recovered = ArrayList<Change>()
            val scan = ChangeLogJournal.readValidFrames(journal, 0L, 0, recovered)
            assertTrue(scan.headerMatched)
            assertEquals((header.size + frame1.size).toLong(), scan.validOffset)
            assertEquals(listOf(productSaved("c1", "Eggs", 1L)), recovered)
        } finally {
            journal.delete()
        }
    }

    @Test
    fun staleJournalForReplacedBaseFileIsIgnored() {
        val journal = Files.createTempFile("cvke-journal-stale", ".journal").toFile()
        try {
            FileOutputStream(journal).use { out ->
                out.write(ChangeLogJournal.encodeHeader(100L, 0x1111))
                out.write(ChangeLogJournal.encodeFrame(listOf(productSaved("c1", "Old", 1L))))
            }

            val recovered = ArrayList<Change>()
            val scan = ChangeLogJournal.readValidFrames(journal, 200L, 0x2222, recovered)
            assertFalse(scan.headerMatched)
            assertEquals(emptyList<Change>(), recovered)
        } finally {
            journal.delete()
        }
    }
}
