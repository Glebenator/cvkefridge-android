// Check the contents of backup archives and reject invalid files.
package com.cvke.fridge.backup

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ChangeCodec
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.photo.PhotoFiles
import com.cvke.fridge.photo.ProductPhoto
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupArchiveTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val date = CalendarDate.parse("2026-12-17")!!
    private val product = Product("milk", "Lait", Category.DAIRY, MeasureUnit.L, "3017620422003", "fk-1", "Étagère 2\n🥛", "Keep cold")
    private val batch = Batch(
        "first", product.id, 1750, "extra", date, ExpiryDate(date, ExpirySource.PRINTED, DateType.USE_BY),
    )
    private val changes = listOf(
        ChangeBody.StorageAreaSaved("extra", "Kitchen", StorageKind.FRIDGE),
        ChangeBody.ProductSaved(product),
        ChangeBody.BatchAdded(batch),
        ChangeBody.BatchOpened("first", date),
        ChangeBody.BatchUsed("first", 250, date),
        ChangeBody.BatchFrozen("first", "freezer", date),
        ChangeBody.BatchThawed("first", "extra", date),
        ChangeBody.BatchAdded(batch.copy(id = "second", expiry = ExpiryDate(date, ExpirySource.ESTIMATED))),
        ChangeBody.BatchThrownAway("second", 1750, date),
        ChangeBody.BatchDeleted("first"),
        ChangeBody.ChangeUndone("c9"),
    ).mapIndexed { index, body -> Change("c$index", index.toLong(), "other-phone", body) }
    private val bytes = ByteArray(8192) { (it % 251).toByte() }
    private val archive = BackupArchive { checkBackup(it.readBytes().contentEquals(bytes)) }

    private fun write(): File = runBlocking {
        val photo = folder.newFile().apply { writeBytes(bytes) }
        val file = folder.newFile()
        archive.write(file, 1780000000000, BackupLog.from(changes), mapOf("milk" to ProductPhoto(photo.path)))
        file
    }

    private fun read(file: File) = runBlocking { archive.read(file, folder.newFolder()) }

    @Test
    fun roundTripKeepsTheFullLogAndPhotoButUsesANewPrivatePhotoName() {
        val file = write()
        ZipFile(file).use { zip ->
            assertEquals(setOf("backup.json", "changes.jsonl", "photos/milk.jpg"), zip.entries().asSequence().map { it.name }.toSet())
        }
        val restored = read(file)
        assertEquals(1780000000000, restored.createdAt)
        assertEquals(changes, restored.log.changes)
        assertEquals(Inventory.replay(changes), restored.log.inventory)
        assertEquals(listOf(BackupProduct("Lait", 1500, MeasureUnit.L)), restored.summary.products)
        assertEquals(1, restored.summary.activeBatches)
        assertEquals(1, restored.summary.customAreas)
        assertEquals(2, restored.summary.history)
        assertEquals(1, restored.summary.photos)
        assertEquals(changes.size, restored.summary.changes)
        val name = restored.photoNames.getValue("milk")
        assertEquals("milk", PhotoFiles.productOf(name))
        assertArrayEquals(bytes, File(restored.folder, "photos/$name").readBytes())
        assertNotEquals(name, read(file).photoNames["milk"])
    }

    @Test
    fun aLineCanCrossAReadBoundaryButCannotExceedTheLimit() {
        fun line(note: String) = Change("prod", 1, "phone", ChangeBody.ProductSaved(product.copy(note = note)))
        val room = BackupLog.MAX_LINE_BYTES - ChangeCodec.encode(line("a")).encodeToByteArray().size + 1
        val full = line("a".repeat(room))
        val file = folder.newFile()
        val first = ChangeCodec.encode(changes.first()) + "\n"
        file.writeText(first + ChangeCodec.encode(full) + "\n")
        assertEquals(listOf(changes.first(), full), runBlocking { BackupLog.read(file).changes })
        file.writeText(first + ChangeCodec.encode(line("a".repeat(room + 1))) + "\n")
        assertThrows(BackupTooLarge::class.java) { runBlocking { BackupLog.read(file) } }
        file.writeText(first + ChangeCodec.encode(full))
        assertThrows(InvalidBackup::class.java) { runBlocking { BackupLog.read(file) } }
    }

    @Test
    fun damageToThePrivateFilesDuringReviewBlocksInstallation() {
        val source = write()
        for (damage in listOf("log", "photo", "missing", "extra")) {
            val copy = read(source)
            runBlocking { copy.verify() }
            val photo = File(copy.folder, "photos/" + copy.photoNames.getValue("milk"))
            when (damage) {
                "log" -> File(copy.folder, "changes.jsonl").writeText("")
                "photo" -> photo.writeBytes(ByteArray(bytes.size))
                "missing" -> photo.delete()
                "extra" -> File(copy.folder, "photos/other.jpg").writeBytes(bytes)
            }
            assertThrows(IOException::class.java) { runBlocking { copy.verify() } }
        }
    }

    @Test
    fun aValidZipWithMissingOrAlteredContentsIsNotABackup() {
        val good = write()
        val edits = listOf<(MutableMap<String, ByteArray>) -> Unit>(
            { it.remove("changes.jsonl") },
            { it.remove("photos/milk.jpg") },
            { it.remove("backup.json") },
            { it["photos/milk.jpg"]!![1]++ },
            { it["changes.jsonl"] = it.getValue("changes.jsonl").decodeToString().replace("Lait", "Salt").encodeToByteArray() },
            { it["../changes.jsonl"] = it.getValue("changes.jsonl") },
            { it["photos/unknown.jpg"] = it.remove("photos/milk.jpg")!! },
            { it["phone-id"] = "private".encodeToByteArray() },
        )
        for (edit in edits) {
            val bad = editZip(good, edit)
            assertThrows(IOException::class.java) { read(bad) }
        }
    }

    @Test
    fun newerFormatTruncatedFileAndOversizedEntryAreRefused() {
        val good = write()
        val newer = editZip(good) {
            it["backup.json"] = it.getValue("backup.json").decodeToString().replace("\"version\":1", "\"version\":2").encodeToByteArray()
        }
        assertThrows(UnsupportedBackup::class.java) { read(newer) }
        val large = editZip(good) { it["photos/milk.jpg"] = ByteArray(4 * 1024 * 1024 + 1) }
        assertThrows(BackupTooLarge::class.java) { read(large) }
        val length = good.length()
        for (end in listOf(length - 1, length / 2, 1L, 0L)) {
            RandomAccessFile(good, "rw").use { it.setLength(end) }
            assertThrows(InvalidBackup::class.java) { read(good) }
        }
    }

    @Test
    fun duplicateOrInvalidChangesCannotSilentlyDisappearOnReplay() {
        fun invalid(log: List<Change>) = assertThrows(InvalidBackup::class.java) { runBlocking { BackupLog.from(log) } }
        invalid(changes + changes.first())
        invalid(changes.drop(1))
        invalid(changes + Change("bad", 20, "phone", ChangeBody.BatchDeleted("missing")))
        invalid(listOf(changes.first().copy(at = Long.MAX_VALUE)))
        invalid(listOf(changes.first().copy(id = "../bad")))
        val bad = product.copy(id = "../../bad")
        invalid(listOf(Change("c", 0, "phone", ChangeBody.ProductSaved(bad))))
    }

    @Test
    fun noActiveBatchesStillKeepsTheHistory() {
        val ended = changes + Change("used", 20, "phone", ChangeBody.BatchUsed("first", 1500, date))
        val file = folder.newFile()
        runBlocking { archive.write(file, 123, BackupLog.from(ended), emptyMap()) }
        val copy = read(file)
        assertTrue(copy.log.inventory.activeBatches.isEmpty())
        assertEquals(3, copy.summary.history)
        assertEquals(0L, copy.summary.products.single().quantity)
        assertEquals(ended, copy.log.changes)
    }

    private fun editZip(original: File, edit: (MutableMap<String, ByteArray>) -> Unit): File {
        val entries = ZipFile(original).use { zip ->
            zip.entries().asSequence().associate { entry -> entry.name to zip.getInputStream(entry).use { it.readBytes() } }.toMutableMap()
        }
        edit(entries)
        val result = folder.newFile()
        ZipOutputStream(result.outputStream()).use { out ->
            entries.forEach { (name, data) ->
                out.putNextEntry(ZipEntry(name))
                out.write(data)
                out.closeEntry()
            }
        }
        return result
    }
}
