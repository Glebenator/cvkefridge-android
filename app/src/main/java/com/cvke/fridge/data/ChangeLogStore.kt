package com.cvke.fridge.data

import android.util.AtomicFile
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeCodec
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.util.zip.CRC32
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The change log on the phone: one base JSONL file (`changes.jsonl`) written with [AtomicFile], plus a small
 * CRC32-framed append journal (`changes.jsonl.journal`) for O(1) whole-action commits.
 *
 * Each [append] writes all changes of the action inside one length-prefixed, CRC32-checksummed frame in the journal
 * and syncs it to disk. If process death or power loss interrupts a write mid-line, mid-UTF-8 character, or between
 * two changes of one action, the incomplete tail frame fails length/CRC verification on the next read and is ignored
 * (and truncated before the next append), leaving all previously committed actions intact and readable.
 *
 * When the journal grows beyond [COMPACT_THRESHOLD_BYTES], it is atomically folded back into the base file.
 */
class ChangeLogStore(private val baseFile: File, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val file = AtomicFile(baseFile)
    private val backupFile = File(baseFile.path + ".bak")
    private val journalFile = File(baseFile.path + ".journal")
    private val mutex = Mutex()

    /** Cached fingerprint of [baseFile] matching the currently active [journalFile], or null when unknown. */
    private var baseStamp: BaseStamp? = null

    /** Byte offset of the end of the last verified frame in [journalFile], or -1 when not yet verified. */
    private var validJournalOffset = -1L

    /**
     * All changes, in the order of the log. A log that does not exist is empty.
     *
     * @throws IOException when the file cannot be read.
     * @throws IllegalArgumentException when a line in the base log or a committed journal frame is not a change.
     */
    suspend fun read(): List<Change> = mutex.withLock { withContext(io) { readAll() } }

    /** Atomically appends all [changes] of one action to the journal in O(1), compacting periodically. */
    suspend fun append(changes: List<Change>) {
        if (changes.isEmpty()) return
        mutex.withLock {
            withContext(io) {
                // If an older AtomicFile replace left a .bak file, let AtomicFile.openRead() recover it first.
                if (backupFile.exists()) readAll()
                val stamp = currentBaseStamp()
                val frame = ChangeLogJournal.encodeFrame(changes)
                val journalLen = appendFrameToJournal(stamp, frame)
                if (journalLen >= COMPACT_THRESHOLD_BYTES) {
                    val all = readAll()
                    writeBaseAtomically(all)
                }
            }
        }
    }

    /** Replaces the log with the changes. An empty list removes the log. */
    suspend fun replace(changes: List<Change>) = mutex.withLock {
        withContext(io) {
            if (changes.isEmpty()) {
                journalFile.delete()
                validJournalOffset = -1L
                file.delete()
                baseStamp = BaseStamp.EMPTY
            } else {
                writeBaseAtomically(changes)
            }
        }
    }

    private fun readAll(): List<Change> {
        val result = ArrayList<Change>()
        val crc = CRC32()
        var length = 0L
        val stream = try {
            file.openRead()
        } catch (_: FileNotFoundException) {
            null
        }
        if (stream != null) {
            stream.use { raw ->
                val hashing = CrcCountingInputStream(raw, crc)
                BufferedReader(InputStreamReader(hashing, Charsets.UTF_8), BUFFER_SIZE).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isNotBlank()) result.add(ChangeCodec.decode(line))
                    }
                }
                length = hashing.count
            }
        }
        val stamp = BaseStamp(length, crc.value.toInt())
        baseStamp = stamp

        if (journalFile.exists()) {
            val readResult = ChangeLogJournal.readValidFrames(journalFile, stamp.length, stamp.crc32, result)
            validJournalOffset = if (readResult.headerMatched) readResult.validOffset else -1L
        } else {
            validJournalOffset = -1L
        }
        return result
    }

    private fun currentBaseStamp(): BaseStamp {
        baseStamp?.let { return it }
        val stamp = if (!baseFile.exists()) {
            BaseStamp.EMPTY
        } else {
            val crc = CRC32()
            var length = 0L
            val buf = ByteArray(BUFFER_SIZE)
            FileInputStream(baseFile).use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    crc.update(buf, 0, n)
                    length += n
                }
            }
            BaseStamp(length, crc.value.toInt())
        }
        baseStamp = stamp
        return stamp
    }

    private fun appendFrameToJournal(stamp: BaseStamp, frame: ByteArray): Long {
        journalFile.parentFile?.mkdirs()
        if (validJournalOffset < 0L && journalFile.exists()) {
            val scan = ChangeLogJournal.scanValidOffset(journalFile, stamp.length, stamp.crc32)
            validJournalOffset = if (scan.headerMatched) scan.validOffset else -1L
        }

        if (validJournalOffset < 0L || !journalFile.exists()) {
            val header = ChangeLogJournal.encodeHeader(stamp.length, stamp.crc32)
            FileOutputStream(journalFile, false).use { out ->
                out.write(header)
                out.write(frame)
                out.fd.sync()
            }
            validJournalOffset = (header.size + frame.size).toLong()
            return validJournalOffset
        }

        // Truncate any incomplete trailing bytes left by an earlier interrupted write before appending.
        if (journalFile.length() != validJournalOffset) {
            RandomAccessFile(journalFile, "rw").use { raf ->
                raf.setLength(validJournalOffset)
                raf.fd.sync()
            }
        }

        val before = validJournalOffset
        FileOutputStream(journalFile, true).use { out ->
            try {
                out.write(frame)
                out.fd.sync()
                validJournalOffset = before + frame.size
                return validJournalOffset
            } catch (failure: IOException) {
                try {
                    out.channel.truncate(before)
                    out.fd.sync()
                } catch (_: IOException) {
                    // On next read/append, CRC verification ignores and truncates any partial tail.
                }
                validJournalOffset = before
                throw failure
            }
        }
    }

    private fun writeBaseAtomically(changes: List<Change>) {
        val sb = StringBuilder(changes.size * 224)
        for (i in changes.indices) {
            ChangeCodec.encodeTo(changes[i], sb)
            sb.append('\n')
        }
        val bytes = sb.toString().toByteArray(Charsets.UTF_8)
        val crc = CRC32().apply { update(bytes) }.value.toInt()
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (failure: IOException) {
            file.failWrite(stream)
            baseStamp = null
            throw failure
        }
        baseStamp = BaseStamp(bytes.size.toLong(), crc)
        journalFile.delete()
        validJournalOffset = -1L
    }

    private data class BaseStamp(val length: Long, val crc32: Int) {
        companion object {
            val EMPTY = BaseStamp(0L, 0)
        }
    }

    private class CrcCountingInputStream(private val delegate: InputStream, private val crc: CRC32) : InputStream() {
        var count: Long = 0L
            private set

        override fun read(): Int {
            val b = delegate.read()
            if (b >= 0) {
                crc.update(b)
                count++
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = delegate.read(b, off, len)
            if (n > 0) {
                crc.update(b, off, n)
                count += n
            }
            return n
        }

        override fun close() = delegate.close()
    }

    private companion object {
        const val BUFFER_SIZE = 16 * 1024
        const val COMPACT_THRESHOLD_BYTES = 256L * 1024L
    }
}

