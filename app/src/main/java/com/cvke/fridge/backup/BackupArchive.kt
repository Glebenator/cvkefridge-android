package com.cvke.fridge.backup

import com.cvke.fridge.core.ChangeCodec
import com.cvke.fridge.data.RestoreFiles
import com.cvke.fridge.photo.PhotoFiles
import com.cvke.fridge.photo.ProductPhoto
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal typealias PhotoProgress = (completed: Int, total: Int) -> Unit

/** The checked copy stays in private storage until the person cancels or confirms. */
internal class CheckedBackup(
    val createdAt: Long,
    val log: BackupLog,
    val folder: File,
    val photoNames: Map<String, String>,
    private val contents: Map<File, CopyResult>,
) {
    val summary = BackupSummary(log.inventory, photoNames.size, log.changes.size)

    /** Check the private files again after the person finishes the review, before moving any live file. */
    suspend fun verify(progress: PhotoProgress = { _, _ -> }) {
        checkBackup(File(folder, RestoreFiles.PHOTOS).list()?.size == photoNames.size)
        val buffer = BackupBuffer()
        var photos = 0
        for ((file, expected) in contents) {
            FileChannel.open(file.toPath(), READ, WRITE).use { channel ->
                val actual = buffer.copyChecked(Channels.newInputStream(channel), null, expected.size)
                checkBackup(actual == expected)
                // Only a confirmed restore needs durable files. A cancelled preview can be discarded.
                channel.force(true)
            }
            if (file.name != RestoreFiles.LOG) progress(++photos, photoNames.size)
        }
    }
}

/**
 * The Android backup contains only the change log, one JPEG per product that has a photo, and an index.
 * The digests detect damage. A person with the file can read it and can also make a different valid file.
 */
