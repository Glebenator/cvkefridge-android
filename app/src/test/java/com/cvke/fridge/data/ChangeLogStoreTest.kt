// Check recovery from interrupted stock writes and a retry with the same purchase.
package com.cvke.fridge.data

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ChangeCodec
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChangeLogStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val product = Product("p", "Milk", Category.DAIRY, MeasureUnit.L, null, "fk-27")
    private val batch = Batch("first", product.id, 1500, "fridge", CalendarDate.parse("2026-12-10")!!, null)
    private val initial = listOf(
        Change("p", 1, "phone", ChangeBody.ProductSaved(product)),
        Change("b", 2, "phone", ChangeBody.BatchAdded(batch)),
    )
    private val purchase = Change("next", 3, "phone", ChangeBody.BatchAdded(batch.copy(id = "second")))

    @Test
    fun aFailedAppendKeepsTheOldBytesAndTheSameSizeRetryCommitsOnce() = runBlocking {
        val file = File(folder.root, "changes.jsonl")
        val store = ChangeLogStore(file)
        store.replace(initial)
        file.appendText(" ".repeat(ChangeCodec.encode(purchase).toByteArray().size + 1))
        val original = file.readBytes()
        val blocked = folder.newFolder("changes.jsonl.new")
        val marker = File(blocked, "busy").apply { writeText("busy") }
        assertThrows(IOException::class.java) {
            runBlocking { store.appendIfUnchanged(initial, listOf(purchase)) }
        }
        assertArrayEquals(original, file.readBytes())
        assertTrue(marker.delete() && blocked.delete())
        assertTrue(store.appendIfUnchanged(initial, listOf(purchase)))
        assertEquals(original.size.toLong(), file.length())
        assertFalse(store.appendIfUnchanged(initial, listOf(purchase)))
        assertEquals(initial + purchase, store.read())
    }

    @Test
    fun restartKeepsTheLastCompleteStockFromEitherWriteFormat() = runBlocking {
        val file = File(folder.root, "changes.jsonl")
        val backup = File(folder.root, "changes.jsonl.bak")
        val pending = File(folder.root, "changes.jsonl.new")
        ChangeLogStore(file).replace(initial)
        pending.writeText("unfinished")
        assertEquals(initial, ChangeLogStore(file).read())
        assertFalse(pending.exists())
        assertTrue(file.renameTo(backup))
        file.writeText("unfinished")
        val restarted = ChangeLogStore(file)
        assertEquals(initial, restarted.read())
        assertFalse(backup.exists())
        assertTrue(restarted.appendIfUnchanged(initial, listOf(purchase)))
        assertEquals(initial + purchase, ChangeLogStore(file).read())
    }
}
