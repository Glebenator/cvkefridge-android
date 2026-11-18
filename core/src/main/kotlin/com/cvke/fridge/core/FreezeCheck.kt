package com.cvke.fridge.core

/**
 * Why the app cannot move a batch to a freezer. Rule 11 of `spec/rules.md`.
 *
 * @property key The text of the value in the shared specification.
 */
enum class NoFreezeReason(val key: String) {
    /** The storage kind of the storage area of the batch is [StorageKind.FREEZER]. */
    IN_FREEZER("inFreezer"),

    /** The batch has a thawed date. Food that was thawed does not go into a freezer again. */
    THAWED("thawed"),

    /** The batch is expired. The freezer does not make food good again. */
    AFTER_DATE("afterDate");

    companion object {
        fun fromKey(key: String): NoFreezeReason? = entries.firstOrNull { it.key == key }
    }
}

/**
 * If the app can move a batch to a freezer. Rule 11 of `spec/rules.md`. The app does the check before it writes a
 * [ChangeBody.BatchFrozen] change, and before it shows the control for the move. The replay does not do it.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/FreezeCheck.swift` must give the same results for the same
 * input.
 *
 * @property reason Null when the move is permitted. If not, the reason.
 */
data class FreezeCheck(val reason: NoFreezeReason?) {
    /** True when the app can move the batch to a freezer. */
    val isPermitted: Boolean
        get() = reason == null

    companion object {
        /**
         * The check for [batch] of [product] on [today]. [kind] is the storage kind of the storage area of the batch.
         * The first line that is true gives the result: a batch in a freezer, a batch with a thawed date, an expired
         * batch, and in each other case the move is permitted. A batch can go into a freezer on its good-until date.
         * A batch with no good-until date is permitted. The after-date class and the days of the food for the freezer
         * have no effect: a food with no days for the freezer gets [GoodUntil.defaultFreezerDays] when it is frozen.
         */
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
