package com.cvke.fridge.inventory

import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.StorageKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The storage tips of a food: the saved storage text, the time that a food keeps, and what the card shows. */
class StorageAdviceTest {
    /** The real table of foods, `spec/foods.json`. The unit tests run in the folder of the `app` module. */
    private val table = FoodTable.decode(File("../spec/foods.json").readText())

    @Test
    fun aStorageTextIsSavedWithOneSpaceBetweenWordsAndNotMoreThanTheMaximum() {
        assertEquals("Bei -18 °C lagern. Nach dem Auftauen nicht wieder einfrieren.", StorageTexts.clean("  Bei -18 °C\tlagern.\n\nNach dem Auftauen nicht wieder einfrieren. "))
        assertNull(StorageTexts.clean(null))
        assertNull(StorageTexts.clean(" \n "))
        val long = (1..120).joinToString(" ") { "word$it" }
        val cleaned = checkNotNull(StorageTexts.clean(long))
        // The text is cut after a whole word.
        assertEquals(true, cleaned.length <= StorageTexts.MAX_LENGTH)
        assertEquals(true, long.startsWith("$cleaned "))
        assertEquals("a".repeat(500), StorageTexts.clean("a".repeat(600)))
    }

    @Test
    fun aTimeIsInTheLargestUnitThatGivesAWholeNumber() {
        assertEquals(KeepTime(3, KeepTime.Unit.DAYS), KeepTime.ofDays(3))
        assertEquals(KeepTime(2, KeepTime.Unit.WEEKS), KeepTime.ofDays(14))
        assertEquals(KeepTime(1, KeepTime.Unit.MONTHS), KeepTime.ofDays(30))
        assertEquals(KeepTime(2, KeepTime.Unit.MONTHS), KeepTime.ofDays(60))
        // 210 days are 7 months, not 30 weeks.
        assertEquals(KeepTime(7, KeepTime.Unit.MONTHS), KeepTime.ofDays(210))
        assertEquals(KeepTime(12, KeepTime.Unit.MONTHS), KeepTime.ofDays(360))
        assertEquals(KeepTime(1, KeepTime.Unit.YEARS), KeepTime.ofDays(365))
        assertEquals(KeepTime(45, KeepTime.Unit.DAYS), KeepTime.ofDays(45))
    }

    @Test
    fun theGeneralAdviceForBananasHasTheUsualPlaceTheTimesAndTheTipsOfTheTable() {
        val advice = checkNotNull(StorageAdvices.of(null, table.food("fk-251")))
        assertNull(advice.packageText)
        assertEquals(
            GeneralAdvice(
                foodName = "Bananas",
                usualKind = StorageKind.PANTRY,
                kinds = listOf(
                    KindAdvice(StorageKind.PANTRY, null, "Ripe is when this item is tender, fully developed and ready to eat."),
                    KindAdvice(StorageKind.FRIDGE, KeepTime(3, KeepTime.Unit.DAYS), "Timeline for refrigerator applies to ripe fruit; skin will blacken."),
                    KindAdvice(StorageKind.FREEZER, KeepTime(2, KeepTime.Unit.MONTHS), null),
                ),
            ),
            advice.general,
        )
    }

    @Test
    fun theGeneralAdviceHasTheOpenedDaysOfTheStorageKind() {
        // Ketchup: 1 year in the pantry, and 6 months in the fridge after the bottle is opened.
        val ketchup = checkNotNull(StorageAdvices.of(null, table.food("fk-348"))?.general)
        assertEquals(listOf(StorageKind.PANTRY, StorageKind.FRIDGE), ketchup.kinds.map { it.kind })
        assertEquals(KeepTime(1, KeepTime.Unit.YEARS) to null, ketchup.kinds[0].time to ketchup.kinds[0].openedTime)
        assertEquals(null to KeepTime(6, KeepTime.Unit.MONTHS), ketchup.kinds[1].time to ketchup.kinds[1].openedTime)
        // A food with opened days and nothing else has general advice for them.
        val bare = Food("x", "Thing", null, Category.OTHER, emptyList(), emptyMap(), openedDays = mapOf(StorageKind.FRIDGE to 7))
        assertEquals(
            listOf(KindAdvice(StorageKind.FRIDGE, null, null, KeepTime(1, KeepTime.Unit.WEEKS))),
            StorageAdvices.of(null, bare)?.general?.kinds,
        )
    }

    @Test
    fun theStorageTextOfThePackageAndTheGeneralAdviceAreTwoParts() {
        val both = checkNotNull(StorageAdvices.of("Bei -18 °C lagern.", table.food("fk-571")))
        assertEquals("Bei -18 °C lagern.", both.packageText)
        assertEquals("Pizza", both.general?.foodName)
        assertEquals(StorageKind.FREEZER, both.general?.usualKind)

        // A product with no food of the table has the text of the package only.
        assertEquals(StorageAdvice("Bei -18 °C lagern.", null), StorageAdvices.of("Bei -18 °C lagern.", null))
        // With no storage text and no food, there is nothing to show.
        assertNull(StorageAdvices.of(null, null))
        // A food with no usual storage kind, no days, and no tip has no general advice.
        val bare = Food("x", "Thing", null, Category.OTHER, emptyList(), emptyMap())
        assertNull(StorageAdvices.of(null, bare))
        assertEquals(StorageAdvice("Keep dry.", null), StorageAdvices.of("Keep dry.", bare))
    }
}
