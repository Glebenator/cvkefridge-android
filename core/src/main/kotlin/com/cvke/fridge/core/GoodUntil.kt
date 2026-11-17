package com.cvke.fridge.core

/**
 * Where a good-until date comes from: the source of the expiry date, or [OPENED].
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/GoodUntil.swift` must give the same results for the same input.
 *
 * @property key The text of the value in the shared specification.
 */
enum class GoodUntilSource(val key: String) {
    /** The expiry date, which is a printed date. */
    PRINTED("printed"),

    /** The expiry date, which is an estimated date. */
    ESTIMATED("estimated"),

    /** The expiry date, which is a chosen date. */
    CHOSEN("chosen"),

    /** The after-opening date: the opened date plus the opened days. It is an estimate. */
    OPENED("opened");

    /** True for a date that the app must show as an estimate: [ESTIMATED] and [OPENED] (rule 5.2). */
    val isEstimate: Boolean
        get() = this == ESTIMATED || this == OPENED

    companion object {
        fun fromKey(key: String): GoodUntilSource? = entries.firstOrNull { it.key == key }

        /** The source of a good-until date that is the expiry date. */
        fun of(source: ExpirySource): GoodUntilSource = when (source) {
            ExpirySource.PRINTED -> PRINTED
            ExpirySource.ESTIMATED -> ESTIMATED
            ExpirySource.CHOSEN -> CHOSEN
        }
    }
}

/**
 * The good-until date of a batch and its source. Rule 5.2 of `spec/rules.md`. The days left, the freshness, the
 * use-first order, the plan of a use, the later-date offer, and the before-date tips use this date. The core
 * calculates it each time. No change and no batch has it.
 */
data class GoodUntil(val date: CalendarDate, val source: GoodUntilSource) {
    companion object {
        /**
         * The after-opening date: [openedDate] plus [openedDays]. It is null when one of the two is null, and when the
         * result is after year 9999.
         */
        fun afterOpening(openedDate: CalendarDate?, openedDays: Int?): CalendarDate? {
            if (openedDate == null || openedDays == null) return null
            return openedDate.plusDays(openedDays)
        }

        /**
         * The good-until date of [batch]. [openedDays] are the opened days of the food of its product for the storage
         * kind of its storage area, or null (step 1 of rule 5.2, see [FoodTable.openedDays]). The after-opening date
         * is the good-until date when it is earlier than the expiry date, or when the batch has no expiry date. In
         * each other case it is the expiry date. The result is null for a batch with neither date.
         */
        fun of(batch: Batch, openedDays: Int?): GoodUntil? {
            val expiry = batch.expiry
            val afterOpening = afterOpening(batch.openedDate, openedDays)
            if (afterOpening != null && (expiry == null || afterOpening < expiry.date)) {
                return GoodUntil(afterOpening, GoodUntilSource.OPENED)
            }
            return expiry?.let { GoodUntil(it.date, GoodUntilSource.of(it.source)) }
        }

        /**
         * The good-until date of [batch], with the opened days of the food of [product] for the storage kind [kind]
         * of the storage area of the batch.
         */
        fun of(batch: Batch, product: Product, kind: StorageKind, foods: FoodTable): GoodUntil? =
            of(batch, foods.openedDays(product.foodId, kind))
    }
}

/**
 * Finds the good-until date of the batches of an inventory: the opened days come from the food of the product of the
 * batch, for the storage kind of its storage area. A batch whose product or storage area is not in the lists has no
 * opened days, and its good-until date is its expiry date.
 */
class GoodUntilDates(private val foods: FoodTable, products: List<Product>, storageAreas: List<StorageArea>) {
    private val foodIds: Map<String, String?> = products.associate { it.id to it.foodId }
    private val kinds: Map<String, StorageKind> = storageAreas.associate { it.id to it.kind }

    /** The opened days of [batch], or null. */
    fun openedDays(batch: Batch): Int? {
        val kind = kinds[batch.storageAreaId] ?: return null
        return foods.openedDays(foodIds[batch.productId], kind)
    }

    /** The good-until date of [batch], or null. */
    fun of(batch: Batch): GoodUntil? = GoodUntil.of(batch, openedDays(batch))
}
