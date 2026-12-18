// Handle reminder alarms and system events that change the schedule.
package com.cvke.fridge.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.cvke.fridge.FridgeApplication
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action !in ACTIONS) return
        val reminders = (context.applicationContext as FridgeApplication).reminders
        val zone = intent.getStringExtra(EXTRA_TIME_ZONE)?.let(::zoneOf)
        val result = goAsync()
        reminders.scope.launch {
            try {
                withTimeoutOrNull(WORK_TIMEOUT_MILLIS) {
                    if (action == ACTION_REMIND) reminders.run() else reminders.restore(zone)
                }
            } catch (_: IOException) {
            } finally {
                result.finish()
            }
        }
    }

    private fun zoneOf(id: String): ZoneId? = runCatching { ZoneId.of(id) }.getOrNull()

    companion object {
        const val ACTION_REMIND = "com.cvke.fridge.action.REMIND"

        private val ACTIONS = setOf(
            ACTION_REMIND,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )

        private const val EXTRA_TIME_ZONE = "time-zone"

        private const val WORK_TIMEOUT_MILLIS = 8_000L
    }
}

class ReminderAlarm(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    fun set(at: Instant) {
        setReceiverOn(true)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), pendingIntent())
    }

    fun cancel() {
        alarms.cancel(pendingIntent())
        setReceiverOn(false)
    }

    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_ALARM,
        Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_REMIND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun setReceiverOn(on: Boolean) {
        val receiver = ComponentName(context, ReminderReceiver::class.java)
        val wanted = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val packages = context.packageManager
        if (packages.getComponentEnabledSetting(receiver) != wanted) {
            packages.setComponentEnabledSetting(receiver, wanted, PackageManager.DONT_KILL_APP)
        }
    }

    private companion object {
        const val REQUEST_ALARM = 1
    }
}
