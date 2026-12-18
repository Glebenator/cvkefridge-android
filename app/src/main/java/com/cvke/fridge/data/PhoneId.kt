// Keep a stable local identifier for changes made on this phone.
package com.cvke.fridge.data

import android.util.AtomicFile
import androidx.core.util.tryWrite
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class PhoneId(file: File, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val file = AtomicFile(file)
    private val mutex = Mutex()
    private var known: String? = null

    suspend fun get(): String = mutex.withLock {
        known ?: withContext(io) { read() ?: make() }.also { known = it }
    }

    private fun read(): String? = try {
        file.readFully().decodeToString().trim().takeIf(::isIdentifier)
    } catch (_: FileNotFoundException) {
        null
    }

    private fun make(): String {
        val id = UUID.randomUUID().toString()
        file.tryWrite { it.write(id.encodeToByteArray()) }
        return id
    }

    private fun isIdentifier(text: String) = text.length in 1..64 && text.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
}
