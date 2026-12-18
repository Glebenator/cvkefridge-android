// Prepare the local inventory and run tests on the app screens.
package com.cvke.fridge

import android.content.Intent
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.Inventory
import java.io.File
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule

abstract class DeviceTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    protected val app: FridgeApplication get() = ApplicationProvider.getApplicationContext()
    protected val changeLog get() = app.changeLog
    protected var scenario: ActivityScenario<MainActivity>? = null

    protected fun start(changes: List<Change>, intent: Intent? = null) {
        runBlocking { changeLog.replace(changes) }
        File(app.filesDir, "product-lookups.json").delete()
        scenario = if (intent == null) ActivityScenario.launch(MainActivity::class.java) else ActivityScenario.launch(intent)
        waitFor(hasTestTag("add_food"))
    }

    protected fun today(): CalendarDate {
        val now = System.currentTimeMillis()
        return checkNotNull(CalendarDate.ofInstant(now, TimeZone.getDefault().getOffset(now) / 1000))
    }

    protected fun inventory(): Inventory = runBlocking { Inventory.replay(changeLog.read()) }

    protected fun waitFor(matcher: SemanticsMatcher) {
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(matcher).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    protected fun waitUntilGone(matcher: SemanticsMatcher) {
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }
    }

    @After
    fun close() {
        scenario?.close()
        runBlocking { changeLog.replace(emptyList()) }
        FakeServer.reset()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
    }
}
