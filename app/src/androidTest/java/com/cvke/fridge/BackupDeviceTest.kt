package com.cvke.fridge

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ActivityScenario
import com.cvke.fridge.backup.BackupArchive
import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.photo.ProductPhoto
import com.cvke.fridge.reminder.ReminderSettings
import com.cvke.fridge.settings.AppearanceSettings
import com.cvke.fridge.settings.RecentSettings
import java.io.File
import java.util.UUID
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Only the system picker is replaced. The app reads and writes real files through ContentResolver. */
internal object TestBackupFiles {
    class Pick<T> : ActivityResultContract<T, Uri?>() {
        var uri: Uri? = null
        override fun createIntent(context: Context, input: T) = Intent()
        override fun getSynchronousResult(context: Context, input: T) = SynchronousResult(uri)
        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = null
    }

    val create = Pick<String>()
    val open = Pick<Array<String>>()
    fun newDocument(context: Context): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "cvke-test-" + UUID.randomUUID() + ".zip")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return checkNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
    }
}

class BackupDeviceTest : DeviceTest() {
    private val documents = mutableListOf<Uri>()

    private fun document() = TestBackupFiles.newDocument(app).also { documents.add(it) }

    private fun tap(tag: String) {
        waitFor(hasTestTag(tag))
        val node = rule.onNodeWithTag(tag)
        if (tag !in setOf("tab_settings", "tab_history", "back", "backup_dismiss", "backup_confirm")) {
            node.performScrollTo()
        }
        node.performClick()
    }

    private fun settings() {
        tap("tab_settings")
        tap("settings_backup")
        waitFor(hasTestTag("backup_screen"))
    }

    private fun log() = runBlocking { changeLog.read() }

