// Compare log digests, exchange bounded records and commit only after both checks pass.
package com.cvke.fridge.household

import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Change
import com.cvke.fridge.data.InventoryChanged
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class StockSnapshot(val source: List<Change>, val log: HouseholdLog)

internal class InstallFailed : IOException()

private const val PREFIX_STEP = 128

internal class SharedInventory(
    private val read: suspend () -> List<Change>,
    private val install: suspend (List<Change>, HouseholdLog, ShareSession) -> Unit,
) {
    private val validation = Mutex()
    private var cached: StockSnapshot? = null
    private class Agreement(val changes: List<Change>, val summary: LogSummary)

    @Volatile
    private var agreed: Agreement? = null

    @Volatile
    var approved: StockDecision? = null

    @Volatile
    var resolved: List<StockResult> = emptyList()

    fun prefix(log: HouseholdLog): LogSummary {
        val last = agreed ?: return log.summary
        if (last.changes.size > log.changes.size || last.changes != log.changes.subList(0, last.changes.size)) {
            return log.summary
        }
        return last.summary
    }

    fun remember(log: HouseholdLog) {
        agreed = Agreement(log.changes, log.summary)
    }

    suspend fun forget() = validation.withLock {
        cached = null
        agreed = null
        approved = null
        resolved = emptyList()
    }

    suspend fun snapshot(): StockSnapshot {
        val source = read()
        return validation.withLock {
            cached?.takeIf { it.source === source } ?: StockSnapshot(source, HouseholdLog.check(source)).also { cached = it }
        }
    }

    suspend fun current(snapshot: StockSnapshot) = read() === snapshot.source

    suspend fun apply(snapshot: StockSnapshot, result: HouseholdLog, session: ShareSession) {
        session.check()
        if (snapshot.log === result) return
        try {
            install(snapshot.source, result, session)
        } catch (failure: IOException) {
            if (failure is InventoryChanged || failure is SessionEnded) throw failure
            throw InstallFailed()
        }
        validation.withLock { cached = StockSnapshot(result.changes, result) }
    }
}

internal class LogExchange(
    private val input: DataInputStream,
    private val output: DataOutputStream,
    private val client: Boolean,
    private val session: ShareSession,
) {
    suspend fun sync(stock: SharedInventory) {
        val snapshot = agree { stock.snapshot() }
        val local = snapshot.log
        session.check()
        val peer = exchangeSummary(local.summary)
        var proposal: StockDecision? = null
        var conflict: LogConflict? = null
        val result = if (peer.digest == local.summary.digest) {
            requireLog(peer == local.summary)
            local
        } else {
            val common = sharedPrefix(local, peer, stock)
            val received = if (client) {
                send(local, common?.count ?: 0)
                receive(peer, local, common)
            } else {
                val changes = receive(peer, local, common)
                send(local, common?.count ?: 0)
                changes
            }
            try {
                agree {
                    session.check()
                    if (received == null) local else {
                        val other = HouseholdLog.check(received)
                        requireLog(other.summary == peer)
                        try {
                            local.merge(other)
                        } catch (failure: LogConflict) {
                            val review = failure.review ?: throw failure
                            conflict = failure
                            val decision = stock.approved
                            if (decision == null || !decision.review.matches(review)) {
                                stock.approved = null
                                throw failure
                            }
                            proposal = decision
                            decision.result
                        }
                    }
                }
            } catch (failure: LogConflict) {
                throw conflict?.takeIf { it.reason == failure.reason } ?: failure
            }
        }
        session.check()
        if (peer != local.summary) {
            output.writeBoolean(proposal != null)
            output.flush()
            requireLog(readFlag() == (proposal != null))
        }
        val proposed = exchangeSummary(result.summary)
        if (proposed != result.summary) {
            stock.approved = null
            val request = conflict ?: throw LogConflict(Conflict.INVALID)
            throw LogConflict(request.reason, request.review, different = true)
        }
        ready(stock.current(snapshot) && (proposal == null || stock.approved === proposal))
        currentCoroutineContext().ensureActive()
        stock.apply(snapshot, result, session)
        ready(true)
        val decision = proposal
        if (decision != null) {
            stock.resolved = decision.changes
        } else if (local.summary != peer) {
            stock.resolved = emptyList()
        }
        stock.approved = null
        stock.remember(result)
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

    private fun exchangeSummary(log: LogSummary): LogSummary {
        output.writeInt(log.count)
        output.writeInt(log.bytes)
        output.write(log.digest.hexToByteArray())
        output.flush()
        val count = input.readInt()
        val bytes = input.readInt()
        requireLog(count in 0..BackupLog.MAX_CHANGES && bytes in count..BackupLog.MAX_BYTES, Conflict.LIMIT)
        requireLog(count > 0 || bytes == 0)
        return LogSummary(count, bytes, ByteArray(32).also(input::readFully).toHexString())
    }

    private suspend fun sharedPrefix(log: HouseholdLog, peer: LogSummary, stock: SharedInventory): LogSummary? {
        if (peer.count == 0 || log.changes.isEmpty()) return null
        val known = stock.prefix(log)
        val other = exchangeSummary(known)
        requireLog(other.count <= peer.count && other.bytes <= peer.bytes)
        if (other.count == peer.count) requireLog(other == peer)
        if (known == other && known.count > 0) return known
        val shorter = minOf(peer.count, log.changes.size)
        if (log.changes.size > shorter) {
            val matches = HouseholdLog.summarize(log.changes.subList(0, shorter)) == peer
            output.writeBoolean(matches)
            output.flush()
            if (matches) return peer
        } else if (peer.count > shorter && readFlag()) return log.summary
        val candidate = (shorter - 1) / PREFIX_STEP * PREFIX_STEP
        if (candidate == 0) return null
        val prefix = HouseholdLog.summarize(log.changes.subList(0, candidate))
        val received = exchangeSummary(prefix)
        requireLog(received.count == candidate && received.bytes < peer.bytes)
        return prefix.takeIf { it == received }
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

    private suspend fun receive(peer: LogSummary, local: HouseholdLog, common: LogSummary?): List<Change>? {
        if (common == peer) return null
        val changes = ArrayList<Change>(peer.count)
        val start = common?.count ?: 0
        if (start > 0) changes.addAll(local.changes.subList(0, start))
        var remaining = peer.bytes - (common?.bytes ?: 0)
        requireLog(remaining >= 0)
        val buffer = ByteArray(minOf(remaining, BackupLog.MAX_LINE_BYTES))
        for (i in start until peer.count) {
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
