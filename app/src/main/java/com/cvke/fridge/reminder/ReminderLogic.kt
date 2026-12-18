// Select the food for a reminder and calculate the next reminder time.
package com.cvke.fridge.reminder

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import com.cvke.fridge.R
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.UseFirst
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

data class ReminderFood(
    val productId: String,
    val name: String,
    val daysLeft: Int,
    val estimated: Boolean,
    val opened: Boolean = false,
    val batchId: String? = null,
    val dateType: DateType? = null,
    val chosen: Boolean = false,
)

object ReminderRules {
    const val EXPIRED_DAYS = 1

    val leadDayChoices: IntRange = 0..Freshness.expiringWithinDays

    const val DEFAULT_LEAD_DAYS = Freshness.expiringWithinDays

    fun includes(daysLeft: Int?, leadDays: Int): Boolean =
        daysLeft != null && daysLeft in -EXPIRED_DAYS..leadDays.coerceIn(leadDayChoices)

    fun foods(inventory: Inventory, today: CalendarDate, leadDays: Int, foods: FoodTable): List<ReminderFood> {
        val products = inventory.products.associateBy { it.id }
        val areas = inventory.storageAreas.mapTo(HashSet()) { it.id }
        val batches = inventory.activeBatches.filter { it.productId in products && it.storageAreaId in areas }
        val dates = inventory.goodUntilDates(foods)
        return UseFirst.order(batches, dates::of)
            .mapNotNull { batch ->
                val goodUntil = dates.of(batch) ?: return@mapNotNull null
                val daysLeft = today.daysUntil(goodUntil.date)
                if (!includes(daysLeft, leadDays)) return@mapNotNull null
                ReminderFood(
                    productId = batch.productId,
                    name = products.getValue(batch.productId).name,
                    daysLeft = daysLeft,
                    estimated = goodUntil.source.isEstimate,
                    opened = goodUntil.source == GoodUntilSource.OPENED,
                    batchId = batch.id,
                    dateType = batch.dateType.takeIf { goodUntil.source == GoodUntilSource.PRINTED },
                    chosen = goodUntil.source == GoodUntilSource.CHOSEN,
                )
            }
            .distinctBy { it.productId }
            .sortedWith(
                compareBy<ReminderFood> { it.daysLeft }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.productId },
            )
    }
}

object ReminderSchedule {
    fun dateOf(instant: Instant, zone: ZoneId): LocalDate = instant.atZone(zone).toLocalDate()

    fun triggerAt(date: LocalDate, time: LocalTime, zone: ZoneId): Instant = ZonedDateTime.of(date, time, zone).toInstant()

    fun firstDate(now: Instant, zone: ZoneId, time: LocalTime, lastDate: LocalDate?): LocalDate {
        val today = dateOf(now, zone)
        return if (lastDate != today && triggerAt(today, time, zone).isAfter(now)) today else today.plusDays(1)
    }

    fun knownLastDate(lastDate: LocalDate?, now: Instant, zone: ZoneId): LocalDate? = lastDate?.takeIf { it <= dateOf(now, zone) }

    fun dateAfterRun(ranOn: LocalDate): LocalDate = ranOn.plusDays(1)

    fun restoredDate(stored: LocalDate?, now: Instant, zone: ZoneId, time: LocalTime, lastDate: LocalDate?): LocalDate {
        val today = dateOf(now, zone)
        return when {
            stored == null || stored > today.plusDays(1) -> firstDate(now, zone, time, lastDate)
            lastDate == today -> today.plusDays(1)
            stored < today -> today
            else -> stored
        }
    }
}

interface TextSource {
    fun string(@StringRes id: Int, vararg args: Any): String

    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String
}

data class ReminderMessage(val title: String, val text: String, val lines: List<String>)

object ReminderText {
    const val NAMES_IN_TEXT = 2

    const val MAX_LINES = 5

    const val MAX_NAME = 28

    fun message(foods: List<ReminderFood>, text: TextSource): ReminderMessage? {
        if (foods.isEmpty()) return null
        val names = foods.take(NAMES_IN_TEXT).joinToString(text.string(R.string.reminder_name_separator)) { short(it.name) }
        val hiddenNames = foods.size - NAMES_IN_TEXT
        val shown = if (foods.size <= MAX_LINES) foods else foods.take(MAX_LINES - 1)
        val hiddenLines = foods.size - shown.size
        val lines = shown.map { line(it, text) }
        return ReminderMessage(
            title = text.plural(R.plurals.reminder_title, foods.size, foods.size),
            text = when {
                foods.size == 1 -> lines.first()
                hiddenNames > 0 -> text.plural(R.plurals.reminder_names_more, hiddenNames, names, hiddenNames)
                else -> names
            },
            lines = lines +
                listOfNotNull(hiddenLines.takeIf { it > 0 }?.let { text.plural(R.plurals.reminder_lines_more, it, it) }),
        )
    }

    private fun line(food: ReminderFood, text: TextSource): String {
        val daysLeft = when {
            food.daysLeft < 0 -> text.string(R.string.expired_yesterday)
            food.daysLeft == 0 -> text.string(R.string.expires_today)
            food.daysLeft == 1 -> text.string(R.string.expires_tomorrow)
            else -> text.plural(R.plurals.reminder_expires_in_days, food.daysLeft, food.daysLeft)
        }
        val label = when {
            food.chosen -> R.string.your_date
            food.dateType == DateType.BEST_BEFORE -> R.string.date_kind_best_before
            food.dateType == DateType.USE_BY -> R.string.date_kind_use_by
            else -> null
        }
        val shown = when {
            label != null -> {
                val prefix = text.string(label)
                when (food.daysLeft) {
                    -1 -> text.string(R.string.label_yesterday, prefix)
                    0 -> text.string(R.string.label_today, prefix)
                    1 -> text.string(R.string.label_tomorrow, prefix)
                    else -> text.plural(R.plurals.label_in_days, food.daysLeft, prefix, food.daysLeft)
                }
            }
            food.opened -> text.string(R.string.expiry_estimated_opened, daysLeft)
            food.estimated -> text.string(R.string.expiry_estimated, daysLeft)
            else -> daysLeft
        }
        return text.string(R.string.reminder_line, shown, food.name)
    }

    internal fun short(name: String): String =
        if (name.length <= MAX_NAME) name else name.take(MAX_NAME - 1).trimEnd() + "…"
}

enum class NotificationAccess {
    ALLOWED,

    ASK,

    DENIED,

    BLOCKED,

    CHANNEL_OFF;

    companion object {
        const val PERMISSION_SDK = 33

        fun of(sdk: Int, granted: Boolean, appEnabled: Boolean, channelOff: Boolean, mayAskAgain: Boolean, asked: Boolean): NotificationAccess =
            when {
                sdk >= PERMISSION_SDK && !granted -> when {
                    mayAskAgain -> DENIED
                    asked -> BLOCKED
                    else -> ASK
                }
                !appEnabled -> BLOCKED
                channelOff -> CHANNEL_OFF
                else -> ALLOWED
            }
    }
}