    private fun photo(id: String, color: Int) = runBlocking {
        val bitmap = createBitmap(320, 200).apply { eraseColor(color) }
        val result = app.photos.save(id) { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
        bitmap.recycle()
        File(result.path)
    }

    private fun localChanges(): List<Change> {
        val milk = Product("local", "Fresh milk", Category.DAIRY, MeasureUnit.L, "3017620422003", null, "Use first")
        return listOf(
            Change("p", 1, "phone", ChangeBody.ProductSaved(milk)),
            Change("b", 2, "phone", ChangeBody.BatchAdded(Batch("batch", milk.id, 1750, "fridge", today(), null))),
            Change("use", 3, "phone", ChangeBody.BatchUsed("batch", 250, today())),
            Change("undo", 4, "phone", ChangeBody.ChangeUndone("use")),
        )
    }

    @After
    fun removeTestFiles() {
        scenario?.close()
        scenario = null
        TestBackupFiles.open.uri = null
        TestBackupFiles.create.uri = null
        for (uri in documents) app.contentResolver.delete(uri, null, null)
        runBlocking {
            app.photos.clean(emptySet())
            app.appearance.updateData { AppearanceSettings() }
            app.recent.updateData { RecentSettings() }
            app.reminders.replaceSettings(ReminderSettings())
        }
    }

    @Test
    fun saveReviewCancelSaveCurrentAndRestoreKeepBothCopiesAndPhoneSettings() {
        val original = SampleInventory.changes(today())
        val input = document()
        val safety = document()
        start(original)
        val milk = photo("sample-milk", Color.RED).readBytes()
        val historyPhoto = photo("sample-curry", Color.GREEN).readBytes()
        settings()
        TestBackupFiles.create.uri = input
        tap("backup_save")
        waitFor(hasText(app.getString(R.string.backup_saved)))
        scenario!!.close()

        val current = localChanges()
        val preferences = ReminderSettings(minuteOfDay = 625, leadDays = 1, offerDismissed = true)
        val hidden = RecentSettings(mapOf("local" to 10L))
        val id = runBlocking {
            app.reminders.replaceSettings(preferences)
            app.appearance.updateData { AppearanceSettings(false) }
            app.recent.updateData { hidden }
            app.phoneId.get()
        }
        start(current)
        val previous = photo("local", Color.BLUE)
        val priorBytes = previous.readBytes()
        settings()
        TestBackupFiles.open.uri = input
        tap("backup_choose")
        waitFor(hasTestTag("backup_preview"))
        val counts = app.getString(R.string.backup_compare, app.getString(R.string.backup_photos), "1", "2")
        rule.onNode(hasContentDescription(counts)).assertIsDisplayed()
        tap("backup_products")
        waitFor(hasText("Baby spinach"))
        rule.onNodeWithTag("products_phone").performClick()
        waitFor(hasText("Fresh milk"))
        tap("back")
        scenario!!.recreate()
        tap("backup_restore")
        val warning = hasText(app.getString(R.string.backup_confirm_body))
        waitFor(warning)
        rule.onNode(warning).assertIsDisplayed()
        tap("backup_dismiss")
        tap("backup_cancel")
        assertEquals(current, log())
        assertArrayEquals(priorBytes, previous.readBytes())

        tap("backup_choose")
        TestBackupFiles.create.uri = safety
        tap("backup_safety")
        waitFor(hasText(app.getString(R.string.backup_safety_saved)))
        assertEquals(current, log())
        assertArrayEquals(priorBytes, previous.readBytes())
        // A provider change after the review cannot change what the person approved.
        app.contentResolver.openOutputStream(input, "wt")!!.use { it.write(0) }
        tap("backup_restore")
        tap("backup_confirm")
        waitFor(hasText(app.getString(R.string.backup_restored)))
        assertEquals(original, log())
        assertEquals(Inventory.replay(original), inventory())
        assertFalse(previous.exists())
        val photos = app.photos.photos.value
        assertEquals(setOf("sample-milk", "sample-curry"), photos.keys)
        assertArrayEquals(milk, File(photos.getValue("sample-milk").path).readBytes())
        assertArrayEquals(historyPhoto, File(photos.getValue("sample-curry").path).readBytes())
        runBlocking {
            assertEquals(id, app.phoneId.get())
            assertEquals(preferences, app.reminders.settings.first())
            assertEquals(AppearanceSettings(false), app.appearance.data.first())
            assertEquals(hidden, app.recent.data.first())
        }
        tap("back")
        tap("tab_history")
        waitFor(hasTestTag("history_summary"))
        scenario!!.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor(hasTestTag("add_food"))
        assertEquals(original, log())
        settings()
        TestBackupFiles.open.uri = safety
        tap("backup_choose")
        tap("backup_restore")
        tap("backup_confirm")
        waitFor(hasText(app.getString(R.string.backup_restored)))
        assertEquals(current, log())
        val copy = app.photos.photos.value.getValue("local")
        assertArrayEquals(priorBytes, File(copy.path).readBytes())
        assertTrue(FakeServer.requests.isEmpty())
    }

    @Test
    fun cancelledPickersBadInputAndAFailedSafetyCopyKeepTheCurrentData() {
        val current = localChanges()
        val damaged = document()
        val input = document()
        app.contentResolver.openOutputStream(damaged)!!.use { it.write(byteArrayOf(80, 75, 3, 4, 0)) }
        start(current)
        val file = photo("local", Color.GREEN)
        val bytes = file.readBytes()
        settings()
        tap("backup_save")
        tap("backup_choose")
        rule.onNodeWithTag("backup_result").assertDoesNotExist()
        TestBackupFiles.open.uri = damaged
        tap("backup_choose")
        waitFor(hasText(app.getString(R.string.backup_invalid)))
        rule.onNodeWithTag("backup_restore").assertDoesNotExist()
        TestBackupFiles.create.uri = input
        tap("backup_save")
        waitFor(hasText(app.getString(R.string.backup_saved)))
        TestBackupFiles.open.uri = input
        tap("backup_choose")
        // A provider must never overwrite the selected nonempty file with the safety copy.
        tap("backup_safety")
        waitFor(hasText(app.getString(R.string.backup_save_failed)))
        tap("backup_cancel")
        assertEquals(current, log())
        assertArrayEquals(bytes, file.readBytes())

        tap("backup_choose")
        waitFor(hasTestTag("backup_preview"))
        val later = photo("local", Color.RED)
        tap("backup_restore")
        tap("backup_confirm")
        waitFor(hasText(app.getString(R.string.backup_changed)))
        assertEquals(current, log())
        assertEquals(later.path, app.photos.photos.value.getValue("local").path)
        assertTrue(later.isFile)
    }

    @Test
    fun cancellingDuringExtractionRemovesThePreviewAndKeepsThePhoneFiles() {
        val input = document()
        val current = localChanges()
        val incoming = SampleInventory.changes(today())
        runBlocking { changeLog.replace(incoming) }
        photo("sample-milk", Color.GREEN)
        photo("sample-curry", Color.BLUE)
        runBlocking {
            app.backup.save(input, null)
            changeLog.replace(current)
            app.photos.clean(emptySet())
        }
        val previous = photo("local", Color.RED)
        val bytes = previous.readBytes()
        runBlocking {
            val job = launch {
                app.backup.inspect(input) { count, _ -> if (count == 1) cancel() }
            }
            job.join()
            assertTrue(job.isCancelled)
            assertEquals(0, File(app.filesDir, "backup-work").listFiles()!!.size)
            val next = app.backup.inspect(input)
            assertEquals(incoming, next.backup.log.changes)
            app.backup.discard(next)
        }
        assertEquals(current, log())
        assertArrayEquals(bytes, previous.readBytes())
    }

    @Test
    fun aValidArchiveWithAnIncompleteJpegCannotReplaceTheCurrentData() {
        val changes = localChanges()
        start(changes)
        val saved = photo("local", Color.BLUE)
        val original = saved.readBytes()
        val source = document()
        // Make an internally consistent file. Its index and ZIP checksums match the truncated JPEG.
        val truncated = File.createTempFile("broken", ".jpg", app.cacheDir)
        val zip = File.createTempFile("broken", ".zip", app.cacheDir)
        try {
            truncated.writeBytes(original.copyOf(original.size * 3 / 4))
            val photos = mapOf("local" to ProductPhoto(truncated.path))
            runBlocking { BackupArchive { }.write(zip, 123L, BackupLog.from(changes), photos) }
            checkNotNull(app.contentResolver.openOutputStream(source)).use { out -> zip.inputStream().use { it.copyTo(out) } }
        } finally {
            truncated.delete()
            zip.delete()
        }
        settings()
        TestBackupFiles.open.uri = source
        tap("backup_choose")
        waitFor(hasText(app.getString(R.string.backup_invalid)))
        rule.onNodeWithTag("backup_restore").assertDoesNotExist()
        assertEquals(changes, log())
        assertArrayEquals(original, saved.readBytes())
    }

    @Test
    fun emptyPhoneCanReviewCancelAndRestoreWithoutASafetyCopy() {
        val input = document()
        // The phone that made the backup had its clock one day ahead.
        val tomorrow = System.currentTimeMillis() + 86_400_000L
        val changes = localChanges().map { it.copy(at = tomorrow + it.at) }
        runBlocking {
            changeLog.replace(changes)
            app.backup.save(input, null)
        }
        start(emptyList())
        val origin = runBlocking { app.phoneId.get() }
        settings()
        TestBackupFiles.open.uri = input
        tap("backup_choose")
        waitFor(hasTestTag("backup_preview"))
        rule.onNodeWithTag("backup_safety").assertDoesNotExist()
        tap("backup_restore")
        waitFor(hasText(app.getString(R.string.backup_empty_confirm_title)))
        rule.onNode(hasText(app.getString(R.string.backup_empty_confirm_body))).assertIsDisplayed()
        tap("backup_dismiss")
        assertTrue(log().isEmpty())
        tap("backup_restore")
        tap("backup_confirm")
        waitFor(hasText(app.getString(R.string.backup_restored)))
        assertEquals(changes, log())
        // Cancelling a later picker must not leave this success message on the screen.
        TestBackupFiles.open.uri = null
        tap("backup_choose")
        waitUntilGone(hasTestTag("backup_result"))
        assertEquals(changes, log())

        // An edit belongs to the receiving phone and must replay after the imported records.
        tap("back")
        waitFor(hasTestTag("add_food"))
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("field_name"))
        rule.onNodeWithTag("field_name").performTextInput("Flatbread")
        rule.onNodeWithTag("save").performClick()
        waitUntilGone(hasTestTag("add_food_screen"))
        val edited = log()
        assertEquals(changes, edited.take(changes.size))
        val added = edited.drop(changes.size)
        assertTrue(added.isNotEmpty() && added.all { it.origin == origin && it.at > changes.last().at })
        assertEquals(setOf("Fresh milk", "Flatbread"), inventory().products.map { it.name }.toSet())
    }

