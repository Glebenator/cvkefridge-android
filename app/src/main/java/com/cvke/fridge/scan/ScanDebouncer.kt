// Check repeated barcode readings and prevent duplicate scans.
package com.cvke.fridge.scan

class ScanDebouncer(
    private val confirmations: Int = 2,
    private val windowMillis: Long = 1_000,
    private val ignoreMillis: Long = 3_000,
) {
    private var candidate: String? = null
    private var count = 0
    private var firstRead = 0L
    private var ignored: String? = null
    private var ignoredUntil = Long.MIN_VALUE

    fun read(barcode: String, now: Long): String? {
        if (barcode == ignored && now < ignoredUntil) return null
        if (barcode != candidate || now - firstRead > windowMillis) {
            candidate = barcode
            count = 0
            firstRead = now
        }
        count++
        if (count < confirmations) return null
        candidate = null
        count = 0
        ignore(barcode, now)
        return barcode
    }

    fun ignore(barcode: String?, now: Long) {
        ignored = barcode
        ignoredUntil = now + ignoreMillis
    }
}
