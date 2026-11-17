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
import com.cvke.fridge.core.TipSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the screen of a food shows for opened food, for the later-date offer, and for the before-date tips. The rules
 * have their own tests in `:core`. These tests are for what the screen makes from their results.
 */
class FoodDetailTest {
    private val today = date("2026-11-17")

    private fun date(text: String) = checkNotNull(CalendarDate.parse(text))

    // Juice: a check food with 7 opened days in the fridge. Chicken: a strict food that can go into the freezer.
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
        // The date comes from the opened date: 12 November plus 7 days. It is an estimate.
        assertEquals(GoodUntil(date("2026-11-19"), GoodUntilSource.OPENED), line.goodUntil)
        assertEquals(2, line.daysLeft)
        assertEquals(date("2026-11-12"), line.openedDate)
        assertEquals(7, line.openedDays)
        // The printed date and its date type stay on the screen, below the date after opening.
        assertEquals(ExpiryDate(date("2026-12-20"), ExpirySource.PRINTED, DateType.BEST_BEFORE), line.expiryBelowGoodUntil)
        assertFalse(line.openedWithNoEstimate)
    }

    @Test
    fun aBatchWithTheSameOrAnEarlierExpiryDateShowsOnlyThatDate() {
        // The printed date is before the date after opening, so it is the good-until date.
        val earlier = detail("juice", batch("b1", "juice", "2026-11-18", opened = "2026-11-12")).batches.single()
        assertEquals(GoodUntil(date("2026-11-18"), GoodUntilSource.PRINTED), earlier.goodUntil)
        assertNull(earlier.expiryBelowGoodUntil)
        assertEquals(date("2026-11-12"), earlier.openedDate)
        // A batch that is not opened has no second date.
        val closed = detail("juice", batch("b1", "juice", "2026-12-20")).batches.single()
        assertNull(closed.expiryBelowGoodUntil)
        assertNull(closed.openedDate)
        assertFalse(closed.openedWithNoEstimate)
    }

    @Test
    fun anOpenedBatchWithNoOpenedDaysSaysThatTheEstimateIsMissing() {
        // The table has opened days for the fridge only. The opened bottle in the pantry keeps its printed date.
        val line = detail("juice", batch("b1", "juice", "2026-12-20", area = "pantry", opened = "2026-11-12")).batches.single()
        assertEquals(GoodUntil(date("2026-12-20"), GoodUntilSource.PRINTED), line.goodUntil)
        assertNull(line.openedDays)
        assertTrue(line.openedWithNoEstimate)
        // An opened batch with no expiry date and opened days gets its only date from the opened date.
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

        // A batch that is not expiring and not expired has no offer and no line.
        assertFalse(batches.getValue("fresh").offer.isOffered)
        assertNull(batches.getValue("fresh").noOfferReason)
        assertEquals(emptyList<NoOfferAction>(), batches.getValue("fresh").noOfferActions)
        // A check food with a printed date of no known type has the offer.
        assertTrue(batches.getValue("check").offer.isOffered)
        assertNull(batches.getValue("check").noOfferReason)
        assertEquals(emptyList<NoOfferAction>(), batches.getValue("check").noOfferActions)
        // A use-by date: no offer. Only the expired batch has "Thrown away".
        assertEquals(NoOfferReason.USE_BY_DATE, batches.getValue("use-by").noOfferReason)
        assertEquals(emptyList<NoOfferAction>(), batches.getValue("use-by").noOfferActions)
        assertEquals(NoOfferReason.USE_BY_DATE, batches.getValue("use-by-expired").noOfferReason)
        assertEquals(listOf(NoOfferAction.THROWN_AWAY), batches.getValue("use-by-expired").noOfferActions)
        // A date from the opened date: no offer, and the edit form corrects the opened date.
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
        // Two expiring batches give the two tips. Each tip is in the list one time, with the name of its source.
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

        // The batch in the freezer gives no freeze tip. The batch in the fridge gives it, and the order is that of the table.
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
        // A food that no tip names shows none, also when it is expiring.
        assertEquals(emptyList<TipLine>(), detail("juice", batch("b1", "juice", "2026-11-18")).tips)
        // With one expired batch and one expiring batch, the tips are those of the expiring batch.
        val mixed = detail("chicken", batch("b1", "chicken", "2026-11-16"), batch("b2", "chicken", "2026-11-18"))
        assertEquals(listOf("freeze", "cook"), mixed.tips.map { it.id })
    }
}