internal class BackupArchive(
    private val buffer: BackupBuffer = BackupBuffer(),
    private val progress: PhotoProgress = { _, _ -> },
    private val checkPhoto: (File) -> Unit,
) {
    @Serializable
    private data class Index(
        val format: String,
        val version: Int,
        val createdAt: Long,
        val changes: Int,
        val log: String,
        val photos: Map<String, String>,
    )

    suspend fun write(file: File, createdAt: Long, log: BackupLog, photos: Map<String, ProductPhoto>) {
        checkSize(photos.size <= MAX_PHOTOS)
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            val digest = MessageDigest.getInstance("SHA-256")
            zip.putNextEntry(ZipEntry(RestoreFiles.LOG))
            var bytes = 0L
            for (change in log.changes) {
                currentCoroutineContext().ensureActive()
                val line = (ChangeCodec.encode(change) + "\n").encodeToByteArray(throwOnInvalidSequence = true)
                bytes += line.size
                checkSize(line.size <= BackupLog.MAX_LINE_BYTES + 1 && bytes <= BackupLog.MAX_BYTES)
                zip.write(line)
                digest.update(line)
            }
            zip.closeEntry()
            val hashes = linkedMapOf<String, String>()
            // Android has already compressed the JPEGs. Store their bytes without another compression pass.
            zip.setLevel(Deflater.NO_COMPRESSION)
            for ((id, photo) in photos.toSortedMap()) {
                checkBackup(log.inventory.product(id) != null)
                val source = File(photo.path)
                checkSize(source.length() <= MAX_PHOTO_BYTES)
                checkPhoto(source)
                zip.putNextEntry(ZipEntry(photoEntry(id)))
                val result = source.inputStream().use { buffer.copyChecked(it, zip, MAX_PHOTO_BYTES) }
                zip.closeEntry()
                bytes += result.size
                checkSize(bytes <= MAX_CONTENT_BYTES)
                hashes[id] = result.sha256
                progress(hashes.size, photos.size)
            }
            val index = Index(FORMAT, VERSION, createdAt, log.changes.size, digest.hex(), hashes)
            val data = Json.encodeToString(index).encodeToByteArray()
            checkSize(data.size <= MAX_INDEX_BYTES)
            zip.setLevel(Deflater.DEFAULT_COMPRESSION)
            zip.putNextEntry(ZipEntry(INDEX))
            zip.write(data)
            zip.closeEntry()
        }
        checkSize(file.length() <= MAX_FILE_BYTES)
    }

    /** Never use a name from the ZIP as an output path. Each restored photo gets a new local name. */
    suspend fun read(file: File, folder: File): CheckedBackup {
        checkDirectory(file)
        ZipFile(file).use { zip ->
            val text = ByteArrayOutputStream().also { zip.readEntry(INDEX, it, MAX_INDEX_BYTES) }
                .toByteArray().decodeToString(throwOnInvalidSequence = true)
            val index = Json.decodeFromString<Index>(text)
            checkBackup(index.format == FORMAT)
            if (index.version != VERSION) throw UnsupportedBackup()
            checkBackup(index.createdAt in 0..253402300799999L && Json.encodeToString(index) == text)
            checkSize(index.photos.size <= MAX_PHOTOS && index.changes <= BackupLog.MAX_CHANGES)
            checkBackup(zip.size() == index.photos.size + 2)
            val logFile = File(folder, RestoreFiles.LOG)
            val result = zip.extract(RestoreFiles.LOG, logFile, BackupLog.MAX_BYTES.toLong())
            checkBackup(result.sha256 == index.log)
            val contents = mutableMapOf(logFile to result)
            val log = BackupLog.read(logFile)
            checkBackup(log.changes.size == index.changes)

            val photoFolder = File(folder, RestoreFiles.PHOTOS)
            if (!photoFolder.mkdir()) throw IOException("Cannot prepare the photo folder")
            var total = result.size
            val names = mutableMapOf<String, String>()
            for ((id, hash) in index.photos) {
                checkBackup(log.inventory.product(id) != null)
                val name = PhotoFiles.name(id, UUID.randomUUID().toString())
                val target = File(photoFolder, name)
                val entry = zip.extract(photoEntry(id), target, minOf(MAX_PHOTO_BYTES, MAX_CONTENT_BYTES - total))
                checkBackup(entry.sha256 == hash)
                total += entry.size
                checkPhoto(target)
                names[id] = name
                contents[target] = entry
                progress(names.size, index.photos.size)
            }
            return CheckedBackup(index.createdAt, log, folder, names, contents)
        }
    }

    private suspend fun ZipFile.extract(name: String, target: File, limit: Long): CopyResult =
        target.outputStream().use { out -> readEntry(name, out, limit) }

    private suspend fun ZipFile.readEntry(name: String, out: OutputStream, limit: Long): CopyResult {
        val entry = getEntry(name) ?: throw InvalidBackup()
        checkBackup(entry.name == name && !entry.isDirectory && entry.size >= 0)
        checkSize(entry.size <= limit)
        val result = getInputStream(entry).use { buffer.copyChecked(it, out, entry.size, entry.crc) }
        checkBackup(result.size == entry.size)
        return result
    }

    /** Bound the ZIP directory before ZipFile allocates memory. Version 1 has no ZIP comment or ZIP64 records. */
    private fun checkDirectory(file: File) {
        val length = file.length()
        checkSize(length <= MAX_FILE_BYTES)
        checkBackup(length >= END_SIZE)
        RandomAccessFile(file, "r").use { input ->
            checkBackup(input.readInt() == 0x504b0304)
            input.seek(length - END_SIZE)
            val end = ByteBuffer.allocate(END_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            input.readFully(end.array())
            checkBackup(end.int == 0x06054b50 && end.int == 0)
            val entries = end.short.toInt() and 0xffff
            checkBackup(entries == (end.short.toInt() and 0xffff))
            val size = end.int
            val offset = end.int
            checkSize(entries <= MAX_PHOTOS + 2 && size in 0..MAX_DIRECTORY_BYTES)
            checkBackup(offset > 0 && offset.toLong() + size + END_SIZE == length && end.short.toInt() == 0)
        }
    }

    companion object {
        const val MAX_FILE_BYTES = 520L * 1024 * 1024
        private const val MAX_CONTENT_BYTES = 512L * 1024 * 1024
        private const val MAX_PHOTO_BYTES = 4L * 1024 * 1024
        private const val MAX_PHOTOS = 4_096
        private const val MAX_INDEX_BYTES = 1024L * 1024
        private const val MAX_DIRECTORY_BYTES = 2 * 1024 * 1024
        private const val END_SIZE = 22
        private const val INDEX = "backup.json"
        private const val FORMAT = "com.cvke.fridge.android"
        private const val VERSION = 1

        private fun photoEntry(id: String) = "photos/$id.jpg"
    }
}

internal data class CopyResult(val size: Long, val sha256: String)

/** Reuse one buffer for an operation. Check actual lengths even if a provider reports a different size. */
internal class BackupBuffer {
    private val bytes = ByteArray(32 * 1024)

    suspend fun copyChecked(input: InputStream, output: OutputStream?, limit: Long, expectedCrc: Long? = null): CopyResult {
        val digest = MessageDigest.getInstance("SHA-256")
        val crc = expectedCrc?.let { CRC32() }
        val size = copy(input, output, limit) { count ->
            digest.update(bytes, 0, count)
            crc?.update(bytes, 0, count)
        }
        checkBackup(crc?.value == expectedCrc)
        return CopyResult(size, digest.hex())
    }

    suspend fun copy(input: InputStream, output: OutputStream?, limit: Long, update: (Int) -> Unit = {}): Long {
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(bytes)
            if (count == -1) return total
            checkBackup(count > 0)
            total += count
            checkSize(total <= limit)
            update(count)
            output?.write(bytes, 0, count)
        }
    }
}

private fun MessageDigest.hex(): String = digest().toHexString()
