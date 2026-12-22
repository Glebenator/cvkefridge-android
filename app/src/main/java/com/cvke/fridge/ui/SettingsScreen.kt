// Show the app settings and data management options.
package com.cvke.fridge.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.TestReminderButton
import com.cvke.fridge.household.SharingStatus
import com.cvke.fridge.reminder.NotificationAccess
import com.cvke.fridge.reminder.ReminderRules
import com.cvke.fridge.reminder.ReminderSchedule
import com.cvke.fridge.reminder.ReminderSettings
import com.cvke.fridge.ui.theme.Size
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: FridgeViewModel,
    insets: PaddingValues,
    onBackup: () -> Unit,
    onHousehold: () -> Unit,
) {
    val sharing by viewModel.sharing.state.collectAsStateWithLifecycle()
    val receiptNames by viewModel.receiptNames.collectAsStateWithLifecycle()
    var forgetting by rememberSaveable { mutableStateOf(false) }
    val settings = viewModel.reminderSettings.collectAsStateWithLifecycle().value
    val appearance = viewModel.appearance.collectAsStateWithLifecycle().value
    var timeDialog by rememberSaveable { mutableStateOf(false) }
    var leadDialog by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).testTag("settings_screen")) {
        TopAppBar(title = { Text(stringResource(R.string.settings), Modifier.semantics { heading() }) })
        if (settings == null || appearance == null) return@Column
        if (forgetting && receiptNames.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { forgetting = false },
                title = { Text(stringResource(R.string.receipt_forget_title)) },
                text = { Text(stringResource(R.string.receipt_forget_body)) },
                confirmButton = {
                    TextButton({ forgetting = false; viewModel.forgetReceiptNames() }, Modifier.testTag("receipt_forget")) {
                        Text(stringResource(R.string.receipt_forget_action))
                    }
                },
                dismissButton = {
                    TextButton({ forgetting = false }) { Text(stringResource(R.string.action_cancel)) }
                },
            )
        }
        if (timeDialog) {
            TimeDialog(settings.minuteOfDay, onConfirm = { viewModel.setReminderTime(it); timeDialog = false }, onDismiss = { timeDialog = false })
        }
        if (leadDialog) {
            LeadDialog(settings.leadDays, onSelect = { viewModel.setReminderLeadDays(it); leadDialog = false }, onDismiss = { leadDialog = false })
        }
        Box(
            Modifier.fillMaxSize().padding(insets.horizontalPadding()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = Size.contentMax)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp, bottom = Size.addButtonsClearance),
            ) {
                SectionTitle(stringResource(R.string.settings_reminders))
                NotificationAccessHost(
                    asked = settings.permissionAsked,
                    onAsked = viewModel::notificationPermissionAsked,
                    onTurnOn = { viewModel.setRemindersOn(true) },
                    onNotAllowed = {},
                ) { access, turnOn, fix ->
                    SwitchItem(
                        title = stringResource(R.string.reminders_switch),
                        body = stringResource(R.string.reminders_switch_body),
                        checked = settings.enabled,
                        onChange = { on -> if (on) turnOn() else viewModel.setRemindersOn(false) },
                        tag = "reminders_switch",
                    )
                    if (settings.enabled) {
                        if (access != NotificationAccess.ALLOWED) AccessProblem(access, fix, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                        SettingItem(stringResource(R.string.reminders_time), timeText(settings.time), "reminders_time") { timeDialog = true }
                        SettingItem(stringResource(R.string.reminders_lead), leadText(settings.leadDays), "reminders_lead") { leadDialog = true }
                        if (access == NotificationAccess.ALLOWED) NextReminder(settings, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                        TestReminderButton(viewModel::sendTestReminder, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SectionTitle(stringResource(R.string.settings_appearance), Modifier.padding(top = 16.dp))
                    SwitchItem(
                        title = stringResource(R.string.wallpaper_colours),
                        body = stringResource(R.string.wallpaper_colours_body),
                        checked = appearance.wallpaperColours,
                        onChange = viewModel::setWallpaperColours,
                        tag = "wallpaper_colours_switch",
                    )
                }
                SectionTitle(stringResource(R.string.settings_data), Modifier.padding(top = 16.dp))
                ListItem(
                    headlineContent = { Text(stringResource(R.string.sharing_title)) },
                    supportingContent = {
                        Text(stringResource(if (sharing.status == SharingStatus.OFF) R.string.sharing_off_summary else sharing.label()))
                    },
                    trailingContent = { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null) },
                    modifier = Modifier.clickable(role = Role.Button, onClick = onHousehold).testTag("settings_household"),
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.backup_title)) },
                    supportingContent = { Text(stringResource(R.string.backup_setting_body)) },
                    trailingContent = { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null) },
                    modifier = Modifier.clickable(role = Role.Button, onClick = onBackup).testTag("settings_backup"),
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                if (receiptNames.isNotEmpty()) {
                    SettingItem(
                        stringResource(R.string.receipt_forget), stringResource(R.string.receipt_forget_summary),
                        "settings_receipt_names",
                    ) { forgetting = true }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun SwitchItem(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit, tag: String) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange).testTag(tag),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun SettingItem(title: String, value: String, tag: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(value) },
        modifier = Modifier.clickable(onClick = onClick).testTag(tag),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun AccessProblem(access: NotificationAccess, onFix: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val text = when (access) {
        NotificationAccess.ASK, NotificationAccess.DENIED -> R.string.notifications_denied_status
        NotificationAccess.BLOCKED -> R.string.notifications_blocked_status
        NotificationAccess.CHANNEL_OFF -> R.string.notifications_channel_off_status
        NotificationAccess.ALLOWED -> return
    }
    val action = if (access == NotificationAccess.ASK || access == NotificationAccess.DENIED) R.string.action_allow_notifications else R.string.camera_open_settings
    Card(
        modifier.fillMaxWidth().testTag("notification_access_problem"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(scheme.errorContainer, scheme.onErrorContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(painterResource(R.drawable.ic_bell_off), contentDescription = null)
                Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = onFix,
                modifier = Modifier.align(Alignment.End).testTag("notification_access_fix"),
                colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError),
            ) { Text(stringResource(action)) }
        }
    }
}

