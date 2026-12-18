// Calculate the freshness of a batch for a given date.
package com.cvke.fridge.core

enum class Freshness(val key: String) {
    FRESH("fresh"),
    EXPIRING("expiring"),
    EXPIRED("expired"),
    NO_EXPIRY_DATE("noExpiryDate");

    companion object {
        const val expiringWithinDays = 2

        fun daysLeft(today: CalendarDate, goodUntilDate: CalendarDate?): Int? = goodUntilDate?.let { today.daysUntil(it) }

        fun of(daysLeft: Int?): Freshness = when {
            daysLeft == null -> NO_EXPIRY_DATE
            daysLeft < 0 -> EXPIRED
            daysLeft <= expiringWithinDays -> EXPIRING
            else -> FRESH
        }

        fun fromKey(key: String): Freshness? = entries.firstOrNull { it.key == key }
    }
}
