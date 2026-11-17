package com.cvke.fridge.lookup

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
        if (!again && isPaused()) return LookupResult.Paused
        if (!mayRequest()) return LookupResult.Failed(LookupFailure.BUSY)
        val result = client.lookUp(barcode, language())
        notePause(result)
        if (result is LookupResult.Found) cache.put(barcode, result.product)
        return result
    }

    private suspend fun isPaused(): Boolean = mutex.withLock {
        val until = pausedUntil ?: return@withLock false
        val time = now()
        // A clock that the person moved back must not make the pause longer.
        if (time >= until || time < until - PAUSE_MILLIS) pausedUntil = null
        pausedUntil != null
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

    private suspend fun mayRequest(): Boolean = mutex.withLock {
        val time = now()
        while (sent.isNotEmpty() && time - sent.first() >= WINDOW_MILLIS) sent.removeFirst()
        if (sent.size >= MAX_REQUESTS) return@withLock false
        sent.addLast(time)
        true
    }

    companion object {
        const val MAX_REQUESTS = 30
        const val WINDOW_MILLIS = 60_000L

        /** The length of the lookup pause: 5 minutes. */
        const val PAUSE_MILLIS = 5 * 60_000L
    }
}
