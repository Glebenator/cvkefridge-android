// Check batch dates, advice and available actions for a product.
package com.cvke.fridge.ui

import com.cvke.fridge.core.AfterDateClass
import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.BeforeDateTip
import com.cvke.fridge.core.BeforeDateTips
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.GoodUntil
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.NoOfferReason
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.core.TipKind
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.InventoryActions
import com.cvke.fridge.inventory.Planned
import com.cvke.fridge.core.TipSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodDetailTest {
    private val today = date("2026-11-17")

    private fun date(text: String) = checkNotNull(CalendarDate.parse(text))

    private val juice = Food(
        "f-juice", "Juice", null, Category.BEVERAGE, emptyList(), mapOf(StorageKind.PANTRY to 21),
        openedDays = mapOf(StorageKind.FRIDGE to 7), afterDate = AfterDateClass.CHECK,
    )
    private val chicken = Food(
        "f-chicken", "Chicken", null, Category.MEAT, emptyList(), mapOf(StorageKind.FRIDGE to 1, StorageKind.FREEZER to 270),
        afterDate = AfterDateClass.STRICT,
    )
    private val foods = FoodTable(listOf(juice, chicken))

    private val tips = BeforeDateTips(
        sources = mapOf("agency" to TipSource("agency", "Food agency: Freezing", "https://example.org/freezing", "Open licence")),
        tips = listOf(
            BeforeDateTip("freeze", TipKind.FREEZE, listOf("f-chicken"), "You can freeze it before the date.", "agency"),
            BeforeDateTip("cook", TipKind.COOK, listOf("f-chicken"), "Cook it before the date.", "agency"),
        ),
        attribution = "Contains information with an open licence.",
    )

    private val products = listOf(
        ChangeBody.StorageAreaSaved("pantry", "Pantry", StorageKind.PANTRY),
        ChangeBody.ProductSaved(Product("juice", "Orange juice", Category.BEVERAGE, MeasureUnit.BOTTLE, null, "f-juice")),
        ChangeBody.ProductSaved(Product("chicken", "Chicken thighs", Category.MEAT, MeasureUnit.G, null, "f-chicken")),
    )

    private fun batch(
        id: String,
        product: String,
        expires: String?,
        area: String = "fridge",
        source: ExpirySource = ExpirySource.PRINTED,
        dateType: DateType? = null,
        opened: String? = null,
    ) = ChangeBody.BatchAdded(
        Batch(id, product, 1_000, area, date("2026-11-10"), expires?.let { ExpiryDate(date(it), source, dateType) }, opened?.let(::date)),
    )

    private fun detail(productId: String, vararg bodies: ChangeBody): FoodDetail {
        val changes = (products + bodies).mapIndexed { index, body -> Change("c$index", index.toLong(), "test", body) }
        return checkNotNull(FoodDetail.of(Inventory.replay(changes), productId, today, foods, tips))
    }

    @Test
    fun anOpenedBatchShowsItsDateAfterOpeningAndKeepsItsExpiryDateOnTheScreen() {
        val line = detail("juice", batch("b1", "juice", "2026-12-20", dateType = DateType.BEST_BEFORE, opened = "2026-11-12")).batches.single()
        assertEquals(GoodUntil(date("2026-11-19"), GoodUntilSource.OPENED), line.goodUntil)
        assertEquals(2, line.daysLeft)
        assertEquals(date("2026-11-12"), line.openedDate)
        assertEquals(7, line.openedDays)
        assertEquals(ExpiryDate(date("2026-12-20"), ExpirySource.PRINTED, DateType.BEST_BEFORE), line.expiryBelowGoodUntil)
        assertFalse(line.openedWithNoEstimate)
    }

    @Test
    fun aBatchWithTheSameOrAnEarlierExpiryDateShowsOnlyThatDate() {
        val earlier = detail("juice", batch("b1", "juice", "2026-11-18", opened = "2026-11-12")).batches.single()
        assertEquals(GoodUntil(date("2026-11-18"), GoodUntilSource.PRINTED), earlier.goodUntil)
        assertNull(earlier.expiryBelowGoodUntil)
        assertEquals(date("2026-11-12"), earlier.openedDate)
        val closed = detail("juice", batch("b1", "juice", "2026-12-20")).batches.single()
        assertNull(closed.expiryBelowGoodUntil)
        assertNull(closed.openedDate)
        assertFalse(closed.openedWithNoEstimate)
    }

    @Test
    fun anOpenedBatchWithNoOpenedDaysSaysThatTheEstimateIsMissing() {
        val line = detail("juice", batch("b1", "juice", "2026-12-20", area = "pantry", opened = "2026-11-12")).batches.single()
        assertEquals(GoodUntil(date("2026-12-20"), GoodUntilSource.PRINTED), line.goodUntil)
        assertNull(line.openedDays)
        assertTrue(line.openedWithNoEstimate)
        val noExpiry = detail("juice", batch("b1", "juice", null, opened = "2026-11-12")).batches.single()
        assertEquals(GoodUntil(date("2026-11-19"), GoodUntilSource.OPENED), noExpiry.goodUntil)
        assertNull(noExpiry.expiryBelowGoodUntil)
    }

    @Test
    fun theOfferShowsOnlyWhenTheRuleGivesIt() {
        val batches = detail(
            "juice",
            batch("fresh", "juice", "2026-12-20"),
            batch("check", "juice", "2026-11-18"),
            batch("use-by", "juice", "2026-11-18", dateType = DateType.USE_BY),
            batch("use-by-expired", "juice", "2026-11-15", dateType = DateType.USE_BY),
            batch("opened", "juice", "2026-12-20", opened = "2026-11-11"),
            batch("opened-expired", "juice", "2026-12-20", opened = "2026-11-01"),
        ).batches.associateBy { it.id }

        assertFalse(batches.getValue("fresh").offer.isOffered)
        assertNull(batches.getValue("fresh").noOfferReason)
        assertEquals(emptyList<NoOfferAction>(), batches.getValue("fresh").noOfferActions)
        assertTrue(batches.getValue("check").offer.isOffered)
        assertNull(batches.getValue("check").noOfferReason)
        assertEquals(emptyList<NoOfferAction>(), batches.getValue("check").noOfferActions)
        assertEquals(NoOfferReason.USE_BY_DATE, batches.getValue("use-by").noOfferReason)
        assertEquals(emptyList<NoOfferAction>(), batches.getValue("use-by").noOfferActions)
        assertEquals(NoOfferReason.USE_BY_DATE, batches.getValue("use-by-expired").noOfferReason)
        assertEquals(listOf(NoOfferAction.THROWN_AWAY), batches.getValue("use-by-expired").noOfferActions)
        assertEquals(NoOfferReason.OPENED, batches.getValue("opened").noOfferReason)
        assertEquals(listOf(NoOfferAction.EDIT), batches.getValue("opened").noOfferActions)
        assertEquals(listOf(NoOfferAction.EDIT, NoOfferAction.THROWN_AWAY), batches.getValue("opened-expired").noOfferActions)
    }

    @Test
    fun aStrictFoodHasNoOfferAlsoWithABestBeforeDate() {
        val batches = detail(
            "chicken",
            batch("expiring", "chicken", "2026-11-18", dateType = DateType.BEST_BEFORE),
            batch("expired", "chicken", "2026-11-16", source = ExpirySource.ESTIMATED),
        ).batches.associateBy { it.id }
        assertEquals(NoOfferReason.STRICT_FOOD, batches.getValue("expiring").noOfferReason)
        assertEquals(emptyList<NoOfferAction>(), batches.getValue("expiring").noOfferActions)
        assertEquals(NoOfferReason.STRICT_FOOD, batches.getValue("expired").noOfferReason)
        assertEquals(listOf(NoOfferAction.THROWN_AWAY), batches.getValue("expired").noOfferActions)
    }

    @Test
    fun theTipsOfTheExpiringBatchesShowOneTimeInTheOrderOfTheTable() {
        val both = detail(
            "chicken",
            batch("b1", "chicken", "2026-11-17", source = ExpirySource.ESTIMATED),
            batch("b2", "chicken", "2026-11-18", source = ExpirySource.ESTIMATED),
        )
        assertEquals(
            listOf(
                TipLine("freeze", "You can freeze it before the date.", "Food agency: Freezing"),
                TipLine("cook", "Cook it before the date.", "Food agency: Freezing"),
            ),
            both.tips,
        )
        assertEquals("Contains information with an open licence.", both.tipsAttribution)

        val frozenFirst = detail(
            "chicken",
            batch("b1", "chicken", "2026-11-17", area = "freezer"),
            batch("b2", "chicken", "2026-11-18"),
        )
        assertEquals(listOf("freeze", "cook"), frozenFirst.tips.map { it.id })
        assertEquals(listOf("cook"), detail("chicken", batch("b1", "chicken", "2026-11-17", area = "freezer")).tips.map { it.id })
    }

    @Test
    fun anExpiredBatchAndAFreshBatchShowNoTip() {
        assertEquals(emptyList<TipLine>(), detail("chicken", batch("b1", "chicken", "2026-11-16")).tips)
        assertEquals(emptyList<TipLine>(), detail("chicken", batch("b1", "chicken", "2026-11-30")).tips)
        assertEquals(emptyList<TipLine>(), detail("juice", batch("b1", "juice", "2026-11-18")).tips)
        val mixed = detail("chicken", batch("b1", "chicken", "2026-11-16"), batch("b2", "chicken", "2026-11-18"))
        assertEquals(listOf("freeze", "cook"), mixed.tips.map { it.id })
    }

    @Test
    fun aBatchThatTheFreezeCheckPermitsHasMoveToFreezerAndABatchInAFreezerHasMoveToFridge() {
        val batches = detail(
            "chicken",
            ChangeBody.StorageAreaSaved("chest", "Chest freezer", StorageKind.FREEZER),
            batch("fresh", "chicken", "2026-11-18"),
            batch("late", "chicken", "2026-11-16"),
            batch("cold", "chicken", "2027-08-01", area = "freezer", source = ExpirySource.ESTIMATED),
        ).batches.associateBy { it.id }
        assertEquals(listOf(MoveTarget("freezer", "Freezer"), MoveTarget("chest", "Chest freezer")), batches.getValue("fresh").freezeTargets)
        assertTrue(batches.getValue("fresh").thawTargets.isEmpty())
        assertTrue(batches.getValue("late").freezeTargets.isEmpty())
        assertTrue(batches.getValue("late").thawTargets.isEmpty())
        assertTrue(batches.getValue("cold").freezeTargets.isEmpty())
        assertEquals(listOf(MoveTarget("fridge", "Fridge")), batches.getValue("cold").thawTargets)
    }

    @Test
    fun splitChoicesRespectTheSourceAreaItsDatesAndTheSmallestQuantity() {
        val tiny = batch("tiny", "chicken", null)
        val log = products + listOf(
            ChangeBody.StorageAreaSaved("chest", "Chest freezer", StorageKind.FREEZER),
            batch("cold", "chicken", null, area = "freezer"),
            batch("closed", "chicken", today.text),
            batch("late", "chicken", "2026-11-16", opened = today.text),
            batch("thawed", "chicken", "2026-11-22", area = "freezer"),
            ChangeBody.BatchThawed("thawed", "fridge", today),
            tiny.copy(batch = tiny.batch.copy(quantity = 1)),
        )
        val inventory = Inventory.replay(log.mapIndexed { i, body -> Change("c$i", i.toLong(), "test", body) })
        val lines = FoodDetail.of(inventory, "chicken", today, foods, tips)!!.batches
        val options = lines.associate { line -> line.id to line.splitOptions().map { it.moveTo?.id } }
        assertEquals(listOf(null, "freezer", "chest", "pantry"), options["closed"])
        assertEquals(listOf(null, "fridge", "chest", "pantry"), options["cold"])
        assertEquals(listOf("pantry"), options["late"])
        assertEquals(listOf(null, "pantry"), options["thawed"])
        assertTrue(options.getValue("tiny").isEmpty())
        for (line in lines) {
            assertEquals(line.canSplit, line.splitOptions().isNotEmpty())
            for (option in line.splitOptions()) {
                val action = InventoryAction.SplitBatch(line.source, 1, option.moveTo)
                assertTrue(InventoryActions.plan(action, inventory, today, foods) { "new" } is Planned.Changes)
            }
        }
    }

    @Test
    fun aFrozenBatchWithAnEstimatedDateDoesNotKeepTheOldEstimateOnTheScreen() {
        val line = detail(
            "chicken",
            batch("b1", "chicken", "2026-11-18", source = ExpirySource.ESTIMATED),
            ChangeBody.BatchFrozen("b1", "freezer", date("2026-11-16")),
        ).batches.single()
        assertEquals(GoodUntilSource.FROZEN, line.goodUntil?.source)
        assertNull(line.expiryBelowGoodUntil)
    }

    @Test
    fun aFrozenBatchAndAThawedBatchShowTheirEstimateAndKeepTheirExpiryDateOnTheScreen() {
        val batches = detail(
            "chicken",
            batch("b1", "chicken", "2026-11-18", dateType = DateType.USE_BY),
            batch("b2", "chicken", "2026-11-18"),
            ChangeBody.BatchFrozen("b1", "freezer", date("2026-11-16")),
            ChangeBody.BatchFrozen("b2", "freezer", date("2026-11-01")),
            ChangeBody.BatchThawed("b2", "fridge", date("2026-11-17")),
        ).batches.associateBy { it.id }
        val frozen = batches.getValue("b1")
        assertEquals(GoodUntil(date("2027-08-13"), GoodUntilSource.FROZEN), frozen.goodUntil)
        assertEquals(date("2026-11-16"), frozen.frozenDate)
        assertEquals(ExpiryDate(date("2026-11-18"), ExpirySource.PRINTED, DateType.USE_BY), frozen.expiryBelowGoodUntil)
        assertFalse(frozen.frozenWithDefaultDays)
        assertTrue(frozen.canChangeFrozenDate)
        assertEquals(listOf(MoveTarget("fridge", "Fridge")), frozen.thawTargets)
        val thawed = batches.getValue("b2")
        assertEquals(GoodUntil(date("2026-11-18"), GoodUntilSource.THAWED), thawed.goodUntil)
        assertEquals(1, thawed.daysLeft)
        assertEquals(date("2026-11-17"), thawed.thawedDate)
        assertEquals(ExpiryDate(date("2026-11-18"), ExpirySource.PRINTED), thawed.expiryBelowGoodUntil)
        assertTrue(thawed.freezeTargets.isEmpty())
        assertTrue(thawed.thawTargets.isEmpty())
        assertFalse(thawed.canChangeFrozenDate)
    }

    @Test
    fun aFrozenBatchOfAFoodWithNoDaysForTheFreezerHasTheDefaultDaysAndSaysSo() {
        val line = detail(
            "juice",
            batch("b1", "juice", "2026-12-20"),
            ChangeBody.BatchFrozen("b1", "freezer", date("2026-11-16")),
        ).batches.single()
        assertEquals(GoodUntil(date("2026-12-16"), GoodUntilSource.FROZEN), line.goodUntil)
        assertEquals(29, line.daysLeft)
        assertTrue(line.frozenWithDefaultDays)
        assertTrue(line.canChangeFrozenDate)
        val chosen = detail(
            "juice",
            batch("b1", "juice", "2027-01-20", area = "freezer", source = ExpirySource.CHOSEN),
        ).batches.single()
        assertEquals(GoodUntil(date("2027-01-20"), GoodUntilSource.CHOSEN), chosen.goodUntil)
        assertFalse(chosen.frozenWithDefaultDays)
        assertTrue(chosen.canChangeFrozenDate)
        assertFalse(detail("juice", batch("b1", "juice", "2027-01-20", area = "freezer")).batches.single().canChangeFrozenDate)
        assertFalse(detail("juice", batch("b1", "juice", "2027-01-20", source = ExpirySource.CHOSEN)).batches.single().canChangeFrozenDate)
        val thawed = detail(
            "juice",
            batch("b1", "juice", "2026-12-20"),
            ChangeBody.BatchFrozen("b1", "freezer", date("2026-11-16")),
            ChangeBody.BatchThawed("b1", "fridge", date("2026-11-17")),
        ).batches.single()
        assertEquals(GoodUntil(date("2026-11-18"), GoodUntilSource.THAWED), thawed.goodUntil)
        assertFalse(thawed.frozenWithDefaultDays)
        assertEquals(NoOfferReason.THAWED, thawed.noOfferReason)
    }
}
