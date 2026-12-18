// Store the reminder preferences and schedule on this phone.
package com.cvke.fridge.reminder

import androidx.datastore.core.Serializer
import com.cvke.fridge.settings.JsonSerializer
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.Serializable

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
    val time: LocalTime
        get() = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)

    val next: LocalDate?
        get() = nextDate.toDate()

    val last: LocalDate?
        get() = lastDate.toDate()

    fun normalized(): ReminderSettings = copy(
        minuteOfDay = minuteOfDay.takeIf { it in 0 until MINUTES_IN_DAY } ?: DEFAULT_MINUTE_OF_DAY,
        leadDays = leadDays.takeIf { it in ReminderRules.leadDayChoices } ?: ReminderRules.DEFAULT_LEAD_DAYS,
        nextDate = nextDate?.takeIf { it.toDate() != null },
        lastDate = lastDate?.takeIf { it.toDate() != null },
    )

    companion object {
        const val DEFAULT_MINUTE_OF_DAY = 9 * 60
        const val MINUTES_IN_DAY = 24 * 60

        private fun String?.toDate(): LocalDate? = this?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    }
}

object ReminderSettingsSerializer : Serializer<ReminderSettings> by
    JsonSerializer(ReminderSettings(), ReminderSettings.serializer(), "reminder", ReminderSettings::normalized)
