package com.cvke.fridge.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RestoreFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    // Stop without running the exception handler. The new instance must recover from the files alone.
    private class ProcessStopped : Error()

    @Test
    fun aStopAfterEachRenameLeavesOneCompleteInventoryOnRestart() {
        for (stop in 1..4) {
            val root = folder.newFolder()
            var step = 0
            val store = RestoreFiles(root) { from, to ->
                Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE)
                if (++step == stop) throw ProcessStopped()
            }
            val copy = prepare(store)
            assertThrows(ProcessStopped::class.java) { store.install(copy) }

            val restarted = RestoreFiles(root)
            restarted.prepare()
            assertPair(restarted, if (stop < 4) "old" else "new")
            assertFalse(File(root, "restore-pending").exists())
            assertFalse(copy.exists())
        }
    }

    @Test
    fun aFailedMoveKeepsTheLogAndPhotosAndALaterRestoreSucceeds() {
        for (fail in 1..4) {
            val root = folder.newFolder()
            var step = 0
            val store = RestoreFiles(root) { from, to ->
                if (++step == fail) throw IOException()
                Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE)
            }
            val copy = prepare(store)
            assertThrows(IOException::class.java) { store.install(copy) }
            assertPair(store, "old")

            val restarted = RestoreFiles(root)
            restarted.prepare()
            assertPair(restarted, "old")
            restarted.install(newCopy(restarted))
            assertPair(restarted, "new")
        }
    }

    @Test
    fun aSecondFailureDuringRollbackBlocksReadsUntilTheOldPhotosAreBack() {
        for (fail in 5..6) {
            val root = folder.newFolder()
            var step = 0
            val store = RestoreFiles(root) { from, to ->
                step++
                if (step == 4 || step == fail) throw IOException()
                Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE)
            }
            val copy = prepare(store)
            assertThrows(IOException::class.java) { store.install(copy) }
            store.prepare()
            assertPair(store, "old")
            store.install(newCopy(store))
            assertPair(store, "new")
        }
    }

    @Test
    fun aStopDuringTheFirstRestoreDoesNotAddPhotosToAnEmptyPhone() {
        for (stop in 1..4) {
            val root = folder.newFolder()
            var step = 0
            val store = RestoreFiles(root) { from, to ->
                Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE)
                if (++step == stop) throw ProcessStopped()
            }
            assertThrows(ProcessStopped::class.java) { store.install(newCopy(store)) }
            val restarted = RestoreFiles(root)
            restarted.prepare()
            if (stop == 4) {
                assertPair(restarted, "new")
            } else {
                assertFalse(restarted.log.exists())
                assertEquals(0, restarted.photos.listFiles()!!.size)
            }
        }
    }

    @Test
    fun cancellationOrProcessDeathDuringPreviewCannotInstallTheCopy() {
        val store = RestoreFiles(folder.root)
        val preview = prepare(store)
        assertPair(store, "old")
        val restarted = RestoreFiles(folder.root)
        restarted.prepare()
        assertFalse(preview.exists())
        assertPair(restarted, "old")
    }

    private fun prepare(store: RestoreFiles): File {
        store.log.writeText("old")
        store.photos.mkdir()
        File(store.photos, "old.jpg").writeText("old")
        return newCopy(store)
    }

    private fun newCopy(store: RestoreFiles) = store.newFolder().apply {
        File(this, RestoreFiles.LOG).writeText("new")
        val photos = File(this, RestoreFiles.PHOTOS).apply { mkdir() }
        File(photos, "new.jpg").writeText("new")
    }

    private fun assertPair(store: RestoreFiles, value: String) {
        assertEquals(value, store.log.readText())
        val photo = store.photos.listFiles()!!.single()
        assertEquals("$value.jpg", photo.name)
        assertEquals(value, photo.readText())
    }
}
