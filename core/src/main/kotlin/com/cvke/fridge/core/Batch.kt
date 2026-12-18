// Keep the quantity, storage area and dates of one batch.
package com.cvke.fridge.core

enum class ExpirySource(val key: String) {
    PRINTED("printed"),

    ESTIMATED("estimated"),

    CHOSEN("chosen");

    companion object {
        fun fromKey(key: String): ExpirySource? = entries.firstOrNull { it.key == key }
    }
}

enum class DateType(val key: String) {
    USE_BY("useBy"),

    BEST_BEFORE("bestBefore");

    companion object {
        fun fromKey(key: String): DateType? = entries.firstOrNull { it.key == key }
    }
}

data class ExpiryDate(val date: CalendarDate, val source: ExpirySource, val dateType: DateType? = null) {
    init {
        require(dateType == null || source == ExpirySource.PRINTED) { "Only a printed date can have a date type" }
    }
}

data class Batch(
    val id: String,
    val productId: String,
    val quantity: Long,
    val storageAreaId: String,
    val dateAdded: CalendarDate,
    val expiry: ExpiryDate?,
    val openedDate: CalendarDate? = null,
    val frozenDate: CalendarDate? = null,
    val thawedDate: CalendarDate? = null,
) {
    val isActive: Boolean
        get() = quantity > 0

    val dateType: DateType?
        get() = expiry?.dateType
}