@Composable
private fun NextReminder(settings: ReminderSettings, modifier: Modifier = Modifier) {
    var now by remember { mutableStateOf(Instant.now()) }
    LifecycleResumeEffect(Unit) {
        now = Instant.now()
        onPauseOrDispose {}
    }
    val zone = ZoneId.systemDefault()
    val today = ReminderSchedule.dateOf(now, zone)
    val date = ReminderSchedule.restoredDate(settings.next, now, zone, settings.time, settings.last)
    val time = timeText(settings.time)
    val text = when (date) {
        today -> stringResource(R.string.reminders_next_today, time)
        today.plusDays(1) -> stringResource(R.string.reminders_next_tomorrow, time)
        else -> stringResource(R.string.reminders_next_date, dateText(date), time)
    }
    Column(modifier.semantics(mergeDescendants = true) {}.testTag("reminders_next"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.reminders_next_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(minuteOfDay: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initialHour = minuteOfDay / 60, initialMinute = minuteOfDay % 60)
    val short = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < SHORT_SCREEN
    var keyboard by rememberSaveable { mutableStateOf(short) }
    TimePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }, Modifier.testTag("time_confirm")) {
                Text(stringResource(R.string.action_ok))
            }
        },
        title = { Text(stringResource(R.string.reminders_time_title)) },
        modifier = Modifier.testTag("time_dialog"),
        modeToggleButton = {
            IconButton(onClick = { keyboard = !keyboard }, Modifier.testTag("time_mode")) {
                Icon(
                    painterResource(if (keyboard) R.drawable.ic_clock else R.drawable.ic_keyboard),
                    contentDescription = stringResource(if (keyboard) R.string.time_input_clock else R.string.time_input_keyboard),
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        if (keyboard) TimeInput(state) else TimePicker(state)
    }
}

@Composable
private fun LeadDialog(selected: Int, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("lead_dialog"),
        title = { Text(stringResource(R.string.reminders_lead)) },
        text = {
            RadioOptionList(
                options = ReminderRules.leadDayChoices,
                selected = selected,
                optionLabel = { leadText(it) },
                optionTag = { days -> "lead_$days" },
                onSelect = onSelect,
            )
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private val SHORT_SCREEN = 520.dp
