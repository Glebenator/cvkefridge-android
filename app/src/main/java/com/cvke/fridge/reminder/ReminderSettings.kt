package com.cvke.fridge.reminder

import androidx.datastore.core.Serializer
import com.cvke.fridge.settings.JsonSerializer
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.Serializable

/**
 * The reminder settings of the person, and the state of the schedule. The app keeps them in one small file with
 * DataStore (see [ReminderSettingsSerializer]).
 *
 * @property enabled True when the person turned reminders on.
 * @property minuteOfDay The time of the reminder, in minutes after midnight on the clock of the device.
 * @property leadDays The days before the expiry date from which a batch is in the reminder (see [ReminderRules]).
 * @property offerDismissed True when the person closed the offer of reminders on Home, or did not allow notifications
 *   from it. Home does not show the offer again. The settings screen always has the switch.
 * @property permissionAsked True after the app asked Android for the notification permission one time. With
 *   "Android does not show the question" from Android, the app can then tell a permission that is blocked from a
 *   permission that the app did not ask for.
 * @property nextDate The date of the next reminder, in the form `YYYY-MM-DD`, or null when reminders are off.
 * @property lastDate The date on which the last reminder ran, or null. The reminder of a date runs one time only.
 */
@Serializable
data class ReminderSettings(
    val enabled: Boolean = false,
    val minuteOfDay: Int = DEFAULT_MINUTE_OF_DAY,
    val leadDays: Int = ReminderRules.DEFAULT_LEAD_DAYS,
    val offerDismissed: Boolean = false,
    val permissionAsked: Boolean = false,
    val nextDate: String? = null,
    val lastDate: String? = null,
) {
    /** The time of the reminder on the clock of the device. */
    val time: LocalTime
        get() = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)

    val next: LocalDate?
        get() = nextDate.toDate()

    val last: LocalDate?
        get() = lastDate.toDate()

    /** The same settings with each value in its range. A value from an older or a damaged file can be out of range. */
    fun normalized(): ReminderSettings = copy(
        minuteOfDay = minuteOfDay.takeIf { it in 0 until MINUTES_IN_DAY } ?: DEFAULT_MINUTE_OF_DAY,
        leadDays = leadDays.takeIf { it in ReminderRules.leadDayChoices } ?: ReminderRules.DEFAULT_LEAD_DAYS,
        nextDate = nextDate?.takeIf { it.toDate() != null },
        lastDate = lastDate?.takeIf { it.toDate() != null },
    )

    companion object {
        /** 09:00, before the day of most people starts. */
        const val DEFAULT_MINUTE_OF_DAY = 9 * 60
        const val MINUTES_IN_DAY = 24 * 60

        private fun String?.toDate(): LocalDate? = this?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    }
}

object ReminderSettingsSerializer : Serializer<ReminderSettings> by
    JsonSerializer(ReminderSettings(), ReminderSettings.serializer(), "reminder", ReminderSettings::normalized)
