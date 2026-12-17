package com.cvke.fridge.backup

import android.content.ContentResolver
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.data.ChangeLogStore
import com.cvke.fridge.data.InventoryChanged
import com.cvke.fridge.data.RestoreFiles
import com.cvke.fridge.photo.PhotoFiles
import com.cvke.fridge.photo.PhotoStore
import com.cvke.fridge.photo.ProductPhoto
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class PreparedRestore(
    val backup: CheckedBackup,
    val current: BackupSummary,
    val phoneDigest: String,
    private val photos: Map<String, ProductPhoto>,
) {
    fun checkPhotos(saved: Map<String, ProductPhoto>) {
        // Each change of a photo gives it a new name, even if the product identifier stays the same.
        if (saved != photos) throw InventoryChanged()
    }
}

/** The file picker grants access for one operation. The app keeps no address or storage permission. */
class LocalBackup internal constructor(
    private val files: RestoreFiles,
    private val changeLog: ChangeLogStore,
    private val photoStore: PhotoStore,
    private val resolver: ContentResolver,
    private val photoAuthority: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val operations = Mutex()

    /** A new request waits until a cancelled copy releases its resources. */
    private suspend fun <T> exclusive(block: suspend () -> T): T = operations.withLock {
        withContext(Dispatchers.IO) { block() }
    }

    /** Capture the log and immutable photo paths together. No store lock is held while making the ZIP. */
    internal suspend fun save(uri: Uri, beforeRestore: PreparedRestore?, progress: PhotoProgress = { _, _ -> }) = exclusive {
        checkAddress(uri)
        val folder = files.newFolder()
        try {
            val file = File(folder, "backup")
            val (changes, photos) = changeLog.withSnapshot { log, digest ->
                if (beforeRestore != null && digest != beforeRestore.phoneDigest) throw InventoryChanged()
                photoStore.withPhotos { saved ->
                    beforeRestore?.checkPhotos(saved)
                    log to saved
                }
            }
            // A removed photo makes this save fail. A replacement cannot reuse the old path.
            val buffer = BackupBuffer()
            val log = BackupLog.from(changes)
            BackupArchive(buffer, progress, ::checkPhoto).write(file, now(), log, log.inventory.savedPhotos(photos))
            currentCoroutineContext().ensureActive()
            val descriptor = resolver.openFileDescriptor(uri, "rw") ?: throw IOException("Cannot open the new file")
            val written = descriptor.use {
                // Never truncate an existing backup, including the one in the preview.
                if (it.statSize != 0L) throw IOException("The destination is not an empty file")
                ParcelFileDescriptor.AutoCloseOutputStream(it).use { output ->
                    val copy = file.inputStream().use { input -> buffer.copyChecked(input, output, BackupArchive.MAX_FILE_BYTES) }
                    output.fd.sync()
                    copy
                }
            }
            val saved = resolver.openInputStream(uri)?.use { buffer.copyChecked(it, null, BackupArchive.MAX_FILE_BYTES) }
            if (written != saved) throw IOException("The saved file did not pass the check")
        } finally {
            folder.deleteRecursively()
        }
    }

    /** Read the external file only once. The preview and the restore use the same private copy. */
    internal suspend fun inspect(uri: Uri, progress: PhotoProgress = { _, _ -> }): PreparedRestore {
        var working: File? = null
        try {
            return exclusive {
                checkAddress(uri)
                val folder = files.newFolder().also { working = it }
                val inputFile = File(folder, "source")
                val buffer = BackupBuffer()
                val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open the selected file")
                input.use {
                    inputFile.outputStream().use { out -> buffer.copy(it, out, BackupArchive.MAX_FILE_BYTES) }
                }
                val checked = BackupArchive(buffer, progress, ::checkPhoto).read(inputFile, folder)
                inputFile.delete()
                val (changes, digest, photos) = changeLog.withSnapshot { log, version ->
                    photoStore.withPhotos { photos ->
                        Triple(log, version, photos)
                    }
                }
                val inventory = Inventory.replay(changes)
                val count = inventory.savedPhotos(photos).size
                PreparedRestore(checked, BackupSummary(inventory, count, changes.size), digest, photos)
            }
        } catch (failure: Exception) {
            withContext(NonCancellable + Dispatchers.IO) { working?.deleteRecursively() }
            throw failure
        }
    }

    /** The caller has already built the new UI state and holds the inventory lock. */
    internal suspend fun install(preview: PreparedRestore, progress: PhotoProgress = { _, _ -> }) = exclusive {
        val checked = preview.backup
        checked.verify(progress)
        changeLog.withUnchangedLog(preview.phoneDigest) {
            photoStore.replaceAll(checked.photoNames) { photos ->
                preview.checkPhotos(photos)
                files.install(checked.folder)
            }
        }
    }

    internal suspend fun discard(preview: PreparedRestore) {
        withContext(Dispatchers.IO) { preview.backup.folder.deleteRecursively() }
    }

    private fun Inventory.savedPhotos(photos: Map<String, ProductPhoto>) = photos.filterKeys { product(it) != null }

    private fun checkAddress(uri: Uri) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrEmpty() || uri.authority == photoAuthority) {
            throw IOException("Select a document in the file picker")
        }
    }

    /** Check the size before allocation. Require a complete JPEG that Android can decode. */
    private fun checkPhoto(file: File) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            checkBackup(info.mimeType == "image/jpeg")
            checkBackup(info.size.width in 1..PhotoFiles.MAX_EDGE && info.size.height in 1..PhotoFiles.MAX_EDGE)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            // Decode the complete input at a small size. The file in the backup keeps all its pixels.
            decoder.setTargetSampleSize(8)
        }.recycle()
    }
}
