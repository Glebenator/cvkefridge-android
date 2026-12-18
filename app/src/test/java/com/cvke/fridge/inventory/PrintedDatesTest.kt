// Check dates and label types in text from food packages.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.DateType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrintedDatesTest {
    private val today = date("2026-11-17")

    private fun read(vararg lines: String, order: DateOrder = DateOrder.DAY_FIRST) = PrintedDates.read(lines.toList(), today, order)

    private fun dates(vararg lines: String, order: DateOrder = DateOrder.DAY_FIRST) = read(*lines, order = order).map { it.date.text }

    @Test
    fun theLabelWordsGiveTheDateTypeAndADateWithNoWordsHasNone() {
        assertEquals(DateType.USE_BY, DateKind.USE_BY.dateType)
        assertEquals(DateType.USE_BY, DateKind.EXPIRATION.dateType)
        assertEquals(DateType.BEST_BEFORE, DateKind.BEST_BEFORE.dateType)
        assertNull(DateKind.UNKNOWN.dateType)
        assertEquals(listOf(DateType.USE_BY), read("EXP 13.03.2027").map { it.kind.dateType })
        assertEquals(listOf(DateType.BEST_BEFORE), read("Best before 13.03.2027").map { it.kind.dateType })
        assertEquals(listOf<DateType?>(null), read("13.03.2027").map { it.kind.dateType })
    }

    @Test
    fun numbersWithDotsSlashesHyphensOrSpaces() {
        assertEquals(listOf("2027-03-13"), dates("13.03.2027"))
        assertEquals(listOf("2027-03-13"), dates("13/03/2027"))
        assertEquals(listOf("2027-03-13"), dates("13-03-27"))
        assertEquals(listOf("2027-03-13"), dates("13 03 2027"))
        assertEquals(listOf("2027-03-13"), dates("13. 03. 2027"))
        assertEquals(listOf("2027-03-12"), dates("2027-03-12"))
        assertEquals(listOf("2027-03-12"), dates("2027/03/12"))
    }

    @Test
    fun theDayAndTheMonthThatCanChangePlacesGiveTwoDatesInTheOrderOfTheLocale() {
        assertEquals(listOf("2027-04-03", "2027-03-04"), dates("03/04/27"))
        assertEquals(listOf("2027-03-04", "2027-04-03"), dates("03/04/27", order = DateOrder.MONTH_FIRST))
        assertEquals(listOf("2027-03-13"), dates("03/13/2027"))
        assertEquals(listOf("2027-03-13"), dates("13/03/2027", order = DateOrder.MONTH_FIRST))
        assertEquals(listOf("2027-05-05"), dates("05/05/27"))
    }

    @Test
    fun aYearOfTwoDigitsCanComeFirst() {
        assertEquals(listOf("2027-03-15"), dates("27-03-15"))
        assertEquals(listOf("2027-03-15"), dates("27.03.15"))
        assertEquals(listOf("2027-03-15"), dates("27/03/15"))
        assertEquals(listOf("2027-03-15"), dates("EXP 27 03 15"))
        assertEquals(listOf("2027-03-15"), dates("27-03-15", order = DateOrder.MONTH_FIRST))
        assertEquals(listOf("2030-02-27"), dates("30/02/27"))
        assertEquals(listOf("2030-04-27", "2027-04-30"), dates("27.04.30"))
        val onFirstJune2021 = PrintedDates.read(listOf("22.04.30"), date("2021-06-01"), DateOrder.DAY_FIRST)
        assertEquals(listOf("2030-04-22", "2022-04-30"), onFirstJune2021.map { it.date.text })
        assertEquals(listOf("2027-03-25"), dates("25.03.27"))
        assertEquals(listOf("2027-03-25"), dates("BB 25/03/27"))
        assertEquals(listOf("2027-04-03", "2027-03-04"), dates("03/04/27"))
        assertEquals(listOf("2027-03-20", "2020-03-27"), dates("27.03.20"))
        val longAgo = read("27.03.20").last()
        assertTrue(longAgo.longAgo)
    }

    @Test
    fun aMonthAndAYearGiveTheLastDayOfTheMonth() {
        val candidate = read("EXP 02/2028").single()
        assertEquals("2028-02-29", candidate.date.text)
        assertTrue(candidate.monthOnly)
        assertEquals(listOf("2027-03-31"), dates("BB 03.27"))
        assertEquals(listOf("2027-03-31"), dates("BEST BEFORE END 03 2027"))
        assertEquals(listOf("2027-03-31"), dates("END 03 2027"))
        assertEquals(listOf("2027-03-31"), dates("03/2027"))
        val yearFirst = read("2027.03").single()
        assertEquals("2027-03-31", yearFirst.date.text)
        assertTrue(yearFirst.monthOnly)
        assertEquals("2027.03", yearFirst.text)
        assertEquals(listOf("2027-03-31"), dates("2027-03"))
        assertEquals(listOf("2027-03-31"), dates("2027/03"))
        assertEquals(listOf("2027-03-31"), dates("2027/3"))
        assertEquals(listOf("2028-02-29"), dates("BBE: 2028.02"))
        assertEquals(DateKind.EXPIRATION, read("EXP 2027 03").single().kind)
        assertEquals(listOf("2027-03-31"), dates("END 2027 03"))
        assertEquals(listOf("2027-03-15"), dates("2027.03.15"))
        assertEquals(listOf("2027-03-15"), dates("EXP 2027 03 15"))
        assertEquals(emptyList<String>(), dates("2027 03"))
        assertEquals(emptyList<String>(), dates("2027.3"))
        assertEquals(emptyList<String>(), dates("2027.13"))
        assertEquals(emptyList<String>(), dates("1998.03"))
        assertEquals(emptyList<String>(), dates("03.27"))
        assertEquals(emptyList<String>(), dates("4.29 €"))
        assertEquals(emptyList<String>(), dates("1.5 L"))
    }

    @Test
    fun monthNamesInSixLanguages() {
        assertEquals(listOf("2027-03-12"), dates("12 MAR 2027"))
        assertEquals(listOf("2027-03-12"), dates("12MAR27"))
        assertEquals(listOf("2027-03-12"), dates("12 MRT 2027"))
        assertEquals(listOf("2027-03-12"), dates("12. MÄRZ 2027"))
        assertEquals(listOf("2027-03-12"), dates("12 mars 2027"))
        assertEquals(listOf("2027-03-12"), dates("12 de marzo de 2027"))
        assertEquals(listOf("2027-03-12"), dates("12 marzo 2027"))
        assertEquals(listOf("2027-08-12"), dates("12 août 2027"))
        assertEquals(listOf("2027-10-12"), dates("12 okt. 2027"))
        assertEquals(listOf("2027-12-12"), dates("12 dic 2027"))
        assertEquals(listOf("2027-01-12"), dates("12 gen 2027"))
        assertEquals(listOf("2027-03-12"), dates("MAR 12, 2027"))
        assertEquals(listOf("2027-03-31"), dates("MÄR 2027"))
        assertEquals(listOf("2027-03-31"), dates("mars 2027"))
        val end = read("À consommer de préférence avant fin mars 2027").single()
        assertEquals(DateKind.BEST_BEFORE to "2027-03-31", end.kind to end.date.text)
    }

    @Test
    fun aMonthNameWithTwoDigitsCanBeTheYearOrTheDay() {
        assertEquals(listOf("2027-03-31", "2027-03-27"), dates("BEST BY MAR 27"))
        assertEquals(emptyList<String>(), dates("MAR 27"))
        val singleDigit = read("BEST BY NOV 5").single()
        assertEquals("2026-11-05", singleDigit.date.text)
        assertTrue(singleDigit.yearAssumed)
        assertFalse(singleDigit.monthOnly)
        assertEquals(listOf("2026-11-05"), dates("BEST BY NOV 5th"))
        assertEquals(emptyList<String>(), dates("NOV 5"))
        val dayNotOldYear = read("BEST BY NOV 18").single()
        assertEquals("2026-11-18", dayNotOldYear.date.text)
        assertTrue(dayNotOldYear.yearAssumed)
        assertFalse(dayNotOldYear.monthOnly)
    }

    @Test
    fun theCanadianFormHasTheYearTheMonthCodeAndTheDay() {
        val candidate = read("Best before", "27 JA 30", "Meilleur avant").single()
        assertEquals("2027-01-30", candidate.date.text)
        assertEquals(DateKind.BEST_BEFORE, candidate.kind)
        assertEquals("Best before", candidate.labelWords)
        assertEquals(listOf("2027-01-30"), dates("BEST BEFORE 2027 JA 30"))
        assertEquals(listOf("2027-12-05"), dates("MEILLEUR AVANT 27DE05"))
        val noYear = read("BEST BEFORE JA 30").single()
        assertEquals("2027-01-30", noYear.date.text)
        assertTrue(noYear.yearAssumed)
        assertEquals(emptyList<String>(), dates("JA 30"))
        assertEquals(emptyList<String>(), dates("12 MAR"))
        assertEquals(emptyList<String>(), dates("Packaged on", "26 NO 10", "Empaqueté le"))
        assertEquals(emptyList<String>(), dates("26 NO 10 EMPAQUETÉ LE"))
    }

    @Test
    fun dotMatrixOcrQuirksCanadianSpacingCaseDigitConfusionsAndYearMonthNameDay() {
        val bottle = read("BEST BEFORE/MEILLEUR AVANT", "2027  JA  10", "23:46/22 A173204E").single()
        assertEquals("2027-01-10", bottle.date.text)
        assertEquals(DateKind.BEST_BEFORE, bottle.kind)

        assertEquals(listOf("2027-01-10"), dates("2027: JA 10"))
        assertEquals(listOf("2027-01-10"), dates("2027-JA-10"))
        assertEquals(listOf("2027-01-10"), dates("2027 Ja 10"))
        assertEquals(emptyList<String>(), dates("20 al 30"))
        assertEquals(emptyList<String>(), dates("25 de 10"))

        val confused = read("BESTBEFORE/MEILLEUR", "•", "2O27 JA 1O").single()
        assertEquals("2027-01-10", confused.date.text)
        assertEquals(DateKind.BEST_BEFORE, confused.kind)
        assertEquals("2O27 JA 1O", confused.text)
        assertEquals(listOf("2027-01-10"), dates("2027 JA I0"))
        assertEquals(listOf("2027-01-10"), dates("2027 JA l0"))
        assertEquals(listOf("2027-04-03", "2027-03-04"), dates("O3/O4/27"))
        assertEquals(listOf("2027-11-05"), dates("27NO05"))
        assertEquals(listOf("2027-10-05"), dates("27OC05"))
        assertEquals(emptyList<String>(), dates("10oz"))

        val isoMonthName = read("BEST BEFORE 2028 JAN 10").single()
        assertEquals("2028-01-10", isoMonthName.date.text)
        assertFalse(isoMonthName.yearAssumed)
        assertEquals(listOf("2027-03-12"), dates("2027-MAR-12"))
    }

    @Test
    fun theLabelWordsGiveTheKindOfDate() {
        fun kind(text: String) = read(text).single().kind
        assertEquals(DateKind.USE_BY, kind("Use by 13.03.2027"))
        assertEquals(DateKind.USE_BY, kind("À consommer jusqu'au 13/03/2027"))
        assertEquals(DateKind.USE_BY, kind("À CONSOMMER JUSQU'AU 13.10.2026"))
        assertEquals(DateKind.USE_BY, kind("Zu verbrauchen bis: 13.03.2027"))
        assertEquals(DateKind.USE_BY, kind("Te gebruiken tot 13-03-2027"))
        assertEquals(DateKind.USE_BY, kind("TGT 13-03-2027"))
        assertEquals(DateKind.BEST_BEFORE, kind("Best before 13.03.2027"))
        assertEquals(DateKind.BEST_BEFORE, kind("BBE 13/03/2027"))
        assertEquals(DateKind.BEST_BEFORE, kind("BB: 13.03.27"))
        assertEquals(DateKind.BEST_BEFORE, kind("Meilleur avant 13 03 2027"))
        assertEquals(DateKind.BEST_BEFORE, kind("À consommer de préférence avant le 13.03.2027"))
        assertEquals(DateKind.BEST_BEFORE, kind("Mindestens haltbar bis 13.03.2027 L4711"))
        assertEquals(DateKind.BEST_BEFORE, kind("Ten minste houdbaar tot 13.03.2027"))
        assertEquals(DateKind.BEST_BEFORE, kind("THT 13-03-2027"))
        assertEquals(DateKind.EXPIRATION, kind("EXP 13/03/2027"))
        assertEquals(DateKind.EXPIRATION, kind("EXP13/03/2027"))
        assertEquals(DateKind.UNKNOWN, kind("13.03.2027"))
        assertEquals(DateKind.UNKNOWN, kind("Export 13.03.2027"))
        assertEquals("Mindestens haltbar bis", read("Mindestens haltbar bis 13.03.2027").single().labelWords)
    }

    @Test
    fun aPackagingDateAProductionDateOrALotNumberIsNotTheExpiryDate() {
        assertEquals(listOf("2027-03-13"), dates("PROD 13.03.26 EXP 13.03.27"))
        assertEquals(listOf("2026-12-05"), dates("PACKAGED ON 26 NO 10 BEST BEFORE 26 DE 05"))
        assertEquals(emptyList<String>(), dates("Packed on 13.03.2027"))
        assertEquals(emptyList<String>(), dates("MFG 13/03/2026"))
        assertEquals(emptyList<String>(), dates("Hergestellt am 13.03.2026"))
        assertEquals(emptyList<String>(), dates("Sell by 13.03.2027"))
        assertEquals(emptyList<String>(), dates("LOT 13.03.27"))
        assertEquals(emptyList<String>(), dates("Lot no: 13.03.27"))
        assertEquals(listOf("2027-03-13"), dates("LOT 4711 13.03.27"))
        assertEquals(listOf("2027-03-13"), dates("13.03.27 LOT 4711"))
    }

    @Test
    fun bothLabelsForTheSameDayAreOfferedInEitherOrder() {
        val first = "BEST BEFORE 2026-12-14"
        val second = "USE BY 2026-12-14"
        for (candidates in listOf(read(first, second), read(second, first))) {
            assertEquals(listOf("2026-12-14", "2026-12-14"), candidates.map { it.date.text })
            assertEquals(setOf(DateKind.BEST_BEFORE, DateKind.USE_BY), candidates.map { it.kind }.toSet())
        }
    }

    @Test
    fun packingAbbreviationsAndLabelledWeightsAreNotDates() {
        assertTrue(read("PKD 2026-11-02").isEmpty())
        assertTrue(read("USE BY 01.25 kg").isEmpty())
    }

    @Test
    fun timesBarcodesAndWeightsAreNotDates() {
        assertEquals(listOf("2027-03-13"), dates("13.03.2027 14:30"))
        assertEquals(emptyList<String>(), dates("14:30"))
        assertEquals(emptyList<String>(), dates("3017620422003"))
        assertEquals(emptyList<String>(), dates("500 g"))
    }

    @Test
    fun aDateThatDoesNotExistIsNotACandidate() {
        assertEquals(emptyList<String>(), dates("31.02.2027"))
        assertEquals(emptyList<String>(), dates("30/02/32"))
        assertEquals(emptyList<String>(), dates("00.03.2027"))
        assertEquals(emptyList<String>(), dates("13.13.2027"))
        assertEquals(emptyList<String>(), dates("32 MAR 2027"))
        assertEquals(emptyList<String>(), dates("13.03.1998"))
        assertEquals(emptyList<String>(), dates("13.03.2060"))
    }

    @Test
    fun aDateLongAgoIsMarkedAsAPossibleWrongRead() {
        assertTrue(read("13.03.2020").single().longAgo)
        assertTrue(read("13.10.2026").single().longAgo)
        assertFalse(read("16.11.2026").single().longAgo)
        assertFalse(read("18.10.2026").single().longAgo)
        assertFalse(read("13.03.2027").single().longAgo)
    }

    @Test
    fun theDatesWithAnExpiryLabelComeFirstAndEachDateIsThereOneTime() {
        assertEquals(listOf("2027-03-14", "2027-03-13"), dates("13.03.2027", "BB 14.03.2027"))
        assertEquals(listOf("2027-03-13"), dates("13.03.2027", "13/03/2027"))
        val candidate = read("Best before:", "13.03.2027").single()
        assertEquals(DateKind.BEST_BEFORE to "13.03.2027", candidate.kind to candidate.text)
        val labeled = read("2026-11-18", "", "Use by 2026-11-18").single()
        assertEquals("2026-11-18", labeled.date.text)
        assertEquals(DateKind.USE_BY, labeled.kind)
        assertEquals("Use by", labeled.labelWords)
    }

    private companion object {
        fun date(text: String) = checkNotNull(CalendarDate.parse(text))
    }
}
