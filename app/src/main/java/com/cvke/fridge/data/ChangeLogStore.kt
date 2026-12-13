package com.cvke.fridge.data

import android.util.AtomicFile
import androidx.core.util.tryWrite
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeCodec
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Each write replaces the log atomically, with one JSON change per line. */
class ChangeLogStore(file: File, private val io: CoroutineDispatcher = Dispatchers.IO) {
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

    private fun readLines(): List<Change> {
        val bytes = try {
            file.readFully()
        } catch (_: FileNotFoundException) {
            return emptyList()
        }
        return bytes.decodeToString().lineSequence().filter { it.isNotBlank() }.map(ChangeCodec::decode).toList()
    }

    private fun write(changes: List<Change>) {
        if (changes.isEmpty()) return file.delete()
        file.tryWrite { stream ->
            val writer = stream.bufferedWriter()
            for (change in changes) writer.append(ChangeCodec.encode(change)).append('\n')
            writer.flush()
        }
    }
}
