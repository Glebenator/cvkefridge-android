package com.cvke.fridge.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * The log is the commit point for the two stores. All folders are on the same private file system.
 * A pending folder that still has its new log means that the old log is live. Put the old photos
 * back before either store opens. Otherwise the new log and the new photos are both live.
 *
 * Call these methods on an I/O thread. The caller holds both store locks during [install].
 */
internal class RestoreFiles(
    private val root: File,
    private val move: (File, File) -> Unit = { from, to ->
        Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    },
) {
    val log = File(root, LOG)
    val photos = File(root, PHOTOS)
    private val work = File(root, "backup-work")
    private val pending = File(root, "restore-pending")
    private val nextLog = File(pending, LOG)
    private val nextPhotos = File(pending, PHOTOS)
    private val oldPhotos = File(pending, "previous-photos")
    private var firstUse = true
    private var recoveryRequired = false

    /** Includes reads by the widget and the reminder receiver before the first screen opens. */
    @Synchronized
    fun prepare() {
        if (!firstUse && !recoveryRequired) return
        recover()
        // No preview or export from the previous process can still be in use.
        if (firstUse) work.deleteRecursively()
        firstUse = false
        recoveryRequired = false
    }

    fun newFolder(): File {
        prepare()
        Files.createDirectories(work.toPath())
        return Files.createTempDirectory(work.toPath(), "copy-").toFile()
    }

    @Synchronized
    fun install(folder: File) {
        prepare()
        if (folder.parentFile != work || !File(folder, LOG).isFile || !File(folder, PHOTOS).isDirectory) {
            throw IOException("The checked files are missing")
        }
        // An unresolved backup of AtomicFile can replace the new log on its next read.
        if (!Files.notExists(File(root, "$LOG.bak").toPath()) || !Files.notExists(pending.toPath())) {
            throw IOException("The files are in use")
        }
        Files.createDirectories(photos.toPath())
        move(folder, pending)
        recoveryRequired = true
        try {
            move(photos, oldPhotos)
            move(nextPhotos, photos)
            move(nextLog, log)
        } catch (failure: IOException) {
            // A second I/O error can interrupt the rollback. Retry it before either store can run again.
            prepare()
            throw failure
        }
        // Once the log moved, a cleanup failure must not report a failed restore.
        recoveryRequired = !pending.deleteRecursively()
    }

    private fun recover() {
        if (Files.notExists(pending.toPath())) return
        if (!Files.notExists(nextLog.toPath()) && !Files.notExists(oldPhotos.toPath())) {
            if (!nextLog.isFile || !oldPhotos.isDirectory) throw IOException("Cannot check the pending restore")
            if (!Files.notExists(photos.toPath())) move(photos, nextPhotos)
            move(oldPhotos, photos)
        }
        // Cleanup can wait. A new installation still requires an empty staging area.
        pending.deleteRecursively()
    }

    companion object {
        const val LOG = "changes.jsonl"
        const val PHOTOS = "photos"
    }
}
