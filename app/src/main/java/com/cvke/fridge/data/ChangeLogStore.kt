// Read and save the change log in private app storage.
package com.cvke.fridge.data

import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeCodec
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class UnreadableChangeLog : IOException()
internal class InventoryChanged : IOException()

class ChangeLogStore(
    private val file: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val prepare: () -> Unit = {},
) {
    private val backup = File(file.path + ".bak")
    private val temporary = File(file.path + ".new")
    private val mutex = Mutex()

    suspend fun read(): List<Change> = locked { readLines() }

    private suspend fun <T> locked(operation: suspend () -> T): T = mutex.withLock {
        withContext(io) {
            prepare()
            if (!Files.notExists(backup.toPath())) {
                if (!backup.isFile) throw UnreadableChangeLog()
                try {
                    Files.move(backup.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                } catch (_: IOException) {
                    throw UnreadableChangeLog()
                }
            }
            if (temporary.isFile) temporary.delete()
            operation()
        }
    }

    internal suspend fun <T> withSnapshot(operation: suspend (List<Change>, String) -> T): T = locked {
        val digest = MessageDigest.getInstance("SHA-256")
        val changes = readLines(digest)
        operation(changes, digest.digest().toHexString())
    }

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
            readLines()
            throw InventoryChanged()
        }
        install()
    }

    suspend fun appendIfUnchanged(expected: List<Change>, changes: List<Change>): Boolean = locked {
        if (readLines() != expected) return@locked false
        if (changes.isNotEmpty()) write(expected + changes)
        true
    }

    suspend fun replace(changes: List<Change>) = locked { write(changes) }

    internal suspend fun installMerge(
        expected: List<Change>,
        changes: List<Change>,
        commit: (() -> Unit) -> Unit,
    ) = locked {
        if (readLines() != expected) throw InventoryChanged()
        require(changes.size > expected.size)
        write(changes, commit)
    }

    private inline fun <T> readFile(operation: (InputStream) -> T): T = try {
        val input = try {
            file.inputStream()
        } catch (failure: FileNotFoundException) {
            if (!Files.notExists(file.toPath()) || !Files.notExists(backup.toPath())) throw failure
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

    private fun write(changes: List<Change>, commit: (() -> Unit) -> Unit = { it() }) {
        if (changes.isEmpty()) {
            Files.deleteIfExists(temporary.toPath())
            Files.deleteIfExists(file.toPath())
            return
        }
        file.parentFile?.let { if (!it.isDirectory) Files.createDirectories(it.toPath()) }
        try {
            temporary.outputStream().use { stream ->
                val writer = stream.bufferedWriter()
                for (change in changes) writer.append(ChangeCodec.encode(change)).append('\n')
                writer.flush()
                stream.fd.sync()
            }
            commit { Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING) }
        } catch (failure: IOException) {
            temporary.delete()
            throw failure
        }
    }
}
