package com.cvke.fridge.data

import android.util.AtomicFile
import androidx.core.util.tryWrite
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeCodec
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.file.Files
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A failure to read the phone log needs a different recovery action from a bad backup file. */
internal class UnreadableChangeLog : IOException()
internal class InventoryChanged : IOException()

/** Each write replaces the log atomically, with one JSON change per line. */
class ChangeLogStore(
    file: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val prepare: () -> Unit = {},
) {
    private val file = AtomicFile(file)
    private val mutex = Mutex()

    suspend fun read(): List<Change> = locked { readLines() }

    private suspend fun <T> locked(operation: suspend () -> T): T = mutex.withLock {
        withContext(io) {
            prepare()
            operation()
        }
    }

    /** Take the log lock before the photo lock. The review keeps only the digest of the phone log. */
    internal suspend fun <T> withSnapshot(operation: suspend (List<Change>, String) -> T): T = locked {
        val digest = MessageDigest.getInstance("SHA-256")
        val changes = readLines(digest)
        operation(changes, digest.digest().toHexString())
    }

    /** Confirm the exact bytes under the lock, without decoding a second copy of a long log. */
    internal suspend fun withUnchangedLog(expected: String, install: suspend () -> Unit) = locked {
        val digest = MessageDigest.getInstance("SHA-256")
        readFile { input ->
            val bytes = ByteArray(32 * 1024)
            while (true) {
                val size = input.read(bytes)
                if (size == -1) break
                digest.update(bytes, 0, size)
            }
        }
        if (digest.digest().toHexString() != expected) {
            // An unreadable phone log must block further attempts until a read succeeds.
            readLines()
            throw InventoryChanged()
        }
        install()
    }

    suspend fun append(changes: List<Change>) {
        if (changes.isEmpty()) return
        locked { write(readLines() + changes) }
    }

    suspend fun replace(changes: List<Change>) = locked { write(changes) }

    private inline fun <T> readFile(operation: (InputStream) -> T): T = try {
        val input = try {
            file.openRead()
        } catch (failure: FileNotFoundException) {
            val backup = File(file.baseFile.path + ".bak")
            if (!Files.notExists(file.baseFile.toPath()) || !Files.notExists(backup.toPath())) throw failure
            ByteArrayInputStream(ByteArray(0))
        }
        input.use(operation)
    } catch (_: IOException) {
        throw UnreadableChangeLog()
    } catch (_: IllegalArgumentException) {
        throw UnreadableChangeLog()
    }

    private suspend fun readLines(digest: MessageDigest? = null): List<Change> = readFile { input ->
        val stream = if (digest == null) input else DigestInputStream(input, digest)
        val reader = InputStreamReader(stream, Charsets.UTF_8.newDecoder()).buffered()
        val changes = ArrayList<Change>()
        var blank = false
        while (true) {
            currentCoroutineContext().ensureActive()
            val line = reader.readLine() ?: break
            if (line.isBlank()) blank = true else changes.add(ChangeCodec.decode(line))
        }
        if (blank && changes.isEmpty()) throw UnreadableChangeLog()
        changes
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
