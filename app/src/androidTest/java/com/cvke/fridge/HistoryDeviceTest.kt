// Check the history screen after stock changes.
package com.cvke.fridge

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.Product
import com.cvke.fridge.photo.PhotoStore
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryDeviceTest : DeviceTest() {
    private fun log(vararg bodies: ChangeBody): List<Change> =
        bodies.mapIndexed { index, body -> Change("t-change-${index + 1}", at = index.toLong(), origin = "test", body = body) }

    private fun product(id: String, name: String, unit: MeasureUnit, foodId: String? = null) =
        ChangeBody.ProductSaved(Product(id, name, Category.DAIRY, unit, null, foodId))

    private fun batch(id: String, product: String, quantity: Long, area: String, added: Int) =
        ChangeBody.BatchAdded(Batch(id, product, quantity, area, checkNotNull(today().plusDays(-added)), null))

    private val photos: File get() = File(app.filesDir, "photos")

    @Test
    fun usedAndThrownAwayFoodIsInHistoryWithItsOutcome() {
        start(
            log(
                product("t-milk", "Milk", MeasureUnit.L),
                product("t-cheese", "Cheese", MeasureUnit.G),
                batch("t-milk-1", "t-milk", 2_000, "fridge", added = 2),
                batch("t-cheese-1", "t-cheese", 200_000, "fridge", added = 2),
            ),
        )
        rule.onNodeWithTag("tab_history").performClick()
        waitFor(hasTestTag("history_empty"))
        rule.onNodeWithText("Nothing used or thrown away yet").assertIsDisplayed()

        rule.onNodeWithTag("tab_my_fridge").performClick()
        waitFor(hasTestTag("my_fridge_screen"))
        rule.onNodeWithTag("my_fridge_screen").performScrollToNode(hasTestTag("food_t-milk/fridge"))
        rule.onNodeWithTag("food_t-milk/fridge").performScrollTo().performTouchInput { swipeRight() }
        waitFor(hasTestTag("take_dialog"))
        assertTrue(inventory().history.isEmpty())
        rule.onNodeWithTag("take_confirm").performClick()
        waitFor(hasText("2 l of Milk used"))
        waitUntilGone(hasTestTag("food_t-milk/fridge"))
        waitFor(hasTestTag("food_t-cheese/fridge") and isEnabled())
        rule.onNodeWithTag("food_t-cheese/fridge").performTouchInput {
            swipe(start = Offset(centerX, top + EDGE_PIXELS), end = Offset(left, top + EDGE_PIXELS))
        }
        waitFor(hasTestTag("take_dialog"))
        assertEquals(1, inventory().history.size)
        rule.onNodeWithTag("take_confirm").performClick()
        waitFor(hasText("200 g of Cheese thrown away"))
        val history = inventory().history
        val milk = history.single { it.productId == "t-milk" }.changeId
        val cheese = history.single { it.productId == "t-cheese" }.changeId

        rule.onNodeWithTag("tab_history").performClick()
        waitFor(hasTestTag("history_summary"))
        rule.onNode(hasTestTag("summary_used") and hasText("1") and hasText("item used")).assertIsDisplayed()
        rule.onNode(hasTestTag("summary_thrown_away") and hasText("1") and hasText("item thrown away")).assertIsDisplayed()
        rule.onNodeWithTag("most_thrown_away_t-cheese").assertIsDisplayed()

        val list = rule.onNodeWithTag("history_screen")
        list.performScrollToNode(hasTestTag("history_day_${today().text}") and hasText("Today"))
        list.performScrollToNode(hasTestTag("history_$milk") and hasContentDescription("Milk, 2 l, Used, Today"))
        list.performScrollToNode(hasTestTag("history_$cheese") and hasContentDescription("Cheese, 200 g, Thrown away, Today"))

        rule.onNodeWithTag("history_filter_used").performClick()
        waitUntilGone(hasTestTag("history_$cheese"))
        list.performScrollToNode(hasTestTag("history_$milk"))
        rule.onNodeWithTag("history_filter_thrown_away").performClick()
        waitUntilGone(hasTestTag("history_$milk"))
        list.performScrollToNode(hasTestTag("history_$cheese"))
        rule.onNodeWithTag("history_filter_all").performClick()
        list.performScrollToNode(hasTestTag("history_$milk"))

        rule.onNodeWithTag("history_$milk").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(hasTestTag("food_screen"))
        rule.onNodeWithTag("no_batches").assertIsDisplayed()
        rule.onNodeWithTag("food_list").performScrollToNode(hasTestTag("food_history_$milk"))
    }

    @Test
    fun addAgainFromAHistoryEntrySavesANewBatchOfTheSameProduct() {
        start(
            log(
                product("t-yoghurt", "Yoghurt", MeasureUnit.PCS, foodId = "fk-33"),
                batch("t-yoghurt-1", "t-yoghurt", 4_000, "fridge", added = 20),
                batch("t-yoghurt-2", "t-yoghurt", 4_000, "freezer", added = 10),
                ChangeBody.BatchUsed("t-yoghurt-1", 4_000, checkNotNull(today().plusDays(-18))),
                ChangeBody.BatchThrownAway("t-yoghurt-2", 4_000, checkNotNull(today().plusDays(-2))),
            ),
        )
        val entry = inventory().history.single { it.outcome == Outcome.THROWN_AWAY }.changeId
        rule.onNodeWithTag("tab_history").performClick()
        waitFor(hasTestTag("history_screen"))
        rule.onNodeWithTag("history_screen").performScrollToNode(hasTestTag("add_again_$entry"))
        rule.onNodeWithTag("add_again_$entry").performClick()

        waitFor(hasTestTag("add_food_screen"))
        waitFor(hasTestTag("field_name"))
        rule.onNodeWithTag("field_name").assertTextContains("Yoghurt")
        rule.onNodeWithTag("name_existing", useUnmergedTree = true).assertTextContains("You had this food before", substring = true)
        rule.onNodeWithTag("field_quantity").assertTextContains("4")
        rule.onNodeWithTag("field_storage_area").assertTextContains("Freezer")
        rule.onNodeWithTag("field_expiry").assertTextContains("estimated", substring = true)
        rule.onNodeWithTag("save").performClick()

        waitFor(hasTestTag("history_screen"))
        val inventory = inventory()
        assertEquals(1, inventory.products.count { it.name == "Yoghurt" })
        val batch = inventory.activeBatches.single()
        assertEquals("t-yoghurt", batch.productId)
        assertEquals(4_000L to "freezer", batch.quantity to batch.storageAreaId)
        assertEquals(today(), batch.dateAdded)
        assertEquals(ExpiryDate(checkNotNull(today().plusDays(30)), ExpirySource.ESTIMATED), batch.expiry)
        assertEquals(emptyList<Any>(), inventory.rejected)
    }

    @Test
    fun aPhotoStaysAfterARestartAndARemoveWithNoUndoDeletesItsFile() {
        start(log(product("t-milk", "Milk", MeasureUnit.L), batch("t-milk-1", "t-milk", 1_000, "fridge", added = 1)))
        fun openMilk() {
            rule.onNodeWithTag("tab_my_fridge").performClick()
            waitFor(hasTestTag("food_t-milk/fridge") and isEnabled())
            rule.onNodeWithTag("food_t-milk/fridge").performClick()
            waitFor(hasTestTag("food_screen"))
        }
        openMilk()
        rule.onNodeWithTag("food_list").performScrollToNode(hasTestTag("photo_choose"))
        rule.onNodeWithTag("photo_choose").performScrollTo().assertIsDisplayed().performClick()
        waitFor(hasTestTag("food_photo"))

        val file = checkNotNull(photos.listFiles()).single()
        assertTrue(file.name, file.name.startsWith("t-milk.") && file.name.endsWith(".jpg"))
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        assertEquals(1024 to 768, bounds.outWidth to bounds.outHeight)

        scenario?.close()
        assertEquals(setOf("t-milk"), runBlocking { PhotoStore(photos).also { it.read() }.photos.value.keys })
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor(hasTestTag("add_food"))
        openMilk()
        rule.onNodeWithTag("food_list").performScrollToNode(hasTestTag("food_photo"))
        waitFor(hasTestTag("food_photo"))

        rule.onNodeWithTag("photo_remove").performScrollTo().performClick()
        waitFor(hasTestTag("photo_choose"))
        rule.onNodeWithText("Undo").performClick()
        waitFor(hasTestTag("food_photo"))

        rule.onNodeWithTag("photo_remove").performScrollTo().performClick()
        waitFor(hasTestTag("photo_choose"))
        rule.waitUntil(MESSAGE_MILLIS) { photos.list().isNullOrEmpty() }
    }

    @Test
    fun aPhotoFromTheCameraGoesToTheFoodAndThePictureOfTheCameraGoes() {
        start(log(product("t-milk", "Milk", MeasureUnit.L), batch("t-milk-1", "t-milk", 1_000, "fridge", added = 1)))
        rule.onNodeWithTag("tab_my_fridge").performClick()
        waitFor(hasTestTag("food_t-milk/fridge") and isEnabled())
        rule.onNodeWithTag("food_t-milk/fridge").performClick()
        waitFor(hasTestTag("food_screen"))

        rule.onNodeWithTag("food_list").performScrollToNode(hasTestTag("photo_take"))
        val camera = Manifest.permission.CAMERA
        if (ContextCompat.checkSelfPermission(app, camera) != PackageManager.PERMISSION_GRANTED) {
            rule.onNodeWithTag("photo_take").performClick()
            rule.onNodeWithTag("photo_camera_explain").assertIsDisplayed()
            rule.onNodeWithText("Not now").performClick()
            waitUntilGone(hasTestTag("photo_camera_explain"))
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, camera)
        }

        rule.onNodeWithTag("photo_take").performClick()
        waitFor(hasTestTag("food_photo"))
        val file = checkNotNull(photos.listFiles()).single()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        assertEquals(768 to 1024, bounds.outWidth to bounds.outHeight)
        rule.waitUntil(MESSAGE_MILLIS) { File(app.cacheDir, "camera").list().isNullOrEmpty() }

        rule.onNodeWithTag("photo_change").performScrollTo().performClick()
        rule.onNodeWithTag("photo_change_choose").performClick()
        rule.waitUntil(MESSAGE_MILLIS) { app.photos.photos.value["t-milk"]?.path.let { it != null && it != file.path } }
        rule.waitUntil(MESSAGE_MILLIS) { photos.list()?.size == 1 }
    }

    @Test
    fun aPhotoOfTheAddFormGoesToTheNewFood() {
        start(log())
        rule.onNodeWithTag("add_food").performClick()
        waitFor(hasTestTag("add_food_screen"))
        rule.onNodeWithTag("field_name").performTextInput("Butter")
        waitFor(hasTestTag("field_expiry") and hasText("estimated", substring = true))
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        rule.onNodeWithTag("form_photo").performScrollTo()
        rule.onNodeWithTag("photo_choose").performScrollTo().assertIsDisplayed().performClick()
        rule.waitUntil(MESSAGE_MILLIS) { rule.onAllNodes(hasTestTag("form_photo_image")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(photos.list().isNullOrEmpty())

        rule.onNodeWithTag("save").performClick()
        waitUntilGone(hasTestTag("add_food_screen"))
        val butter = inventory().products.single { it.name == "Butter" }
        rule.waitUntil(MESSAGE_MILLIS) { photos.list()?.singleOrNull()?.startsWith(butter.id + ".") == true }
        assertTrue(File(app.cacheDir, "prepared-photos").list().isNullOrEmpty())

        rule.onNodeWithTag("tab_my_fridge").performClick()
        waitFor(hasTestTag("food_${butter.id}/fridge") and isEnabled())
        rule.onNodeWithTag("food_${butter.id}/fridge").performClick()
        waitFor(hasTestTag("food_list"))
        rule.onNodeWithTag("food_list").performScrollToNode(hasTestTag("food_photo"))
        waitFor(hasTestTag("food_photo"))
    }

    private companion object {
        const val MESSAGE_MILLIS = 30_000L

        const val EDGE_PIXELS = 8f
    }
}