    @Test
    fun aChangeOrAReadErrorAfterReviewStopsReplacement() {
        val input = document()
        runBlocking {
            changeLog.replace(SampleInventory.changes(today()))
            app.backup.save(input, null)
        }
        val current = localChanges()
        start(current)
        photo("local", Color.GREEN)
        settings()
        TestBackupFiles.open.uri = input
        tap("backup_choose")
        waitFor(hasTestTag("backup_preview"))
        // Replacing only a photo leaves the change log unchanged.
        val photo = photo("local", Color.BLUE)
        val bytes = photo.readBytes()
        tap("backup_restore")
        tap("backup_confirm")
        waitFor(hasText(app.getString(R.string.backup_changed)))
        assertEquals(current, log())
        assertArrayEquals(bytes, photo.readBytes())

        tap("backup_choose")
        waitFor(hasTestTag("backup_preview"))
        val changed = current.dropLast(1)
        runBlocking { changeLog.replace(changed) }
        tap("backup_restore")
        tap("backup_confirm")
        waitFor(hasText(app.getString(R.string.backup_changed)))
        assertEquals(changed, log())

        tap("backup_choose")
        waitFor(hasTestTag("backup_preview"))
        val file = File(app.filesDir, "changes.jsonl")
        file.appendBytes(byteArrayOf(0xff.toByte()))
        val damaged = file.readBytes()
        tap("backup_restore")
        tap("backup_confirm")
        waitFor(hasTestTag("backup_blocked"))
        assertArrayEquals(damaged, file.readBytes())
        assertArrayEquals(bytes, photo.readBytes())
        rule.onNodeWithTag("backup_choose").assertDoesNotExist()
        rule.onNodeWithTag("backup_restore").assertDoesNotExist()
    }

    @Test
    fun aDamagedPhoneLogBlocksBackupAndRestoreUntilTheRetrySucceeds() {
        val current = localChanges()
        runBlocking { changeLog.replace(current) }
        val file = File(app.filesDir, "changes.jsonl")
        file.appendText("{")
        val damaged = file.readBytes()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor(hasTestTag("load_failed"))
        settings()
        waitFor(hasTestTag("backup_blocked"))
        rule.onNodeWithTag("backup_choose").assertDoesNotExist()
        rule.onNodeWithTag("backup_save").assertDoesNotExist()
        assertArrayEquals(damaged, file.readBytes())
        runBlocking { changeLog.replace(current) }
        rule.onNode(hasText(app.getString(R.string.action_try_again))).performClick()
        waitFor(hasTestTag("backup_choose"))
        assertEquals(current, log())
    }
}
