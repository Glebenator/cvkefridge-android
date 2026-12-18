// Combine package instructions with advice from the food table.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.Food
import com.cvke.fridge.core.StorageKind

object StorageTexts {
    const val MAX_LENGTH = 500

    fun clean(text: String?): String? =
        Names.truncate(Names.clean(text.orEmpty()), MAX_LENGTH).ifEmpty { null }
}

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

data class KindAdvice(val kind: StorageKind, val time: KeepTime?, val tip: String?, val openedTime: KeepTime? = null)

data class GeneralAdvice(val foodName: String, val usualKind: StorageKind?, val kinds: List<KindAdvice>)

data class StorageAdvice(val packageText: String?, val general: GeneralAdvice?)

object StorageAdvices {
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
