// Compare log digests, exchange bounded records and commit only after both checks pass.
package com.cvke.fridge.household

import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Change
import com.cvke.fridge.data.InventoryChanged
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class StockSnapshot(val source: List<Change>, val log: HouseholdLog)

internal class SharedInventory(
    private val read: suspend () -> List<Change>,
    private val install: suspend (List<Change>, HouseholdLog, ShareSession) -> Unit,
) {
    private val validation = Mutex()
    private var cached: StockSnapshot? = null

    suspend fun snapshot(): StockSnapshot = validation.withLock {
        val source = read()
        cached?.takeIf { it.source === source } ?: StockSnapshot(source, HouseholdLog.check(source)).also { cached = it }
    }

    suspend fun current(snapshot: StockSnapshot) = read() === snapshot.source

    suspend fun apply(snapshot: StockSnapshot, result: HouseholdLog, session: ShareSession) {
        session.check()
        if (snapshot.log === result) return
        install(snapshot.source, result, session)
        validation.withLock { cached = StockSnapshot(result.changes, result) }
    }
}

internal class LogExchange(
    private val input: DataInputStream,
    private val output: DataOutputStream,
    private val client: Boolean,
    private val session: ShareSession,
) {
    private data class Summary(val count: Int, val bytes: Int, val digest: String)

    suspend fun sync(stock: SharedInventory) {
        val snapshot = agree { stock.snapshot() }
        val local = snapshot.log
        session.check()
        val peer = exchangeSummary(local)
        val result = if (peer.digest == local.digest) {
            requireLog(peer.count == local.changes.size && peer.bytes == local.bytes)
            local
        } else {
            val common = sharedPrefix(local, peer)
            val received = if (client) {
                send(local, common)
                receive(peer, local, common)
            } else {
                val changes = receive(peer, local, common)
                send(local, common)
                changes
            }
            agree {
                session.check()
                if (received == null) local else {
                    val other = HouseholdLog.check(received)
                    requireLog(other.digest == peer.digest && other.bytes == peer.bytes)
                    local.merge(other)
                }
            }
        }
        session.check()
        val proposed = exchangeSummary(result)
        requireLog(proposed == Summary(result.changes.size, result.bytes, result.digest))
        ready(stock.current(snapshot))
        currentCoroutineContext().ensureActive()
        stock.apply(snapshot, result, session)
        ready(true)
    }

    private suspend fun <T : Any> agree(check: suspend () -> T): T {
        val result = try {
            check()
        } catch (conflict: LogConflict) {
            output.writeInt(conflict.reason.ordinal + 1)
            output.flush()
            input.readInt()
            throw conflict
        }
        output.writeInt(0)
        output.flush()
        val error = input.readInt()
        if (error != 0) throw LogConflict(Conflict.entries.getOrNull(error - 1) ?: Conflict.INVALID)
        return result
    }

    private fun ready(current: Boolean) {
        session.check()
        output.writeBoolean(current)
        output.flush()
        if (!readFlag() || !current) throw InventoryChanged()
    }

    private fun readFlag() = when (input.readUnsignedByte()) {
        0 -> false
        1 -> true
        else -> throw IncompatiblePhone()
    }

    private fun exchangeSummary(log: HouseholdLog): Summary {
        output.writeInt(log.changes.size)
        output.writeInt(log.bytes)
        output.write(log.digest.hexToByteArray())
        output.flush()
        val count = input.readInt()
        val bytes = input.readInt()
        requireLog(count in 0..BackupLog.MAX_CHANGES && bytes in count..BackupLog.MAX_BYTES, Conflict.LIMIT)
        requireLog(count > 0 || bytes == 0)
        return Summary(count, bytes, ByteArray(32).also(input::readFully).toHexString())
    }

    private suspend fun sharedPrefix(log: HouseholdLog, peer: Summary): Int {
        if (peer.count == log.changes.size || peer.count == 0 || log.changes.isEmpty()) return 0
        if (peer.count > log.changes.size) return if (readFlag()) log.changes.size else 0
        val hash = MessageDigest.getInstance("SHA-256")
        var size = 0
        for (i in 0 until peer.count) {
            currentCoroutineContext().ensureActive()
            val bytes = HouseholdLog.encode(log.changes[i])
            size += bytes.size + 1
            hash.update(bytes)
            hash.update(10)
        }
        val matches = peer.bytes == size && hash.digest().toHexString() == peer.digest
        output.writeBoolean(matches)
        output.flush()
        return if (matches) peer.count else 0
    }

    private suspend fun send(log: HouseholdLog, start: Int) {
        session.check()
        for (i in start until log.changes.size) {
            currentCoroutineContext().ensureActive()
            val line = HouseholdLog.encode(log.changes[i])
            session.checkRunning()
            output.writeInt(line.size)
            output.write(line)
        }
        output.flush()
    }

    private suspend fun receive(peer: Summary, local: HouseholdLog, common: Int): List<Change>? {
        if (common > 0 && common == peer.count) return null
        val changes = ArrayList<Change>(peer.count)
        var remaining = peer.bytes
        if (common > 0) {
            changes.addAll(local.changes)
            remaining -= local.bytes
        }
        requireLog(remaining >= 0)
        val buffer = ByteArray(minOf(remaining, BackupLog.MAX_LINE_BYTES))
        for (i in common until peer.count) {
            currentCoroutineContext().ensureActive()
            session.checkRunning()
            val size = input.readInt()
            requireLog(size in 1..buffer.size && size < remaining, Conflict.LIMIT)
            remaining -= size + 1
            input.readFully(buffer, 0, size)
            val change = decodeRecord(buffer, size)
            val previous = changes.lastOrNull()
            requireLog(previous == null || HouseholdLog.order.compare(previous, change) < 0)
            changes += change
        }
        requireLog(remaining == 0)
        return changes
    }
}

internal fun decodeRecord(buffer: ByteArray, size: Int): Change {
    requireLog(size in 1..minOf(BackupLog.MAX_LINE_BYTES, buffer.size), Conflict.LIMIT)
    var quoted = false
    var escaped = false
    var fields = 0
    var depth = 0
    for (i in 0 until size) {
        val c = buffer[i].toInt().toChar()
        when {
            escaped -> escaped = false
            quoted && c == '\\' -> escaped = true
            c == '"' -> quoted = !quoted
            quoted -> Unit
            c == '{' -> requireLog(++depth <= 3)
            c == '}' -> requireLog(--depth >= 0)
            c == ':' -> requireLog(++fields <= 24)
            c == '[' || c == ']' -> throw LogConflict(Conflict.INVALID)
        }
    }
    requireLog(!quoted && depth == 0)
    return try {
        BackupLog.decodeLine(buffer, 0, size)
    } catch (_: IllegalArgumentException) {
        throw LogConflict(Conflict.INVALID)
    } catch (_: IOException) {
        throw LogConflict(Conflict.INVALID)
    }
}
