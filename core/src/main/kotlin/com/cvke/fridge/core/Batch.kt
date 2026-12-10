package com.cvke.fridge.core

/**
 * Where an expiry date comes from.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/Batch.swift` must give the same results for the same input.
 *
 * @property key The text of the value in the shared specification.
 */
enum class ExpirySource(val key: String) {
    /** The date on the package, which the person entered. */
    PRINTED("printed"),

    /** The date from the table of foods. */
    ESTIMATED("estimated"),

    /** A later date that the person selected because the food is still good. */
    CHOSEN("chosen");

    companion object {
        fun fromKey(key: String): ExpirySource? = when (key) {
            "printed" -> PRINTED
            "estimated" -> ESTIMATED
            "chosen" -> CHOSEN
            else -> null
        }
    }
}

/**
 * What the words on the package say about a printed date. Rule 1 of `spec/rules.md`. A printed date with no date
 * type has a type that the app does not know.
 *
 * @property key The text of the value in the shared specification.
 */
enum class DateType(val key: String) {
    /** "Use by": a date about safety. */
    USE_BY("useBy"),

    /** "Best before": a date about quality. */
    BEST_BEFORE("bestBefore");

    companion object {
        fun fromKey(key: String): DateType? = entries.firstOrNull { it.key == key }
    }
}

/**
 * An expiry date with its source. A batch has both or none.
 *
 * @property dateType The date type, or null. Only a date with the source [ExpirySource.PRINTED] can have one.
 * @throws IllegalArgumentException for a date type with a source that is not [ExpirySource.PRINTED].
 */
data class ExpiryDate(val date: CalendarDate, val source: ExpirySource, val dateType: DateType? = null) {
    init {
        require(dateType == null || source == ExpirySource.PRINTED) { "Only a printed date can have a date type" }
    }
}

/**
 * An amount of a product that the user bought at one time.
 *
 * @property quantity A whole number of thousandths. 1500 is 1.5. A batch with quantity 0 has ended.
 * @property expiry The expiry date, or null.
 * @property openedDate The date on which the person opened the package, or null. It can be before [dateAdded].
 * @property frozenDate The date on which the person moved the batch to a freezer, or null. A batch that the person
 *   adds to a freezer has none.
 * @property thawedDate The date on which the person moved the batch out of a freezer, or null. A batch can have the
 *   two dates: it was frozen, and then it was thawed.
 */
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
    /** True when the quantity is above 0. */
    val isActive: Boolean
        get() = quantity > 0

    /** The date type of the expiry date, or null. */
    val dateType: DateType?
        get() = expiry?.dateType
}