/**
 * Pure-JVM framing and CRC32 recovery logic for [ChangeLogStore]'s append journal.
 *
 * Layout:
 * - Header (16 bytes): `CVKJ` (4B) + `baseLength` (8B BE) + `baseCrc32` (4B BE)
 * - Frame (12 + L bytes): `CVK1` (4B) + `payloadLength` (4B BE) + `payloadCrc32` (4B BE) + UTF-8 JSONL payload (L bytes)
 */
internal object ChangeLogJournal {
    const val HEADER_SIZE = 16
    const val FRAME_HEADER_SIZE = 12
    private const val HEADER_MAGIC = 0x43564B4A // "CVKJ"
    private const val FRAME_MAGIC = 0x43564B31 // "CVK1"

    data class ScanResult(val headerMatched: Boolean, val validOffset: Long)

    fun encodeHeader(baseLength: Long, baseCrc32: Int): ByteArray {
        val out = ByteArray(HEADER_SIZE)
        putInt(out, 0, HEADER_MAGIC)
        putLong(out, 4, baseLength)
        putInt(out, 12, baseCrc32)
        return out
    }

    fun encodeFrame(changes: List<Change>): ByteArray {
        val sb = StringBuilder(changes.size * 224)
        for (i in changes.indices) {
            ChangeCodec.encodeTo(changes[i], sb)
            sb.append('\n')
        }
        val payload = sb.toString().toByteArray(Charsets.UTF_8)
        val crc = CRC32().apply { update(payload) }.value.toInt()
        val frame = ByteArray(FRAME_HEADER_SIZE + payload.size)
        putInt(frame, 0, FRAME_MAGIC)
        putInt(frame, 4, payload.size)
        putInt(frame, 8, crc)
        System.arraycopy(payload, 0, frame, FRAME_HEADER_SIZE, payload.size)
        return frame
    }

