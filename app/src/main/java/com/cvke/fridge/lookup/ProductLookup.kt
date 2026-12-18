// Look for product information on the phone before a network request.
package com.cvke.fridge.lookup

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class ProductLookup(
    private val client: OpenFoodFactsClient,
    private val cache: ProductLookupCache,
    private val language: () -> String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    private val sent = ArrayDeque<Long>()

    private var pausedUntil: Long? = null

    suspend fun find(barcode: String, again: Boolean = false): LookupResult {
        cache.get(barcode)?.let { return LookupResult.Found(it) }
        mutex.withLock {
            val time = now()
            val pauseEnd = pausedUntil
            if (!again && pauseEnd != null) {
                if (time in (pauseEnd - PAUSE_MILLIS) until pauseEnd) return LookupResult.Paused
                pausedUntil = null
            }
            while (sent.isNotEmpty() && time - sent.first() >= WINDOW_MILLIS) sent.removeFirst()
            if (sent.size >= MAX_REQUESTS) return LookupResult.Failed(LookupFailure.BUSY)
            sent.addLast(time)
        }
        val result = client.lookUp(barcode, language())
        notePause(result)
        if (result is LookupResult.Found) cache.put(barcode, result.product)
        return result
    }

    private suspend fun notePause(result: LookupResult) = mutex.withLock {
        when {
            result !is LookupResult.Failed -> pausedUntil = null
            result.failure != LookupFailure.NO_CONNECTION -> pausedUntil = now() + PAUSE_MILLIS
        }
    }

    companion object {
        const val MAX_REQUESTS = 30
        const val WINDOW_MILLIS = 60_000L

        const val PAUSE_MILLIS = 5 * 60_000L
    }
}

class ProductLookupCache(
    private val file: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val maxSize: Int = MAX_SIZE,
) {
    private val mutex = Mutex()

    private var entries: LinkedHashMap<String, CachedProduct>? = null

    suspend fun get(barcode: String): LookedUpProduct? = mutex.withLock { load()[barcode]?.product() }

    suspend fun put(barcode: String, product: LookedUpProduct) = mutex.withLock {
        val all = load()
        all.remove(barcode)
        all[barcode] = CachedProduct(
            barcode, product.name, product.brands, product.quantity, product.categories, now(), product.storageText,
        )
        while (all.size > maxSize) all.remove(all.keys.first())
        withContext(io) { write(all.values.toList()) }
    }

    private suspend fun load(): LinkedHashMap<String, CachedProduct> = entries ?: withContext(io) { read() }.also { entries = it }

    private fun read(): LinkedHashMap<String, CachedProduct> {
        val products = try {
            if (file.exists()) json.decodeFromString(CacheFile.serializer(), file.readText()).products else emptyList()
        } catch (_: IOException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
        return products.associateByTo(LinkedHashMap<String, CachedProduct>()) { it.barcode }
    }

    private fun write(products: List<CachedProduct>) {
        val temporary = File(file.parentFile, file.name + ".new")
        try {
            temporary.writeText(json.encodeToString(CacheFile.serializer(), CacheFile(products)))
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: IOException) {
            temporary.delete()
        }
    }

    @Serializable
    private class CacheFile(val products: List<CachedProduct>)

    @Serializable
    private class CachedProduct(
        val barcode: String,
        val name: String,
        val brands: String? = null,
        val quantity: String? = null,
        val categories: List<String> = emptyList(),
        val savedAt: Long,
        val storageText: String? = null,
    ) {
        fun product() = LookedUpProduct(name, brands, quantity, categories, storageText)
    }

    private companion object {
        const val MAX_SIZE = 1000
        val json = Json { ignoreUnknownKeys = true }
    }
}
