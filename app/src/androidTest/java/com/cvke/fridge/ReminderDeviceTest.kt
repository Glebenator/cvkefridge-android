// Check reminder settings and navigation from notifications.
package com.cvke.fridge

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Notification
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.reminder.ReminderNotifier
import com.cvke.fridge.reminder.ReminderSchedule
import com.cvke.fridge.reminder.ReminderSettings
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runners.MethodSorters

@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ReminderDeviceTest : DeviceTest() {
    private val automation get() = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val notifications get() = app.getSystemService(NotificationManager::class.java)

    private fun granted() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) automation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun settings(): ReminderSettings = runBlocking { app.reminders.settings.first() }

    private fun replaceSettings(settings: ReminderSettings) = runBlocking { app.reminders.replaceSettings(settings) }

    private fun reminder(): StatusBarNotification? = notifications.activeNotifications.firstOrNull { it.id == ReminderNotifier.NOTIFICATION_ID }

    private fun windowPackages(): List<String> = automation.windows.mapNotNull { it.root?.packageName?.toString() }

    private fun waitForWindowOf(packageName: (String) -> Boolean) {
        var lastBack = 0L
        rule.waitUntil(TIMEOUT_MILLIS) {
            val packages = windowPackages()
            if (SYSTEM_PACKAGE in packages && SystemClock.uptimeMillis() - lastBack > 1_000) {
                automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                lastBack = SystemClock.uptimeMillis()
            }
            packages.any(packageName)
        }
    }

    private fun closeWindowOf(packageName: (String) -> Boolean) {
        repeat(BACK_ATTEMPTS) {
            if (windowPackages().none(packageName)) return
            assertTrue(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
            runCatching { rule.waitUntil(TIMEOUT_MILLIS / BACK_ATTEMPTS) { windowPackages().none(packageName) } }
        }
        assertTrue("A window of Android stays open", windowPackages().none(packageName))
    }

    private fun String.isQuestionOfAndroid() = endsWith("permissioncontroller")

    private fun String.isSettingsOfAndroid() = this == "com.android.settings"

    @Before
    fun resetReminders() {
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        replaceSettings(ReminderSettings())
    }

    @After
    fun removeReminders() {
        replaceSettings(ReminderSettings())
        notifications.cancelAll()
    }

    @Test
    fun notificationPermissionIsExplainedBeforeAndroidAsksAndTheSettingsCanTurnItOn() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        if (needsPermission) assertFalse("Remove the debug app from the device before the device tests", granted())
        start(SampleInventory.changes(today()))

        waitFor(hasTestTag("reminder_offer"))
        rule.onNodeWithTag("reminder_offer").performScrollTo().assertIsDisplayed()
        assertTrue(windowPackages().none { it.isQuestionOfAndroid() })
        rule.onNodeWithTag("reminder_offer_turn_on").performClick()

        if (needsPermission) {
            rule.onNodeWithTag("notifications_explain").assertIsDisplayed()
            rule.onNodeWithTag("notifications_continue").performClick()
            waitForWindowOf { it.isQuestionOfAndroid() }
            rule.waitUntil(TIMEOUT_MILLIS) { settings().permissionAsked }
            closeWindowOf { it.isQuestionOfAndroid() }
        }
        waitUntilGone(hasTestTag("reminder_offer"))
        if (needsPermission) {
            assertFalse(settings().enabled)
            assertTrue(settings().offerDismissed)
        } else {
            rule.onNodeWithTag("notifications_explain").assertDoesNotExist()
            assertTrue(windowPackages().none { it.isQuestionOfAndroid() })
            assertFalse(settings().permissionAsked)
            assertTrue(settings().enabled)
        }

        rule.onNodeWithTag("tab_settings").performClick()
        waitFor(hasTestTag("settings_screen"))
        if (needsPermission) {
            rule.onNodeWithTag("reminders_switch").assertIsOff().performClick()
            rule.onNodeWithTag("notifications_off").assertIsDisplayed()
            rule.onNodeWithTag("notifications_open_settings").performClick()
            waitForWindowOf { it.isSettingsOfAndroid() }
            allowNotifications()
            closeWindowOf { it.isSettingsOfAndroid() }
        }

        waitFor(hasTestTag("reminders_switch") and isOn())
        assertTrue(settings().enabled)
        rule.onNodeWithTag("reminders_next").assertIsDisplayed()
        rule.onAllNodesWithTag("notification_access_problem").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
    }

    @Test
    fun reminderWorkPostsOneNotificationForFoodAndNoneForNoFood() {
        allowNotifications()
        val now = Instant.now()
        val today = ReminderSchedule.dateOf(now, ZoneId.systemDefault())
        val due = ReminderSettings(enabled = true, minuteOfDay = 0, nextDate = today.toString())

        replaceSettings(due)
        runBlocking { changeLog.replace(SampleInventory.changes(today())) }
        runBlocking { app.reminders.run() }
        rule.waitUntil(TIMEOUT_MILLIS) { reminder() != null }
        val posted = checkNotNull(reminder())
        assertEquals(1, notifications.activeNotifications.count { it.packageName == app.packageName })
        val notification = posted.notification
        assertEquals(ReminderNotifier.CHANNEL_ID, notification.channelId)
        assertEquals("4 items need attention", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Chicken thighs, Baby spinach and 2 more", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(
            listOf(
                "Expired yesterday, estimated: Chicken thighs",
                "Expires today, estimated: Baby spinach",
                "Use by tomorrow: Whole milk",
                "Expires in 2 days: Greek yoghurt",
            ),
            notification.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map(CharSequence::toString),
        )
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertTrue(notification.contentIntent.isImmutable)
            assertTrue(notification.contentIntent.isActivity)
        }
        assertEquals(today.toString(), settings().lastDate)
        assertEquals(today.plusDays(1).toString(), settings().nextDate)

        runBlocking { app.reminders.inventoryChanged(Inventory.replay(emptyList())) }
        rule.waitUntil(TIMEOUT_MILLIS) { reminder() == null }

        replaceSettings(due)
        runBlocking { changeLog.replace(emptyList()) }
        runBlocking { app.reminders.run() }
        assertEquals(today.toString(), settings().lastDate)
        assertEquals(null, reminder())
    }

    @Test
    fun reminderTapOpensMyFridgeWithTheFreshnessFiltersAtAStartAndWhenTheAppIsOpen() {
        allowNotifications()
        start(SampleInventory.changes(today()), ReminderNotifier.showAttentionIntent(app))
        waitFor(hasTestTag("my_fridge_screen"))
        rule.onNodeWithTag("area_all").assertIsSelected()
        rule.onNodeWithTag("filter_expiring").assertIsSelected()
        rule.onNodeWithTag("filter_expired").assertIsSelected()

        rule.onNodeWithTag("filter_expired").performClick().assertIsNotSelected()
        rule.onNodeWithTag("tab_settings").performClick()
        waitFor(hasTestTag("settings_screen"))
        runBlocking { app.reminders.sendTest() }
        rule.waitUntil(TIMEOUT_MILLIS) { reminder() != null }
        val notification = checkNotNull(reminder()).notification
        assertEquals(listOf("Review Chicken thighs", "Reminder settings"), notification.actions.map { it.title.toString() })
        assertTrue(notification.publicVersion.actions.isNullOrEmpty())
        notification.actions.first().actionIntent.send()
        waitFor(hasTestTag("food_header"))
        waitFor(hasText("Chicken thighs"))
        notification.actions.last().actionIntent.send()
        waitFor(hasTestTag("settings_screen"))
        notification.contentIntent.send()
        waitFor(hasTestTag("my_fridge_screen"))
        rule.onNodeWithTag("filter_expiring").assertIsSelected()
        rule.onNodeWithTag("filter_expired").assertIsSelected()
        assertTrue(rule.onAllNodesWithTag("settings_screen").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun restoreClearsAnObsoleteNotificationAndKeepsTheSchedule() {
        allowNotifications()
        val empty = TestBackupFiles.newDocument(app)
        try {
            runBlocking {
                changeLog.replace(emptyList())
                app.backup.save(empty, null)
            }
            start(SampleInventory.changes(today()))
            runBlocking {
                app.reminders.setTime(625)
                app.reminders.setEnabled(true)
                app.reminders.sendTest()
            }
            rule.waitUntil(TIMEOUT_MILLIS) { reminder() != null }
            val before = settings()
            assertTrue(before.enabled)
            TestBackupFiles.open.uri = empty
            rule.onNodeWithTag("tab_settings").performClick()
            waitFor(hasTestTag("settings_backup"))
            rule.onNodeWithTag("settings_backup").performScrollTo().performClick()
            waitFor(hasTestTag("backup_choose"))
            rule.onNodeWithTag("backup_choose").performScrollTo().performClick()
            waitFor(hasTestTag("backup_preview"))
            rule.onNodeWithTag("backup_restore").performScrollTo().performClick()
            val warning = hasText(app.getString(R.string.backup_clear_body))
            waitFor(warning)
            rule.onNode(warning).assertIsDisplayed()
            rule.onNodeWithTag("backup_confirm").performClick()
            waitFor(hasText(app.getString(R.string.backup_restored)))
            rule.waitUntil(TIMEOUT_MILLIS) { reminder() == null }
            assertTrue(inventory().products.isEmpty())
            assertEquals(before, settings())
            assertTrue(granted())
        } finally {
            TestBackupFiles.open.uri = null
            app.contentResolver.delete(empty, null, null)
        }
    }

    @Test
    fun settingsChangeAndStayAfterARestartOfTheApp() {
        allowNotifications()
        start(SampleInventory.changes(today()))
        rule.onNodeWithTag("tab_settings").performClick()
        waitFor(hasTestTag("settings_screen"))
        rule.onNodeWithTag("reminders_switch").assertIsOff().performClick()
        waitFor(hasTestTag("reminders_switch") and isOn())

        rule.onNodeWithTag("reminders_lead").assertIsDisplayed().performClick()
        rule.onNodeWithTag("lead_dialog").assertIsDisplayed()
        rule.onNodeWithTag("lead_1").performClick()
        waitFor(hasTestTag("reminders_lead") and hasText("1 day before the expiry date"))

        rule.onNodeWithTag("reminders_time").performClick()
        rule.onNodeWithTag("time_dialog").assertIsDisplayed()
        rule.onNodeWithTag("time_mode").performClick()
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement("7")
        fields[1].performTextReplacement("30")
        rule.onNodeWithTag("time_confirm").performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { settings().minuteOfDay == 7 * 60 + 30 }

        scenario?.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor(hasTestTag("add_food"))
        rule.onNodeWithTag("tab_settings").performClick()
        waitFor(hasTestTag("settings_screen"))
        rule.onNodeWithTag("reminders_switch").assertIsOn()
        rule.onNode(hasTestTag("reminders_lead") and hasText("1 day before the expiry date")).assertIsDisplayed()
        assertEquals(1, settings().leadDays)
        assertEquals(true, settings().nextDate != null)

        rule.onNodeWithTag("reminders_switch").performClick()
        waitFor(hasTestTag("reminders_switch") and isOff())
        assertFalse(settings().enabled)
        assertEquals(null, settings().nextDate)
        assertTrue(rule.onAllNodesWithTag("reminders_time").fetchSemanticsNodes().isEmpty())
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
        const val BACK_ATTEMPTS = 3

        const val SYSTEM_PACKAGE = "android"
    }
}