    fun scanValidOffset(journalFile: File, expectedBaseLength: Long, expectedBaseCrc32: Int): ScanResult {
        val bytes = try {
            journalFile.readBytes()
        } catch (_: FileNotFoundException) {
            return ScanResult(headerMatched = false, validOffset = 0L)
        }
        return parseBytes(bytes, expectedBaseLength, expectedBaseCrc32, out = null)
    }

    fun readValidFrames(
        journalFile: File,
        expectedBaseLength: Long,
        expectedBaseCrc32: Int,
        out: MutableList<Change>,
    ): ScanResult {
        val bytes = try {
            journalFile.readBytes()
        } catch (_: FileNotFoundException) {
            return ScanResult(headerMatched = false, validOffset = 0L)
        }
        return parseBytes(bytes, expectedBaseLength, expectedBaseCrc32, out = out)
    }

    private fun parseBytes(
        bytes: ByteArray,
        expectedBaseLength: Long,
        expectedBaseCrc32: Int,
        out: MutableList<Change>?,
    ): ScanResult {
        if (bytes.size < HEADER_SIZE) return ScanResult(headerMatched = false, validOffset = 0L)
        if (getInt(bytes, 0) != HEADER_MAGIC) return ScanResult(headerMatched = false, validOffset = 0L)
        if (getLong(bytes, 4) != expectedBaseLength || getInt(bytes, 12) != expectedBaseCrc32) {
            return ScanResult(headerMatched = false, validOffset = 0L)
        }
        val crc = CRC32()
        var pos = HEADER_SIZE
        while (pos + FRAME_HEADER_SIZE <= bytes.size) {
            if (getInt(bytes, pos) != FRAME_MAGIC) break
            val payloadLen = getInt(bytes, pos + 4)
            if (payloadLen < 0 || payloadLen > bytes.size - pos - FRAME_HEADER_SIZE) break
            val expectedCrc = getInt(bytes, pos + 8)
            val payloadStart = pos + FRAME_HEADER_SIZE
            crc.reset()
            crc.update(bytes, payloadStart, payloadLen)
            if (crc.value.toInt() != expectedCrc) break
            if (out != null && payloadLen > 0) {
                val frameChanges = ArrayList<Change>()
                BufferedReader(InputStreamReader(ByteArrayInputStream(bytes, payloadStart, payloadLen), Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isNotBlank()) frameChanges.add(ChangeCodec.decode(line))
                    }
                }
                out.addAll(frameChanges)
            }
            pos = payloadStart + payloadLen
        }
        return ScanResult(headerMatched = true, validOffset = pos.toLong())
    }

    private fun putInt(b: ByteArray, off: Int, v: Int) {
        b[off] = (v ushr 24).toByte()
        b[off + 1] = (v ushr 16).toByte()
        b[off + 2] = (v ushr 8).toByte()
        b[off + 3] = v.toByte()
    }

    private fun putLong(b: ByteArray, off: Int, v: Long) {
        putInt(b, off, (v ushr 32).toInt())
        putInt(b, off + 4, v.toInt())
    }

    private fun getInt(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun getLong(b: ByteArray, off: Int): Long =
        (getInt(b, off).toLong() shl 32) or (getInt(b, off + 4).toLong() and 0xFFFFFFFFL)
}
