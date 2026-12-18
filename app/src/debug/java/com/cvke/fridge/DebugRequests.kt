// Read requests that the debug build accepts when the activity starts.
package com.cvke.fridge

import android.content.Intent
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.data.ChangeLogStore

object DebugRequests {
    private const val EXTRA = "inventory"

    suspend fun apply(intent: Intent, changeLog: ChangeLogStore, today: CalendarDate): Boolean {
        when (intent.getStringExtra(EXTRA)) {
            "sample" -> changeLog.replace(SampleInventory.changes(today))
            "empty" -> changeLog.replace(emptyList())
            else -> return false
        }
        intent.removeExtra(EXTRA)
        return true
    }
}
