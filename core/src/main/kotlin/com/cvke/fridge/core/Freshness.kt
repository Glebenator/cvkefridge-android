package com.cvke.fridge.core

/**
 * How fresh a batch is.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/Freshness.swift` must give the same results for the same input.
 *
 * @property key The text of the value in the shared specification.
 */
enum class Freshness(val key: String) {
    FRESH("fresh"),
    EXPIRING("expiring"),
    EXPIRED("expired"),
    NO_EXPIRY_DATE("noExpiryDate");

    companion object {
        /** A batch with 0 to this number of days left is expiring. */
        const val expiringWithinDays = 2

        /**
         * The days from [today] to [goodUntilDate], or null when there is no good-until date (rule 3). The good-until
         * date is [GoodUntil.date]. For a batch with no opened date, it is the expiry date.
         */
        fun daysLeft(today: CalendarDate, goodUntilDate: CalendarDate?): Int? = goodUntilDate?.let { today.daysUntil(it) }

        /** The freshness for the days left. */
        fun of(daysLeft: Int?): Freshness = when {
            daysLeft == null -> NO_EXPIRY_DATE
            daysLeft < 0 -> EXPIRED
            daysLeft <= expiringWithinDays -> EXPIRING
            else -> FRESH
        }

        fun fromKey(key: String): Freshness? = when (key) {
            "fresh" -> FRESH
            "expiring" -> EXPIRING
            "expired" -> EXPIRED
            "noExpiryDate" -> NO_EXPIRY_DATE
            else -> null
        }
    }
}
