// Check notification access and help the person enable reminders.
package com.cvke.fridge.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.cvke.fridge.R
import com.cvke.fridge.reminder.NotificationAccess
import com.cvke.fridge.reminder.ReminderNotifier

private data class AndroidNotifications(val granted: Boolean, val appEnabled: Boolean, val channelOff: Boolean, val mayAskAgain: Boolean)

private enum class TurnOnStep { NONE, EXPLAIN, OPEN_SETTINGS }

@Composable
fun NotificationAccessHost(
    asked: Boolean,
    onAsked: () -> Unit,
    onTurnOn: () -> Unit,
    onNotAllowed: () -> Unit,
    content: @Composable (access: NotificationAccess, turnOn: () -> Unit, fix: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val notifier = remember(context) { ReminderNotifier(context.applicationContext) }
    fun read() = AndroidNotifications(
        granted = notifier.hasPermission(),
        appEnabled = notifier.appEnabled(),
        channelOff = notifier.channelOff(),
        mayAskAgain = Build.VERSION.SDK_INT >= NotificationAccess.PERMISSION_SDK &&
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true,
    )
    var android by remember { mutableStateOf(read()) }
    val access = NotificationAccess.of(Build.VERSION.SDK_INT, android.granted, android.appEnabled, android.channelOff, android.mayAskAgain, asked)
    var step by rememberSaveable { mutableStateOf(TurnOnStep.NONE) }
    var inSettings by rememberSaveable { mutableStateOf(false) }
    val turnOnNow by rememberUpdatedState(onTurnOn)
    val notAllowed by rememberUpdatedState(onNotAllowed)

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        android = read()
        if (allowed) turnOnNow() else notAllowed()
    }
    LifecycleResumeEffect(Unit) {
        android = read()
        if (inSettings) {
            inSettings = false
            if (android.granted && android.appEnabled && !android.channelOff) turnOnNow()
        }
        onPauseOrDispose {}
    }

    fun ask() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        onAsked()
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val turnOn = {
        when (access) {
            NotificationAccess.ALLOWED -> onTurnOn()
            NotificationAccess.ASK, NotificationAccess.DENIED -> step = TurnOnStep.EXPLAIN
            NotificationAccess.BLOCKED, NotificationAccess.CHANNEL_OFF -> step = TurnOnStep.OPEN_SETTINGS
        }
    }
    val fix = {
        when (access) {
            NotificationAccess.ASK, NotificationAccess.DENIED -> ask()
            NotificationAccess.BLOCKED, NotificationAccess.CHANNEL_OFF -> openNotificationSettings(context, access)
            NotificationAccess.ALLOWED -> Unit
        }
    }

    when (step) {
        TurnOnStep.EXPLAIN -> PermissionDialog(
            tag = "notifications_explain",
            icon = R.drawable.ic_bell,
            title = R.string.notifications_ask_title,
            body = R.string.notifications_ask_body,
            confirmTag = "notifications_continue",
            confirmLabel = R.string.action_continue,
            dismissLabel = R.string.action_not_now,
            onDismiss = { step = TurnOnStep.NONE },
            onConfirm = { ask() },
        )
        TurnOnStep.OPEN_SETTINGS -> PermissionDialog(
            tag = "notifications_off",
            icon = R.drawable.ic_bell_off,
            title = R.string.notifications_off_title,
            body = if (access == NotificationAccess.CHANNEL_OFF) R.string.notifications_channel_off_body else R.string.notifications_blocked_body,
            confirmTag = "notifications_open_settings",
            confirmLabel = R.string.camera_open_settings,
            dismissLabel = R.string.action_cancel,
            onDismiss = { step = TurnOnStep.NONE },
            onConfirm = {
                inSettings = true
                openNotificationSettings(context, access)
            },
        )
        TurnOnStep.NONE -> Unit
    }
    content(access, turnOn, fix)
}

private fun openNotificationSettings(context: Context, access: NotificationAccess) {
    val intent = if (access == NotificationAccess.CHANNEL_OFF) {
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, ReminderNotifier.CHANNEL_ID)
    } else {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    }.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        openAppSettings(context)
    }
}
