// Schedule daily reminders and prepare the notifications.
package com.cvke.fridge.reminder

import androidx.annotation.VisibleForTesting
import androidx.datastore.core.DataStore
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.data.ChangeLogStore
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class TestReminderResult { SENT, NOTHING_TO_SEND, NOT_ALLOWED }

class Reminders(
    private val store: DataStore<ReminderSettings>,
    private val changeLog: ChangeLogStore,
    private val notifier: ReminderNotifier,
    private val alarm: ReminderAlarm,
    private val readFoods: suspend () -> FoodTable,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val work: CoroutineDispatcher = Dispatchers.Default,
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val mutex = Mutex()

    private var foodTable: FoodTable? = null

    val settings: Flow<ReminderSettings> = store.data.catch { failure ->
        if (failure is IOException) emit(ReminderSettingsSerializer.defaultValue) else throw failure
    }

    suspend fun setEnabled(on: Boolean) = locked {
        val instant = now()
        val zone = zone()
        val settings = update { current ->
            if (on) {
                current.copy(enabled = true, nextDate = ReminderSchedule.firstDate(instant, zone, current.time, current.last).toString())
            } else {
                current.copy(enabled = false, nextDate = null)
            }
        }
        if (on) {
            notifier.createChannel()
            setAlarm(settings, zone)
        } else {
            alarm.cancel()
            notifier.cancel()
        }
    }

    suspend fun setTime(minuteOfDay: Int) = locked {
        require(minuteOfDay in 0 until ReminderSettings.MINUTES_IN_DAY) { "The time is out of range" }
        val instant = now()
        val zone = zone()
        val settings = update { current ->
            val changed = current.copy(minuteOfDay = minuteOfDay)
            if (!current.enabled) changed else changed.copy(nextDate = ReminderSchedule.firstDate(instant, zone, changed.time, current.last).toString())
        }
        if (settings.enabled) setAlarm(settings, zone)
    }

    suspend fun setLeadDays(days: Int) {
        require(days in ReminderRules.leadDayChoices) { "The lead time is out of range" }
        locked { update { it.copy(leadDays = days) } }
    }

    suspend fun dismissOffer() {
        locked { update { it.copy(offerDismissed = true) } }
    }

    suspend fun permissionAsked() {
        locked { update { it.copy(permissionAsked = true) } }
    }

    suspend fun restore(newZone: ZoneId? = null) = locked {
        val current = read()
        if (!current.enabled) return@locked
        restoreLocked(current, now(), newZone ?: zone())
    }

    suspend fun run() = locked {
        val current = read()
        if (!current.enabled) {
            alarm.cancel()
            return@locked
        }
        val instant = now()
        val zone = zone()
        val today = ReminderSchedule.dateOf(instant, zone)
        val due = current.next?.let { !ReminderSchedule.triggerAt(it, current.time, zone).isAfter(instant) } ?: true
        if (!due || ReminderSchedule.knownLastDate(current.last, instant, zone) == today) {
            restoreLocked(current, instant, zone)
            return@locked
        }
        showOrCancel(foodsOf(readInventory(), today, current.leadDays), alert = true)
        val settings = update {
            it.copy(lastDate = today.toString(), nextDate = ReminderSchedule.dateAfterRun(today).toString())
        }
        setAlarm(settings, zone)
    }

    suspend fun inventoryChanged(inventory: Inventory) = locked {
        if (notifier.isShown()) showOrCancel(foodsOf(inventory), alert = false)
    }

    private fun showOrCancel(foods: List<ReminderFood>, alert: Boolean) {
        if (foods.isEmpty() || !notifier.show(foods, alert)) notifier.cancel()
    }

    suspend fun sendTest(): TestReminderResult = locked {
        val foods = foodsOf(readInventory())
        when {
            foods.isEmpty() -> TestReminderResult.NOTHING_TO_SEND
            notifier.show(foods, alert = true) -> TestReminderResult.SENT
            else -> TestReminderResult.NOT_ALLOWED
        }
    }

    @VisibleForTesting
    suspend fun replaceSettings(settings: ReminderSettings) = locked {
        store.updateData { settings }
        if (!settings.enabled) alarm.cancel()
        notifier.cancel()
    }

    private suspend fun <T> locked(operation: suspend () -> T): T = withContext(work) { mutex.withLock { operation() } }

    private suspend fun restoreLocked(current: ReminderSettings, instant: Instant, zone: ZoneId) {
        val last = ReminderSchedule.knownLastDate(current.last, instant, zone)
        val next = ReminderSchedule.restoredDate(current.next, instant, zone, current.time, last)
        setAlarm(update { it.copy(nextDate = next.toString(), lastDate = last?.toString()) }, zone)
    }

    private fun setAlarm(settings: ReminderSettings, zone: ZoneId) {
        val next = settings.next ?: return
        alarm.set(ReminderSchedule.triggerAt(next, settings.time, zone))
    }

    private suspend fun read(): ReminderSettings = settings.first()

    private suspend fun update(transform: (ReminderSettings) -> ReminderSettings): ReminderSettings = store.updateData(transform)

    private suspend fun readInventory(): Inventory? = readOrNull { Inventory.replay(changeLog.read()) }

    private suspend fun foodsOf(inventory: Inventory?): List<ReminderFood> =
        foodsOf(inventory, ReminderSchedule.dateOf(now(), zone()), read().leadDays)

    private suspend fun foodsOf(inventory: Inventory?, today: LocalDate, leadDays: Int): List<ReminderFood> {
        inventory ?: return emptyList()
        val date = checkNotNull(CalendarDate.of(today.year, today.monthValue, today.dayOfMonth)) { "The date is out of range" }
        return ReminderRules.foods(inventory, date, leadDays, foods())
    }

    private suspend fun foods(): FoodTable =
        foodTable ?: readOrNull { readFoods().also { foodTable = it } } ?: FoodTable(emptyList())

    private inline fun <T> readOrNull(read: () -> T): T? = try {
        read()
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
