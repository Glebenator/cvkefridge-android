package com.cvke.fridge.inventory

import com.cvke.fridge.core.Food
import com.cvke.fridge.core.StorageKind

// The storage tips of a food: the storage text of its package, and the general advice of the table of foods. The
// shared specification has the two sources (rule 1 and rule 4 of `spec/rules.md`). It has no rules yet for what a
// screen shows from them. These are the smallest rules that work, and they must go into the specification, so that the
// iOS app shows the same (ADR 0012 in the cvkefridge repository).

/** The storage text that the app saves with a product. */
object StorageTexts {
    /** The largest number of characters of a saved storage text. */
    const val MAX_LENGTH = 500

    /**
     * The text with one space between words and no spaces at the ends, or null for no text. A tab or a line break is a
     * space. A longer text than [MAX_LENGTH] is cut after the last whole word that fits.
     */
    fun clean(text: String?): String? {
        val plain = text.orEmpty().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        if (plain.length <= MAX_LENGTH) return plain.ifEmpty { null }
        val cut = plain.take(MAX_LENGTH + 1).lastIndexOf(' ').takeIf { it > 0 } ?: MAX_LENGTH
        return plain.take(cut)
    }
}

/**
 * A time that a food keeps, in the largest unit that gives a whole number. The table of foods has days: a week is 7
 * days, a month is 30 days, and a year is 365 days (`spec/tools/build-foods.py`).
 */
data class KeepTime(val count: Int, val unit: Unit) {
    enum class Unit { DAYS, WEEKS, MONTHS, YEARS }

    companion object {
        fun ofDays(days: Int): KeepTime = when {
            days % 365 == 0 -> KeepTime(days / 365, Unit.YEARS)
            days % 30 == 0 -> KeepTime(days / 30, Unit.MONTHS)
            days % 7 == 0 -> KeepTime(days / 7, Unit.WEEKS)
            else -> KeepTime(days, Unit.DAYS)
        }
    }
}

/**
 * What the table of foods says about a food in one storage kind.
 *
 * @property time The time that the food keeps in the storage kind, or null.
 * @property tip The tip of the table for the storage kind, or null.
 * @property openedTime The opened days of the food for the storage kind (ADR 0013), as a time, or null.
 */
data class KindAdvice(val kind: StorageKind, val time: KeepTime?, val tip: String?, val openedTime: KeepTime? = null)

/**
 * The advice of the table of foods for a food. It is about the food in general, not about one product.
 *
 * @property foodName The name of the food of the table.
 * @property usualKind The usual storage kind of the food, or null.
 * @property kinds The storage kinds for which the food has a time, a tip, or opened days, in the order pantry, fridge,
 *   freezer.
 */
data class GeneralAdvice(val foodName: String, val usualKind: StorageKind?, val kinds: List<KindAdvice>)

/**
 * The storage tips that a screen shows. At least one of the two values is there.
 *
 * @property packageText The storage text of the product: the text on its package. The screen marks it as the text of
 *   this product.
 * @property general The advice of the table of foods, or null.
 */
data class StorageAdvice(val packageText: String?, val general: GeneralAdvice?)

/** Makes the storage tips of a product. */
object StorageAdvices {
    /**
     * The storage tips for a storage text and a food of the table of foods. The general advice is there when the food
     * has a usual storage kind, a time, a tip, or opened days. With no storage text and no general advice, the result
     * is null.
     */
    fun of(storageText: String?, food: Food?): StorageAdvice? {
        val kinds = food?.let { table ->
            StorageKind.entries.mapNotNull { kind ->
                val days = table.days[kind]
                val tip = table.tips[kind]
                val opened = table.openedDays[kind]
                if (days == null && tip == null && opened == null) {
                    null
                } else {
                    KindAdvice(kind, days?.let(KeepTime::ofDays), tip, opened?.let(KeepTime::ofDays))
                }
            }
        }.orEmpty()
        val general = food?.takeIf { it.usualKind != null || kinds.isNotEmpty() }?.let { GeneralAdvice(it.name, it.usualKind, kinds) }
        return if (storageText == null && general == null) null else StorageAdvice(storageText, general)
    }
}
