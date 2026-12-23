// Check widget rendering and navigation against the real inventory and activity.
package com.cvke.fridge

import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.test.core.app.ActivityScenario
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Product
import com.cvke.fridge.ui.InventoryContent
import com.cvke.fridge.widget.AttentionWidget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AttentionWidgetDeviceTest : DeviceTest() {
    @Test
    fun widgetOpensDifferentFoodsOnColdAndWarmStarts() {
        val changes = SampleInventory.changes(today())
        val content = runBlocking {
            changeLog.replace(changes)
            InventoryContent.of(Inventory.replay(changes), today(), app.readFoodTable())
        }
        scenario = ActivityScenario.launch(EntryPoint.Food(content.attention.first().productId).intent(app))
        waitFor(hasTestTag("food_header"))
        waitFor(hasText("Chicken thighs"))
        scenario!!.onActivity { activity ->
            val view = AttentionWidget.render(activity, content, 220, false).apply(activity, FrameLayout(activity))
            val rows = view.findViewById<LinearLayout>(R.id.widget_rows)
            assertEquals(3, rows.childCount)
            assertEquals("Est. · Expires today", rows.getChildAt(1).findViewById<TextView>(R.id.widget_date).text.toString())
            rows.getChildAt(1).performClick()
        }
        waitFor(hasTestTag("food_header"))
        waitFor(hasText("Baby spinach"))
    }

    @Test
    fun twoDatesForOneFoodGiveOneWidgetEntryWithTheEarliestDate() {
        val food = Product("p", "Peas", Category.PRODUCE, MeasureUnit.G, null, null)
        val date = ExpiryDate(today(), ExpirySource.PRINTED)
        val pack = Batch("a", food.id, 100000, "fridge", today(), date)
        val changes = listOf(
            ChangeBody.ProductSaved(food),
            ChangeBody.BatchAdded(pack.copy(id = "b", expiry = date.copy(date = today().plusDays(1)!!))),
            ChangeBody.BatchAdded(pack),
        ).mapIndexed { i, body -> Change("item-$i", i.toLong(), "test", body) }
        start(changes)
        waitFor(hasText("Show in My Fridge"))
        val content = runBlocking { InventoryContent.of(inventory(), today(), app.readFoodTable()) }
        scenario!!.onActivity { activity ->
            val view = AttentionWidget.render(activity, content, 220, false).apply(activity, FrameLayout(activity))
            assertEquals("Needs attention · 1", view.findViewById<TextView>(R.id.widget_heading).text.toString())
            val rows = view.findViewById<LinearLayout>(R.id.widget_rows)
            assertEquals(1, rows.childCount)
            assertEquals("Expires today", rows.getChildAt(0).findViewById<TextView>(R.id.widget_date).text.toString())
        }
    }

    @Test
    fun noStockAndReadFailureHaveDifferentActions() {
        start(emptyList())
        val empty = runBlocking { InventoryContent.of(inventory(), today(), app.readFoodTable()) }
        scenario!!.onActivity { activity ->
            fun message(content: InventoryContent?): String {
                val view = AttentionWidget.render(activity, content, 110, true).apply(activity, FrameLayout(activity))
                return view.findViewById<TextView>(R.id.widget_name).text.toString()
            }
            assertEquals("Add food", message(empty))
            assertEquals("Open the app to check your inventory", message(null))
        }
    }
}
