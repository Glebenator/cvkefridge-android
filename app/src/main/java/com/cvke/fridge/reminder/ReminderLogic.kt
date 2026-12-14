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

/**
 * One food in a reminder: a product with the batch that needs attention first.
 *
 * @property daysLeft The days left of that batch: -1 for a batch that expired yesterday, 0 for today.
 * @property estimated True when the good-until date of that batch is an estimate: an estimated date, or a date from
 *   its opened date (rule 5.2 of `spec/rules.md`).
 * @property opened True when the good-until date of that batch comes from its opened date. The reminder then says so:
 *   the date is not the estimated date that the person saw when the batch was added.
 */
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

/**
 * Which batches go into the daily reminder. The shared specification has no rule for reminders yet, so these are the
 * smallest rules that work. They must go into `spec/` of the cvkefridge repository, so that the iOS app gives the same
 * reminder for the same inventory.
 *
 * Each rule uses the good-until date of the batch (rule 5.2 of `spec/rules.md`). For a batch that is not opened, it is
 * the expiry date. An opened batch can thus get its reminder earlier.
 *
 * 1. A batch is in the reminder of a date when it is active, it has a good-until date, and its days left on that date
 *    are from -[EXPIRED_DAYS] to the lead time. With the default lead time, these are the batches that are expiring
 *    (rule 3 of `spec/rules.md`), and the batches that expired yesterday.
 * 2. An expired batch is in the reminder only on the first day after its good-until date. After that day, Home and My
 *    Fridge show it, and the reminder does not name it again each day. A batch that the person adds with an old date
 *    is then not in a reminder.
 * 3. The reminder has one entry for each product, not one for each batch: the batch with the fewest days left, then the
 *    batch that is first in the use-first order.
 * 4. The entries are in the order of their days left, then of their names (case has no effect), then of the product
 *    identifiers.
 */
object ReminderRules {
    /** The number of days after its expiry date that an expired batch is in the reminder. */
    const val EXPIRED_DAYS = 1

    /**
     * The lead times that the person can select, in days before the expiry date. They stop at the last day that is
     * "expiring" in the core rules, because a tap on the reminder opens My Fridge with the filters "Expiring" and
     * "Expired". A longer lead time would name food that this list does not show.
     */
    val leadDayChoices: IntRange = 0..Freshness.expiringWithinDays

    /** The lead time before the person selects one: all batches that are expiring. */
    const val DEFAULT_LEAD_DAYS = Freshness.expiringWithinDays

    fun includes(daysLeft: Int?, leadDays: Int): Boolean =
        daysLeft != null && daysLeft in -EXPIRED_DAYS..leadDays.coerceIn(leadDayChoices)

    /**
     * The foods of the reminder of [today], for a lead time of [leadDays] days. The list is empty when nothing needs a
     * reminder. [foods] gives the opened days for the good-until date.
     */
    fun foods(inventory: Inventory, today: CalendarDate, leadDays: Int, foods: FoodTable): List<ReminderFood> {
        val products = inventory.products.associateBy { it.id }
        val areas = inventory.storageAreas.mapTo(HashSet()) { it.id }
        // A batch is in a reminder only with its product and its storage area, as on the screens.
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
            // The use-first order puts the earlier good-until date first, so the first entry of a product is its first batch.
            .distinctBy { it.productId }
            .sortedWith(
                compareBy<ReminderFood> { it.daysLeft }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.productId },
            )
    }
}

/**
 * The dates and the times of the daily reminder. The app keeps the date of the next reminder, not an instant. The
 * instant comes from that date, the time of the settings, and the time zone of the device at the moment of the
 * calculation. A change of the time zone, of the clock, or of daylight saving time then moves the reminder to the same
 * time on the clock of the device.
 *
 * Rules:
 * - There is not more than one reminder on one date of the device.
 * - When the person turns reminders on or changes the time, the first reminder is today if the time is still ahead
 *   and today had no reminder. Otherwise it is tomorrow. A change never sends a reminder at once.
 * - After a reminder, the next one is on the next date.
 * - When the phone was off, or the clock or the time zone changed, at the time of a reminder, the reminder of today
 *   comes when the app can run again, on the same date. The reminders of earlier dates do not come.
 */
object ReminderSchedule {
    /** The date of an instant in a time zone. */
    fun dateOf(instant: Instant, zone: ZoneId): LocalDate = instant.atZone(zone).toLocalDate()

    /** The instant of the reminder of [date]. A time that the clock skips (daylight saving time) moves forward by the gap. */
    fun triggerAt(date: LocalDate, time: LocalTime, zone: ZoneId): Instant = ZonedDateTime.of(date, time, zone).toInstant()

    /** The date of the first reminder after the person turns reminders on or changes the time. */
    fun firstDate(now: Instant, zone: ZoneId, time: LocalTime, lastDate: LocalDate?): LocalDate {
        val today = dateOf(now, zone)
        return if (lastDate != today && triggerAt(today, time, zone).isAfter(now)) today else today.plusDays(1)
    }

