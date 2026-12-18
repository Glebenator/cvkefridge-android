// Calculate the effective date of a batch and identify its source.
package com.cvke.fridge.core

enum class GoodUntilSource(val key: String) {
    PRINTED("printed"),

    ESTIMATED("estimated"),

    CHOSEN("chosen"),

    OPENED("opened"),

    FROZEN("frozen"),

    THAWED("thawed");

    val isEstimate: Boolean
        get() = this != PRINTED && this != CHOSEN

    companion object {
        fun fromKey(key: String): GoodUntilSource? = entries.firstOrNull { it.key == key }

        fun of(source: ExpirySource): GoodUntilSource = when (source) {
            ExpirySource.PRINTED -> PRINTED
            ExpirySource.ESTIMATED -> ESTIMATED
            ExpirySource.CHOSEN -> CHOSEN
        }
    }
}

data class GoodUntil(val date: CalendarDate, val source: GoodUntilSource) {
    companion object {
        fun afterOpening(openedDate: CalendarDate?, openedDays: Int?): CalendarDate? {
            if (openedDate == null || openedDays == null) return null
            return openedDate.plusDays(openedDays)
        }

        const val thawedDays = 1

        const val defaultFreezerDays = 30

        fun of(batch: Batch, openedDays: Int?, freezerDays: Int?): GoodUntil? {
            batch.thawedDate?.let { thawed ->
                return thawed.plusDays(thawedDays)?.let { GoodUntil(it, GoodUntilSource.THAWED) }
            }
            batch.frozenDate?.let { frozen ->
                return frozen.plusDays(freezerDays ?: defaultFreezerDays)?.let { GoodUntil(it, GoodUntilSource.FROZEN) }
            }
            val expiry = batch.expiry
            val afterOpening = afterOpening(batch.openedDate, openedDays)
            if (afterOpening != null && (expiry == null || afterOpening < expiry.date)) {
                return GoodUntil(afterOpening, GoodUntilSource.OPENED)
            }
            return expiry?.let { GoodUntil(it.date, GoodUntilSource.of(it.source)) }
        }

        fun of(batch: Batch, product: Product, kind: StorageKind, foods: FoodTable): GoodUntil? =
            of(batch, foods.openedDays(product.foodId, kind), foods.freezerDays(product.foodId))
    }
}

class GoodUntilDates(private val foods: FoodTable, products: List<Product>, storageAreas: List<StorageArea>) {
    private val foodIds: Map<String, String?> = products.associate { it.id to it.foodId }
    private val kinds: Map<String, StorageKind> = storageAreas.associate { it.id to it.kind }

    fun openedDays(batch: Batch): Int? {
        val kind = kinds[batch.storageAreaId] ?: return null
        return foods.openedDays(foodIds[batch.productId], kind)
    }

    fun freezerDays(batch: Batch): Int? = foods.freezerDays(foodIds[batch.productId])

    fun of(batch: Batch): GoodUntil? = GoodUntil.of(batch, openedDays(batch), freezerDays(batch))
}
