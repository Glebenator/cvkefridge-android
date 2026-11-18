package com.cvke.fridge.core

/**
 * Why the app cannot show the later-date offer for a batch. Rule 9.2 of `spec/rules.md`.
 *
 * @property key The text of the value in the shared specification.
 */
enum class NoOfferReason(val key: String) {
    /** The batch is not expiring and not expired. */
    NOT_DUE("notDue"),

    /** The good-until date is a printed date with the date type [DateType.USE_BY]. */
    USE_BY_DATE("useByDate"),

    /** The after-date class of the product is [AfterDateClass.STRICT]. */
    STRICT_FOOD("strictFood"),

    /** The good-until date comes from the opened date. A chosen date cannot move it. */
    OPENED("opened"),

    /** The good-until date comes from the frozen date. A chosen date cannot move it. */
    FROZEN("frozen"),

    /** The good-until date comes from the thawed date. A chosen date cannot move it. */
    THAWED("thawed");

    companion object {
        fun fromKey(key: String): NoOfferReason? = entries.firstOrNull { it.key == key }
    }
}

/**
 * If the app can show the later-date offer ("Still good?") for a batch. Rule 9 of `spec/rules.md`.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/LaterDateOffer.swift` must give the same results for the same
 * input.
 *
 * @property reason Null when the app can show the offer. If not, the reason.
 */
data class LaterDateOffer(val reason: NoOfferReason?) {
    /** True when the app can show the offer. */
    val isOffered: Boolean
        get() = reason == null

    companion object {
        /** The categories that give the class [AfterDateClass.CHECK] to a product with no food of the table. */
        private val checkCategories = setOf(
            Category.CONDIMENT, Category.BEVERAGE, Category.BAKERY,
            Category.GRAINS, Category.CANNED, Category.BAKING, Category.SNACKS,
        )

        /**
         * The after-date class of [product] (rule 9.1): the class of its food when the food is in [foods]. If not, the
         * category gives the class: condiment, beverage, bakery, grains, canned, baking, and snacks are
         * [AfterDateClass.CHECK], and the other categories are [AfterDateClass.STRICT].
         */
        fun afterDateClass(product: Product, foods: FoodTable): AfterDateClass {
            product.foodId?.let(foods::food)?.let { return it.afterDate }
            return if (product.category in checkCategories) AfterDateClass.CHECK else AfterDateClass.STRICT
        }

        /**
         * The offer for [batch] of [product] on [today] (rule 9.2). [kind] is the storage kind of the storage area of
         * the batch. The first line that is true gives the result: not expiring and not expired, a use-by date, a
         * strict food, a good-until date from the opened date, from the frozen date, or from the thawed date, and in
         * each other case the offer.
         */
        fun of(product: Product, batch: Batch, kind: StorageKind, today: CalendarDate, foods: FoodTable): LaterDateOffer {
            val goodUntil = GoodUntil.of(batch, product, kind, foods)
            val freshness = Freshness.of(Freshness.daysLeft(today, goodUntil?.date))
            val reason = when {
                freshness != Freshness.EXPIRING && freshness != Freshness.EXPIRED -> NoOfferReason.NOT_DUE
                goodUntil?.source == GoodUntilSource.PRINTED && batch.dateType == DateType.USE_BY -> NoOfferReason.USE_BY_DATE
                afterDateClass(product, foods) == AfterDateClass.STRICT -> NoOfferReason.STRICT_FOOD
                goodUntil?.source == GoodUntilSource.OPENED -> NoOfferReason.OPENED
                goodUntil?.source == GoodUntilSource.FROZEN -> NoOfferReason.FROZEN
                goodUntil?.source == GoodUntilSource.THAWED -> NoOfferReason.THAWED
                else -> null
            }
            return LaterDateOffer(reason)
        }
    }
}
