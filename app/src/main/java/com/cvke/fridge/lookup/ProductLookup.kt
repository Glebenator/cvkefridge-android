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

/**
 * The product lookup: first the cache on the phone, then Open Food Facts. A found product goes into the cache. A
 * product that is not found and a failed lookup do not, so the next scan asks Open Food Facts again.
 *
 * The app never sends a lookup again by itself. Only the person can do that. As a second protection for the server,
 * the app sends not more than [MAX_REQUESTS] requests in [WINDOW_MILLIS]. A person who scans does not get to this
 * number. Open Food Facts permits more.
 *
 * The lookup pause (ADR 0018): when Open Food Facts does not answer in time, gives an error, or refuses the request,
 * the app sends no request for the next [PAUSE_MILLIS]. A lookup in this time gives [LookupResult.Paused] at once, so
 * the person does not wait for the timeout again for each barcode. The cache still answers. A failure of the
 * connection of the phone starts no pause, because it shows nothing about the server, and it fails quickly. An answer
 * of the server ends the pause. The pause is in memory only, so it also ends when the app stops.
 *
 * @param language The language code of the device, for example "en".
 * @param now The instant of now, in milliseconds.
 */
class ProductLookup(
    private val client: OpenFoodFactsClient,
    private val cache: ProductLookupCache,
    private val language: () -> String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    /** The instants of the requests in the last [WINDOW_MILLIS], oldest first. */
    private val sent = ArrayDeque<Long>()

    /** The instant at which the lookup pause ends, or null when no pause is on. */
    private var pausedUntil: Long? = null

    /**
     * Looks up the product of the [barcode], in the form of [Barcodes].
     *
     * @param again True when the person asks for the same lookup again ("Try again"). The lookup then sends a
     *   request also when the lookup pause is on.
     */
    suspend fun find(barcode: String, again: Boolean = false): LookupResult {
        cache.get(barcode)?.let { return LookupResult.Found(it) }
        mutex.withLock {
            val time = now()
            // Moving the clock back must not extend the pause.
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

    /**
     * Starts the pause after a failure of the server, and ends it after an answer of the server. A failure of the
     * connection of the phone changes nothing.
     */
    private suspend fun notePause(result: LookupResult) = mutex.withLock {
        when {
            result !is LookupResult.Failed -> pausedUntil = null
            result.failure != LookupFailure.NO_CONNECTION -> pausedUntil = now() + PAUSE_MILLIS
        }
    }

    companion object {
        const val MAX_REQUESTS = 30
        const val WINDOW_MILLIS = 60_000L

        /** The length of the lookup pause: 5 minutes. */
        const val PAUSE_MILLIS = 5 * 60_000L
    }
}

/**
 * The products that a lookup found, on the phone, so that the second scan of a barcode needs no connection. Only a
 * product that was found goes into the cache. "Not found" and a failed lookup do not go into it.
 *
 * The cache is one JSON file in the private files of the app. Backup is off, so it stays on the phone. A write makes a
 * new file and then replaces the old file. The cache is not necessary for the inventory: when the file cannot be read
 * or written, the app continues without the cache.
 *
 * @param maxSize The largest number of products. A new product then replaces the product that was saved first.
 */
class ProductLookupCache(
    private val file: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val maxSize: Int = MAX_SIZE,
) {
    private val mutex = Mutex()

    /** The products of the file, in the order in which they were saved. Null until the first read. */
    private var entries: LinkedHashMap<String, CachedProduct>? = null

    /** The product of the barcode, or null when the cache does not have it. */
    suspend fun get(barcode: String): LookedUpProduct? = mutex.withLock { load()[barcode]?.product() }

    /** Adds or replaces the product of the barcode. */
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
            // The products stay in memory while the app runs. The next write tries again.
            temporary.delete()
        }
    }

    @Serializable
    private class CacheFile(val products: List<CachedProduct>)

    /**
     * @property savedAt The instant of the lookup, in milliseconds from 1970-01-01T00:00:00Z.
     * @property storageText The storage text. A product that an earlier version of the app saved has none.
     */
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
