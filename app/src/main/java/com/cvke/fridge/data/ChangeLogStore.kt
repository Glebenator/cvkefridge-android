package com.cvke.fridge.data

import android.util.AtomicFile
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeCodec
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The change log on the phone: one file with one change on each line, as JSON from [ChangeCodec].
 *
 * The inventory is the replay of this log. Each write makes a new file and then replaces the old file, so a write that
 * stops in the middle leaves the old log.
 */
class ChangeLogStore(file: File, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val file = AtomicFile(file)
    private val mutex = Mutex()

    // SHA-256 of the last validated log bytes so append can skip decoding when the file has not changed.
    private var lastValidHash: ByteArray? = null

    /**
     * All changes, in the order of the file. A log that does not exist is empty.
     *
     * @throws IOException when the file cannot be read.
     * @throws IllegalArgumentException when a line is not a change.
     */
    suspend fun read(): List<Change> = mutex.withLock {
        withContext(io) {
            val bytes = readBytes()
            val lines = decodeLines(bytes)
            lastValidHash = sha256(bytes)
            lines
        }
    }

    /** Adds the changes to the end of the log. */
    suspend fun append(changes: List<Change>) {
        if (changes.isEmpty()) return
        mutex.withLock {
            withContext(io) {
                val existing = readBytes()
                val existingHash = sha256(existing)
                // Validate the existing log when it was not read before or changed on disk.
                val validated = lastValidHash != null && existingHash.contentEquals(lastValidHash)
                val added = encodeLines(changes)
                val next = if (validated) {
                    concatLines(existing, added)
                } else {
                    encodeLines(decodeLines(existing) + changes)
                }
                writeBytes(next)
                lastValidHash = sha256(next)
            }
        }
    }

    /** Replaces the log with the changes. An empty list removes the log. */
    suspend fun replace(changes: List<Change>) = mutex.withLock {
        withContext(io) {
            if (changes.isEmpty()) {
                file.delete()
                lastValidHash = sha256(ByteArray(0))
            } else {
                val bytes = encodeLines(changes)
                writeBytes(bytes)
                lastValidHash = sha256(bytes)
            }
        }
    }

    private fun readBytes(): ByteArray = try {
        file.readFully()
    } catch (_: FileNotFoundException) {
        ByteArray(0)
    }

    private fun decodeLines(bytes: ByteArray): List<Change> {
        if (bytes.isEmpty()) return emptyList()
        return bytes.decodeToString().lineSequence().filter { it.isNotBlank() }.map(ChangeCodec::decode).toList()
    }

    private fun writeBytes(bytes: ByteArray) {
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (failure: IOException) {
            file.failWrite(stream)
            throw failure
        }
    }

    private fun concatLines(existing: ByteArray, added: ByteArray): ByteArray {
        if (existing.isEmpty()) return added
        val needsNewline = existing.last() != '\n'.code.toByte()
        val combined = ByteArray(existing.size + (if (needsNewline) 1 else 0) + added.size)
        existing.copyInto(combined)
        var offset = existing.size
        if (needsNewline) combined[offset++] = '\n'.code.toByte()
        added.copyInto(combined, destinationOffset = offset)
        return combined
    }

    private fun encodeLines(changes: List<Change>): ByteArray =
        changes.joinToString(separator = "") { ChangeCodec.encode(it) + "\n" }.encodeToByteArray()

    private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
}
