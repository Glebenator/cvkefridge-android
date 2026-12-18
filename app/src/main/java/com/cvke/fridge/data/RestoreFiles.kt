// Replace the local change log and photos together during a restore.
package com.cvke.fridge.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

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

    @Synchronized
    fun prepare() {
        if (!firstUse && !recoveryRequired) return
        recover()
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
            prepare()
            throw failure
        }
        recoveryRequired = !pending.deleteRecursively()
    }

    private fun recover() {
        if (Files.notExists(pending.toPath())) return
        if (!Files.notExists(nextLog.toPath()) && !Files.notExists(oldPhotos.toPath())) {
            if (!nextLog.isFile || !oldPhotos.isDirectory) throw IOException("Cannot check the pending restore")
            if (!Files.notExists(photos.toPath())) move(photos, nextPhotos)
            move(oldPhotos, photos)
        }
        pending.deleteRecursively()
    }

    companion object {
        const val LOG = "changes.jsonl"
        const val PHOTOS = "photos"
    }
}
