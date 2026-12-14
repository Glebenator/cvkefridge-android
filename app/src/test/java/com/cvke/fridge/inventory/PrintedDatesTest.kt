package com.cvke.fridge.inventory

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.DateType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The printed date in the text that the camera read on a package. Today is 17 November 2026 in each test. */
class PrintedDatesTest {
    private val today = date("2026-11-17")

    private fun read(vararg lines: String, order: DateOrder = DateOrder.DAY_FIRST) = PrintedDates.read(lines.toList(), today, order)

    private fun dates(vararg lines: String, order: DateOrder = DateOrder.DAY_FIRST) = read(*lines, order = order).map { it.date.text }

    @Test
    fun theLabelWordsGiveTheDateTypeAndADateWithNoWordsHasNone() {
        // ADR 0014: "use by" and "expiration date" are a use-by date, and "best before" is a best-before date.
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
        // A number above 12 is the day.
        assertEquals(listOf("2027-03-13"), dates("03/13/2027"))
        assertEquals(listOf("2027-03-13"), dates("13/03/2027", order = DateOrder.MONTH_FIRST))
        // The same day and month give one date.
        assertEquals(listOf("2027-05-05"), dates("05/05/27"))
    }

    @Test
    fun aYearOfTwoDigitsCanComeFirst() {
        // With the year last, 2015 is too long ago and 27 is not a month: only the year first gives a date.
        assertEquals(listOf("2027-03-15"), dates("27-03-15"))
        assertEquals(listOf("2027-03-15"), dates("27.03.15"))
        assertEquals(listOf("2027-03-15"), dates("27/03/15"))
        assertEquals(listOf("2027-03-15"), dates("EXP 27 03 15"))
        assertEquals(listOf("2027-03-15"), dates("27-03-15", order = DateOrder.MONTH_FIRST))
        // 30 February does not exist, but the year first gives 27 February 2030.
        assertEquals(listOf("2030-02-27"), dates("30/02/27"))
        // Both forms give a date that is not long ago: both are candidates, the form of the locale first.
        assertEquals(listOf("2030-04-27", "2027-04-30"), dates("27.04.30"))
        val onFirstJune2021 = PrintedDates.read(listOf("22.04.30"), date("2021-06-01"), DateOrder.DAY_FIRST)
        assertEquals(listOf("2030-04-22", "2022-04-30"), onFirstJune2021.map { it.date.text })
        // A year first that gives a date long ago does not add a candidate to a correct DD.MM.YY date.
        assertEquals(listOf("2027-03-25"), dates("25.03.27"))
        assertEquals(listOf("2027-03-25"), dates("BB 25/03/27"))
        assertEquals(listOf("2027-04-03", "2027-03-04"), dates("03/04/27"))
        // When the form of the locale gives a date long ago, the date with the year first comes first.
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
        // A year of four digits, then the month.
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
        // A full date with the year first is one date, not a month.
        assertEquals(listOf("2027-03-15"), dates("2027.03.15"))
        assertEquals(listOf("2027-03-15"), dates("EXP 2027 03 15"))
        // A space, or a month of one digit after a dot, needs a label word: a number and a count have the same form.
        assertEquals(emptyList<String>(), dates("2027 03"))
        assertEquals(emptyList<String>(), dates("2027.3"))
        assertEquals(emptyList<String>(), dates("2027.13"))
        assertEquals(emptyList<String>(), dates("1998.03"))
        // A price and a weight have the form of a month and a year of two digits. With no label word, they are not dates.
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
        // A month name with a year and no day.
        assertEquals(listOf("2027-03-31"), dates("MÄR 2027"))
        assertEquals(listOf("2027-03-31"), dates("mars 2027"))
        val end = read("À consommer de préférence avant fin mars 2027").single()
        assertEquals(DateKind.BEST_BEFORE to "2027-03-31", end.kind to end.date.text)
    }

    @Test
    fun aMonthNameWithTwoDigitsCanBeTheYearOrTheDay() {
        assertEquals(listOf("2027-03-31", "2027-03-27"), dates("BEST BY MAR 27"))
        assertEquals(emptyList<String>(), dates("MAR 27"))
        // A single-digit day or an ordinal without a year needs a label and gives that day in the nearest year.
        val singleDigit = read("BEST BY NOV 5").single()
        assertEquals("2026-11-05", singleDigit.date.text)
        assertTrue(singleDigit.yearAssumed)
        assertFalse(singleDigit.monthOnly)
        assertEquals(listOf("2026-11-05"), dates("BEST BY NOV 5th"))
        assertEquals(emptyList<String>(), dates("NOV 5"))
        // Two digits that would be a year long ago ("18" -> 2018) are only treated as the day when valid as a day.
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
        // With no year, the year puts the date nearest to today.
        val noYear = read("BEST BEFORE JA 30").single()
        assertEquals("2027-01-30", noYear.date.text)
        assertTrue(noYear.yearAssumed)
        // A date with no year needs a label word.
        assertEquals(emptyList<String>(), dates("JA 30"))
        assertEquals(emptyList<String>(), dates("12 MAR"))
        // The French words after the date of a packaging date.
        assertEquals(emptyList<String>(), dates("Packaged on", "26 NO 10", "Empaqueté le"))
        assertEquals(emptyList<String>(), dates("26 NO 10 EMPAQUETÉ LE"))
    }

    @Test
    fun dotMatrixOcrQuirksCanadianSpacingCaseDigitConfusionsAndYearMonthNameDay() {
        // Real Canadian yellow bottle format with bilingual label, timestamp/lot line below, extra spaces or separators.
        val bottle = read("BEST BEFORE/MEILLEUR AVANT", "2027  JA  10", "23:46/22 A173204E").single()
        assertEquals("2027-01-10", bottle.date.text)
        assertEquals(DateKind.BEST_BEFORE, bottle.kind)

        // Punctuation/mixed case from dot-matrix OCR on Canadian dates with a year.
        assertEquals(listOf("2027-01-10"), dates("2027: JA 10"))
        assertEquals(listOf("2027-01-10"), dates("2027-JA-10"))
        assertEquals(listOf("2027-01-10"), dates("2027 Ja 10"))
        // Lowercase Spanish/French prepositions with numbers do not false-match Canadian codes.
        assertEquals(emptyList<String>(), dates("20 al 30"))
        assertEquals(emptyList<String>(), dates("25 de 10"))

        // OCR digit lookalikes (O -> 0, I/l -> 1) inside numeric tokens, while leaving words & units untouched.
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

        // Four-digit year followed by month name and day (YYYY MMM DD).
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
        // A word that only starts like a label word is not a label word.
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
        // A lot word before its own number is not about the date after that number.
        assertEquals(listOf("2027-03-13"), dates("LOT 4711 13.03.27"))
        // A lot word after the date is about the number after it.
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
        // A year far from today is not an expiry date.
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
        // Issue #8: when the same date appears unlabeled first and labeled second, the labeled candidate stays.
        val labeled = read("2026-11-18", "", "Use by 2026-11-18").single()
        assertEquals("2026-11-18", labeled.date.text)
        assertEquals(DateKind.USE_BY, labeled.kind)
        assertEquals("Use by", labeled.labelWords)
    }

    private companion object {
        fun date(text: String) = checkNotNull(CalendarDate.parse(text))
    }
}
