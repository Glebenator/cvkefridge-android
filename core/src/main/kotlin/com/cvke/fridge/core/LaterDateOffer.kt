// Check if the app can offer a later date for a batch.
package com.cvke.fridge.core

enum class NoOfferReason(val key: String) {
    NOT_DUE("notDue"),

    USE_BY_DATE("useByDate"),

    STRICT_FOOD("strictFood"),

    OPENED("opened"),

    FROZEN("frozen"),

    THAWED("thawed");

    companion object {
        fun fromKey(key: String): NoOfferReason? = entries.firstOrNull { it.key == key }
    }
}

data class LaterDateOffer(val reason: NoOfferReason?) {
    val isOffered: Boolean
        get() = reason == null

    companion object {
        private val checkCategories = setOf(
            Category.CONDIMENT, Category.BEVERAGE, Category.BAKERY,
            Category.GRAINS, Category.CANNED, Category.BAKING, Category.SNACKS,
        )

        fun afterDateClass(product: Product, foods: FoodTable): AfterDateClass {
            product.foodId?.let(foods::food)?.let { return it.afterDate }
            return if (product.category in checkCategories) AfterDateClass.CHECK else AfterDateClass.STRICT
        }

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
