// Check consent on one emulator and verify offline split conflicts on two disposable emulators.
package com.cvke.fridge

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cvke.fridge.backup.BackupLog
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.household.Conflict
import com.cvke.fridge.household.SharingStatus
import com.cvke.fridge.household.hasLocalAccess
import com.cvke.fridge.inventory.BatchSplits
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.ui.FridgeUiState
import com.cvke.fridge.ui.FridgeViewModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HouseholdDeviceTest : DeviceTest() {
    private val day = CalendarDate.parse("2026-12-18")!!
    private val soup = Product("soup", "Soup", Category.MEALS, MeasureUnit.CUP, null, null)
    private val carrots = Product("carrots", "Carrots", Category.PRODUCE, MeasureUnit.PCS, null, null)
    private val pot = Batch("pot", soup.id, 6000, "fridge", day, null)

    private fun inventoryFor(product: Product, batch: Batch) = listOf(
        Change("save-" + product.id, 1, product.id, ChangeBody.ProductSaved(product)),
        Change("buy-" + product.id, 2, product.id, ChangeBody.BatchAdded(batch)),
    )

    private fun tap(tag: String) {
        waitFor(hasTestTag(tag))
        val button = rule.onNodeWithTag(tag)
        if (tag !in setOf("tab_settings", "back", "sharing_unpair_confirm")) button.performScrollTo()
        button.performClick()
    }

    @Test
    fun explainSharingBeforeAccessAndKeepBothCopiesIfTwoPhonesSplitTheSameBatch() {
        val role = InstrumentationRegistry.getArguments().getString("householdPhone")
        if (role != null) {
            require(role == "first" || role == "second")
            require(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
        }
        check(app is DeviceTestApplication)
        assertNull(runBlocking { app.householdKeys.load() })
        val before = if (role == "second") {
            inventoryFor(carrots, Batch("bag", carrots.id, 2000, "fridge", day, null))
        } else inventoryFor(soup, pot)
        val allowed = app.hasLocalAccess()
        start(before)
        try {
            tap("tab_settings")
            tap("settings_household")
            waitFor(hasTestTag("sharing_disclosure"))
            rule.onNodeWithTag("sharing_disclosure").performScrollTo().assertIsDisplayed()
            waitFor(hasText(app.getString(R.string.sharing_log)))
            waitFor(hasText(app.getString(R.string.sharing_local)))
            scenario!!.recreate()
            waitFor(hasTestTag("sharing_setup"))
            assertEquals(allowed, app.hasLocalAccess())
            assertNull(runBlocking { app.householdKeys.load() })
            if (role == null) {
                if (Build.VERSION.SDK_INT >= 37 && !allowed) {
                    dismissPermission()
                    checkRecovery()
                    scenario!!.recreate()
                    checkRecovery()
                }
                tap("back")
                waitFor(hasTestTag("settings_screen"))
                assertEquals(before, runBlocking { changeLog.read() })
            } else {
                checkBothPhones(role)
            }
        } finally {
            scenario?.close()
            scenario = null
            if (role != null) runBlocking { app.householdKeys.erase() }
        }
    }

    @RequiresApi(37)
    private fun checkRecovery() {
        waitFor(hasTestTag("sharing_denied"))
        var canAsk = false
        scenario!!.onActivity { canAsk = it.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_LOCAL_NETWORK) }
        val tag = if (canAsk) "sharing_setup" else "sharing_settings"
        waitFor(hasTestTag(tag))
        rule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        if (!canAsk) waitFor(hasText(app.getString(R.string.sharing_settings_help)))
        assertFalse(app.hasLocalAccess())
    }

    private fun dismissPermission() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val original = automation.serviceInfo.flags
        try {
            automation.serviceInfo = automation.serviceInfo.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
            fun asking() = automation.windows.any { it.root?.packageName?.toString()?.endsWith("permissioncontroller") == true }
            assertFalse(asking())
            tap("sharing_setup")
            rule.waitUntil(10_000) { asking() }
            assertTrue(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
            rule.waitUntil(10_000) { !asking() }
            waitFor(hasTestTag("sharing_denied"))
            assertFalse(app.hasLocalAccess())
            assertNull(runBlocking { app.householdKeys.load() })
        } finally {
            automation.serviceInfo = automation.serviceInfo.apply { flags = original }
        }
    }

    private fun checkBothPhones(role: String) {
        lateinit var model: FridgeViewModel
        scenario!!.onActivity { model = ViewModelProvider(it)[FridgeViewModel::class.java] }
        val sharing = model.sharing.state
        rule.waitUntil(300_000) { sharing.value.lastSync != null }
        val shared = runBlocking { BackupLog.from(changeLog.read()) }
        assertEquals(4, shared.changes.size)
        assertEquals(listOf(carrots, soup), shared.inventory.products)
        assertEquals(8000L, shared.inventory.activeBatches.sumOf { it.quantity })
        scenario!!.onActivity { model.sharing.pause() }
        rule.waitUntil(10_000) { sharing.value.status == SharingStatus.PAUSED }
        if (InstrumentationRegistry.getArguments().getString("householdCase") == "edits") {
            checkSharedEdits(model, role)
            return
        }
        scenario!!.onActivity { model.perform(InventoryAction.SplitBatch(pot, 4000, StorageArea.freezer)) }
        rule.waitUntil(10_000) {
            val ready = model.state.value as? FridgeUiState.Ready
            ready?.inventory?.batch(pot.id)?.quantity == 2000L
        }
        val offline = runBlocking { changeLog.read() }
        assertEquals(6, offline.size)
        assertEquals("pot", BatchSplits.sources(offline).values.single())
        rule.waitUntil(300_000) { sharing.value.status == SharingStatus.CONFLICT }
        assertEquals(Conflict.STOCK, sharing.value.conflict)
        waitFor(hasTestTag("sharing_recovery"))
        assertEquals(offline, runBlocking { changeLog.read() })
        tap("sharing_unpair")
        waitFor(hasTestTag("sharing_unpair_confirm"))
        runBlocking {
            withTimeout(30_000) {
                val retry = async(start = CoroutineStart.UNDISPATCHED) {
                    sharing.first { it.status == SharingStatus.SYNCING }
                    sharing.first { it.status != SharingStatus.SYNCING }
                }
                scenario!!.onActivity { model.sharing.retry() }
                retry.await()
            }
        }
        tap("sharing_unpair_confirm")
        rule.waitUntil(10_000) { sharing.value.status == SharingStatus.OFF }
        assertNull(runBlocking { app.householdKeys.load() })
        assertEquals(offline, runBlocking { changeLog.read() })
    }

    private fun checkSharedEdits(model: FridgeViewModel, role: String) {
        val first = role == "first"
        val note = "For lunch"
        fun ready() = (model.state.value as? FridgeUiState.Ready)?.inventory
        fun take(id: String, batch: String) = InventoryAction.Take(id, listOf(batch), 1000, Outcome.USED)
        scenario!!.onActivity {
            model.perform(if (first) InventoryAction.SaveProduct(carrots.copy(note = note), carrots) else take(carrots.id, "bag"))
        }
        rule.waitUntil(10_000) {
            if (first) ready()?.product(carrots.id)?.note == note else ready()?.batch("bag")?.quantity == 1000L
        }
        scenario!!.onActivity { model.perform(if (first) InventoryAction.OpenBatch(pot.id) else take(soup.id, pot.id)) }
        rule.waitUntil(10_000) {
            if (first) ready()?.batch(pot.id)?.openedDate != null else ready()?.batch(pot.id)?.quantity == 5000L
        }
        val pending = InventoryAction.Undo(listOf(runBlocking { changeLog.read().last().id }))
        rule.waitUntil(10_000) { model.notice.value?.undo == pending }
        tap("sharing_resume")
        waitFor(hasText("Undo"))
        waitFor(hasTestTag("sharing_undo_wait"))
        val until = android.os.SystemClock.elapsedRealtime() + 1500
        rule.waitUntil(5000) { android.os.SystemClock.elapsedRealtime() >= until }
        assertEquals(pending, model.notice.value?.undo)
        assertEquals(6, runBlocking { changeLog.read() }.size)
        rule.waitUntil(60_000) {
            val current = ready()
            current?.batch(pot.id)?.openedDate != null && current.batch(pot.id)?.quantity == 5000L &&
                current.product(carrots.id)?.note == note && current.batch("bag")?.quantity == 1000L
        }
        val combined = runBlocking { BackupLog.from(changeLog.read()) }
        assertEquals(8, combined.changes.size)
        assertEquals(2, combined.inventory.history.size)
        val sync = model.sharing.state
        rule.waitUntil(30_000) { sync.value.status == SharingStatus.SYNCED }
        if (first) {
            scenario!!.onActivity { model.perform(take(soup.id, pot.id)) }
            waitFor(hasText("Undo"))
            val beforeUndo = sync.value.lastSync
            rule.onNodeWithText("Undo").performClick()
            rule.waitUntil(60_000) { sync.value.status == SharingStatus.SYNCED && sync.value.lastSync != beforeUndo }
        }
        rule.waitUntil(60_000) { runBlocking { changeLog.read() }.size == 10 }
        rule.waitUntil(30_000) { sync.value.status == SharingStatus.SYNCED }
        val result = runBlocking { BackupLog.from(changeLog.read()) }
        assertEquals(combined.inventory, result.inventory)
        assertEquals(1, result.changes.count { it.body is ChangeBody.ChangeUndone })
    }
}
