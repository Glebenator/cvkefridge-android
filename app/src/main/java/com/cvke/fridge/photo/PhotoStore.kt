// Save and retrieve product photos in private app storage.
package com.cvke.fridge.photo

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class PhotoStore(
    private val directory: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val newToken: () -> String = { UUID.randomUUID().toString() },
    private val preparedDirectory: File = File(directory.parentFile, directory.name + "-prepared"),
    private val now: () -> Long = System::currentTimeMillis,
    private val prepareFiles: () -> Unit = {},
) {
    private val mutex = Mutex()
    private var read = false
    private val _photos = MutableStateFlow<Map<String, ProductPhoto>>(emptyMap())

    val photos: StateFlow<Map<String, ProductPhoto>> = _photos.asStateFlow()

    suspend fun read() = mutex.withLock { readOnce() }

    internal suspend fun <T> withPhotos(operation: suspend (Map<String, ProductPhoto>) -> T): T = mutex.withLock {
        readOnce()
        withContext(io) { operation(_photos.value) }
    }

    internal suspend fun replaceAll(names: Map<String, String>, install: suspend (Map<String, ProductPhoto>) -> Unit) =
        withPhotos { current ->
            val next = names.mapValues { ProductPhoto(File(directory, it.value).path) }
            install(current)
            _photos.value = next
        }

    suspend fun save(productId: String, encode: (OutputStream) -> Unit): ProductPhoto = mutex.withLock {
        readOnce()
        val photo = withContext(io) {
            directory.mkdirs()
            val name = PhotoFiles.name(productId, newToken())
            val target = File(directory, name)
            val temporary = File(directory, name + PhotoFiles.TEMPORARY)
            try {
                temporary.writePhoto(encode, sync = true)
                if (!temporary.renameTo(target)) throw IOException("The photo could not get its name")
            } finally {
                temporary.delete()
            }
            _photos.value[productId]?.let { File(it.path).delete() }
            ProductPhoto(target.path)
        }
        _photos.value += productId to photo
        photo
    }

    suspend fun remove(productId: String): RemovedPhoto? = mutex.withLock {
        readOnce()
        val photo = _photos.value[productId] ?: return@withLock null
        val removed = withContext(io) {
            val removed = File(photo.path + PhotoFiles.REMOVED)
            if (!File(photo.path).renameTo(removed)) throw IOException("The photo could not be removed")
            removed
        }
        _photos.value -= productId
        RemovedPhoto(productId, removed.path)
    }

    suspend fun restore(removed: RemovedPhoto): Boolean = mutex.withLock {
        readOnce()
        if (removed.productId in _photos.value) return@withLock false
        val target = File(removed.path.removeSuffix(PhotoFiles.REMOVED))
        val back = withContext(io) { File(removed.path).renameTo(target) }
        if (back) _photos.value += removed.productId to ProductPhoto(target.path)
        back
    }

    suspend fun clean(productIds: Set<String>) = mutex.withLock {
        readOnce()
        val kept = _photos.value.filterKeys { it in productIds }
        withContext(io) {
            val names = directory.list()?.toList().orEmpty()
            val current = kept.mapValues { File(it.value.path).name }
            PhotoFiles.unwanted(names, current, productIds).forEach { File(directory, it).delete() }
        }
        _photos.value = kept
    }

    suspend fun prepare(encode: (OutputStream) -> Unit): PreparedPhoto = withContext(io) {
        preparedDirectory.mkdirs()
        val target = File(preparedDirectory, newToken() + PhotoFiles.EXTENSION)
        try {
            target.writePhoto(encode, sync = false)
        } catch (failure: Exception) {
            target.delete()
            throw failure
        }
        PreparedPhoto(target.path)
    }

    suspend fun adopt(productId: String, prepared: PreparedPhoto): ProductPhoto {
        val file = prepared.file(preparedDirectory) ?: throw IOException("Not a prepared photo")
        val photo = save(productId) { out -> file.inputStream().use { it.copyTo(out) } }
        discard(prepared)
        return photo
    }

    suspend fun discard(prepared: PreparedPhoto) {
        withContext(io) { prepared.file(preparedDirectory)?.delete() }
    }

    suspend fun cleanPrepared() = withContext(io) {
        preparedDirectory.deleteOlderThan(now() - PHOTO_MAX_AGE_MILLIS)
    }

    private fun File.writePhoto(encode: (OutputStream) -> Unit, sync: Boolean) {
        outputStream().use { stream ->
            val buffered = stream.buffered()
            encode(buffered)
            buffered.flush()
            if (sync) stream.fd.sync()
        }
    }

    private fun PreparedPhoto.file(folder: File): File? = File(path).takeIf { it.parentFile?.canonicalPath == folder.canonicalPath }

    private suspend fun readOnce() = withContext(io) {
        prepareFiles()
        if (read) return@withContext
        val entries = directory.listFiles()
        if (entries == null && !Files.notExists(directory.toPath())) throw IOException("Cannot read the photo folder")
        val files = entries?.map { PhotoFile(it.name, it.lastModified()) }.orEmpty()
        _photos.value = PhotoFiles.current(files).mapValues { ProductPhoto(File(directory, it.value).path) }
        read = true
    }
}

internal const val PHOTO_MAX_AGE_MILLIS = 24L * 60 * 60 * 1000

internal fun File.deleteOlderThan(limit: Long) = listFiles()?.forEach { if (it.lastModified() < limit) it.delete() }
