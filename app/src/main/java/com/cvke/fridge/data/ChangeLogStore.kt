package com.cvke.fridge.data

import android.util.AtomicFile
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeCodec
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Each write replaces the log atomically, with one JSON change per line. */
class ChangeLogStore(file: File, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val legacy = File(file.path + ".journal")
    private val file = AtomicFile(file)
    private val mutex = Mutex()

    suspend fun read(): List<Change> = mutex.withLock { withContext(io) { readLines() } }

    suspend fun append(changes: List<Change>) {
        if (changes.isEmpty()) return
        mutex.withLock { withContext(io) { write(readLines() + changes) } }
    }

    suspend fun replace(changes: List<Change>) = mutex.withLock {
        withContext(io) { write(changes) }
    }

    private fun readLines(): List<Change> = buildList {
        fun decode(bytes: ByteArray) = bytes.decodeToString().lineSequence()
            .filter { it.isNotBlank() }.mapTo(this, ChangeCodec::decode)

        val base = try {
            file.readFully()
        } catch (_: FileNotFoundException) {
            byteArrayOf()
        }
        decode(base)
        // Older installs can have changes only in the journal. Import complete actions on the next write.
        if (!legacy.exists()) return@buildList
        fun crc(bytes: ByteArray) = CRC32().apply { update(bytes) }.value.toInt()
        val input = ByteBuffer.wrap(legacy.readBytes())
        if (input.remaining() < 16 || input.int != 0x43564B4A) return@buildList // CVKJ
        if (input.long != base.size.toLong() || input.int != crc(base)) return@buildList
        while (input.remaining() >= 12 && input.int == 0x43564B31) { // CVK1
            val size = input.int
            val checksum = input.int
            if (size !in 0..input.remaining()) break
            val bytes = ByteArray(size).also { input.get(it) }
            if (crc(bytes) != checksum) break
            decode(bytes)
        }
    }

    private fun write(changes: List<Change>) {
        if (changes.isEmpty()) {
            legacy.delete()
            file.delete()
            return
        }
        val stream = file.startWrite()
        try {
            val writer = stream.bufferedWriter()
            for (change in changes) writer.append(ChangeCodec.encode(change)).append('\n')
            writer.flush()
            file.finishWrite(stream)
        } catch (failure: IOException) {
            file.failWrite(stream)
            throw failure
        }
        legacy.delete()
    }
}
