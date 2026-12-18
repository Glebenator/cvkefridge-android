// Ignore debug requests in release builds.
package com.cvke.fridge

import android.content.Intent
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.data.ChangeLogStore

@Suppress("UNUSED_PARAMETER")
object DebugRequests {
    suspend fun apply(intent: Intent, changeLog: ChangeLogStore, today: CalendarDate): Boolean = false
}
