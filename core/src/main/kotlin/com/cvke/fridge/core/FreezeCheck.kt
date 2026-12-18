// Check whether the person can move a batch to a freezer.
package com.cvke.fridge.core

enum class NoFreezeReason(val key: String) {
    IN_FREEZER("inFreezer"),

    THAWED("thawed"),

    AFTER_DATE("afterDate");

    companion object {
        fun fromKey(key: String): NoFreezeReason? = entries.firstOrNull { it.key == key }
    }
}

data class FreezeCheck(val reason: NoFreezeReason?) {
    val isPermitted: Boolean
        get() = reason == null

    companion object {
        fun of(product: Product, batch: Batch, kind: StorageKind, today: CalendarDate, foods: FoodTable): FreezeCheck {
            val goodUntil = GoodUntil.of(batch, product, kind, foods)
            val freshness = Freshness.of(Freshness.daysLeft(today, goodUntil?.date))
            val reason = when {
                kind == StorageKind.FREEZER -> NoFreezeReason.IN_FREEZER
                batch.thawedDate != null -> NoFreezeReason.THAWED
                freshness == Freshness.EXPIRED -> NoFreezeReason.AFTER_DATE
                else -> null
            }
            return FreezeCheck(reason)
        }
    }
}