    /**
     * The date of the last reminder, or null when it is after today. A date after today comes from a clock that went
     * back. It must not stop the reminder of that date when the date comes.
     */
    fun knownLastDate(lastDate: LocalDate?, now: Instant, zone: ZoneId): LocalDate? = lastDate?.takeIf { it <= dateOf(now, zone) }

    /** The date of the next reminder after the reminder of [ranOn], the date of the device when it ran. */
    fun dateAfterRun(ranOn: LocalDate): LocalDate = ranOn.plusDays(1)

    /**
     * The date of the next reminder after a restart of the phone, an update or a start of the app, or a change of the
     * clock or the time zone. A [stored] date in the past becomes today, so that the reminder of today comes. Its
     * instant can then be in the past, and the alarm goes off at once. A stored date more than one day ahead (the clock
     * went back) is calculated again.
     */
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

/**
 * The text of the string resources. The app gives the resources of the device. The unit tests give the resources of
 * `values/strings.xml`.
 */
interface TextSource {
    fun string(@StringRes id: Int, vararg args: Any): String

    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String
}

/**
 * The text of a reminder notification.
 *
 * @property title The number of foods: "3 items need attention".
 * @property text The first names, for the notification when it is collapsed: "Chicken thighs, Baby spinach and 2 more".
 * @property lines One line for each food when the notification is expanded, and a last line for the foods that do not
 *   fit: "Expires today, estimated: Baby spinach". The days left are first, because Android cuts a long line at its end.
 *   A date from the opened date has the words of the screens: "Expires today, estimated after opening: Orange juice".
 */
data class ReminderMessage(val title: String, val text: String, val lines: List<String>)

/** Makes the text of a reminder from its foods, in the order of [ReminderRules.foods]. */
object ReminderText {
    /** The number of names in the collapsed notification. With more, the count of the others does not fit in one line. */
    const val NAMES_IN_TEXT = 2

    /** The largest number of lines in the expanded notification, with the line for the foods that do not fit. */
    const val MAX_LINES = 5

    /**
     * The longest name in the collapsed notification, in characters. A longer name is cut, so that the number of the
     * other foods stays visible.
     */
    const val MAX_NAME = 28

    /** The text for the [foods], or null when there are no foods. A reminder with no foods is not shown. */
    fun message(foods: List<ReminderFood>, text: TextSource): ReminderMessage? {
        if (foods.isEmpty()) return null
        val names = foods.take(NAMES_IN_TEXT).joinToString(text.string(R.string.reminder_name_separator)) { short(it.name) }
        val hiddenNames = foods.size - NAMES_IN_TEXT
        // All foods have a line when they fit. Otherwise the last line says how many foods do not have a line.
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

    /** The days left with the words of the screens, and then the name. A batch is in a reminder one day after its expiry date. */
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

    /** The name, cut to [MAX_NAME] characters with an ellipsis at the end. */
    internal fun short(name: String): String =
        if (name.length <= MAX_NAME) name else name.take(MAX_NAME - 1).trimEnd() + "…"
}

/** If Android shows the reminders of the app, and what the person can do when it does not. */
enum class NotificationAccess {
    /** Android shows the reminders. */
    ALLOWED,

    /** Android 13 or later: the app did not ask for the notification permission yet. The app explains it, then asks. */
    ASK,

    /** Android 13 or later: the person did not allow notifications, and Android can ask again. */
    DENIED,

    /**
     * The notifications of the app are off, and only the settings of Android can turn them on: the person did not
     * allow them two times, or turned them off in the settings.
     */
    BLOCKED,

    /** The notifications of the app are on, but the person turned off the notification category of the reminders. */
    CHANNEL_OFF;

    companion object {
        /** The first Android version with the notification permission (Android 13). */
        const val PERMISSION_SDK = 33

        /**
         * The access from what Android says.
         *
         * @param sdk The version of Android.
         * @param granted True when the app has the notification permission. It is always true before Android 13.
         * @param appEnabled True when the notifications of the app are on (`areNotificationsEnabled`).
         * @param channelOff True when the notification category of the reminders exists and is off.
         * @param mayAskAgain True when Android can show its question again (`shouldShowRequestPermissionRationale`).
         * @param asked True when the app asked for the permission before.
         */
        fun of(sdk: Int, granted: Boolean, appEnabled: Boolean, channelOff: Boolean, mayAskAgain: Boolean, asked: Boolean): NotificationAccess =
            when {
                sdk >= PERMISSION_SDK && !granted -> when {
                    mayAskAgain -> DENIED
                    // Android also gives "do not show the question" for a permission that the app never asked for.
                    asked -> BLOCKED
                    else -> ASK
                }
                !appEnabled -> BLOCKED
                channelOff -> CHANNEL_OFF
                else -> ALLOWED
            }
    }
}
