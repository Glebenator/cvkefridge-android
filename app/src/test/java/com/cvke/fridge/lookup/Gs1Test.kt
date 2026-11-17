package com.cvke.fridge.lookup

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.inventory.DateKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The GTIN and the date of GS1 data: element strings (GS1 DataMatrix) and GS1 Digital Link URIs (QR Code or Data
 * Matrix). The rules are in the GS1 General Specifications 26.0 and the GS1 Digital Link URI syntax 1.7.0.
 */
class Gs1Test {
    private val today = date("2026-11-17")

    private fun parse(raw: String, on: CalendarDate = today) = Gs1.parse(raw, on)

    @Test
    fun anElementStringGivesTheBarcodeAndTheExpirationDate() {
        assertEquals(
            Gs1.Data("3017620422003", date("2027-03-31"), DateKind.EXPIRATION),
            parse("0103017620422003" + "17270331" + "10ABC123"),
        )
    }

    @Test
    fun aVariableLengthElementStringEndsAtTheGroupSeparator() {
        // The lot number (10) has no predefined length, so a separator (FNC1, read as GS) ends it.
        assertEquals(
            Gs1.Data("9520123456788", date("2027-04-15"), DateKind.BEST_BEFORE),
            parse("0109520123456788" + "10LOT42" + GS + "15270415"),
        )
        // The reader accepts one separator after an element string of predefined length.
        assertEquals(date("2027-04-15"), parse("0109520123456788" + GS + "15270415")?.date)
        // The symbology identifier of GS1 DataMatrix and a separator at the start (the first FNC1).
        assertEquals("9520123456788", parse("]d2" + GS + "0109520123456788" + "17270415")?.barcode)
    }

    @Test
    fun dayZeroIsTheLastDayOfTheMonthWithLeapYears() {
        assertEquals(date("2027-03-31"), parse("0109520123456788" + "15270300")?.date)
        assertEquals(date("2027-02-28"), parse("0109520123456788" + "15270200")?.date)
        assertEquals(date("2028-02-29"), parse("0109520123456788" + "15280200")?.date)
    }

    @Test
    fun theExpirationDateComesBeforeTheBestBeforeDate() {
        val data = parse("0109520123456788" + "15270101" + "17270201")
        assertEquals(date("2027-02-01") to DateKind.EXPIRATION, data?.date to data?.dateKind)
    }

    @Test
    fun theCenturyPutsTheYearFrom49YearsBeforeTo50YearsAfterThisYear() {
        assertEquals(date("2076-01-01"), Gs1.date("760101", today))
        assertEquals(date("1977-01-01"), Gs1.date("770101", today))
        assertEquals(date("1977-01-01"), Gs1.date("770101", date("2026-01-01")))
        assertEquals(date("2101-01-01"), Gs1.date("010101", date("2099-06-01")))
        assertEquals(date("2050-01-01"), Gs1.date("500101", date("2099-06-01")))
        assertEquals(date("2149-12-31"), Gs1.date("491231", date("2099-06-01")))
    }

    @Test
    fun theHumanReadableFormHasTheSameData() {
        assertEquals(
            Gs1.Data("9520123456788", date("2027-03-31"), DateKind.EXPIRATION),
            parse("(01)09520123456788(17)270331(10)ABC"),
        )
    }

    @Test
    fun aDigitalLinkGivesTheGtinOfThePathAndTheDateOfTheQuery() {
        assertEquals(
            Gs1.Data("9520123456788", date("2027-03-31"), DateKind.EXPIRATION),
            parse("https://id.gs1.org/01/09520123456788?17=270331"),
        )
        // Any domain, path segments before the GTIN, key qualifiers after it, percent-encoding, and other parameters.
        assertEquals(
            Gs1.Data("9520123456788", date("2027-04-30"), DateKind.BEST_BEFORE),
            parse("https://brand.example/products/food/01/09520123456788/10/AB%2F12/21/9?linkType=all&15=270400"),
        )
        // A semicolon also separates the parameters, and the scheme can be in capital letters.
        assertEquals(date("2027-03-31"), parse("HTTPS://ID.GS1.ORG/01/09520123456788?3103=000500;17=270331")?.date)
        assertEquals(Gs1.Data("9520123456788", null, null), parse("https://id.gs1.org/01/09520123456788/"))
    }

    @Test
    fun aGtin8OrALegacyShortGtinGetsTheFormOfTheApp() {
        // A GTIN-8 has six zeroes at the start in GS1 data. It is the EAN-8 of the package.
        assertEquals("96385074", parse("0100000096385074")?.barcode)
        assertEquals("96385074", parse("https://id.gs1.org/01/00000096385074")?.barcode)
        // A GTIN-12 is the UPC-A, which the app keeps with a 0 at the start.
        assertEquals("0036000291452", parse("0100036000291452")?.barcode)
        // A Digital Link of an earlier version can have the GTIN with fewer than 14 digits.
        assertEquals("9520123456788", parse("https://example.com/01/9520123456788")?.barcode)
    }

    @Test
    fun aWebLinkWithNoGs1DataIsNotABarcode() {
        assertNull(parse("https://example.com/menu"))
        assertNull(parse("https://example.com/?17=270331"))
        assertNull(parse("https://example.com/01/abc"))
        // A path that is not a GTIN path, and a primary key that is not a GTIN.
        assertNull(parse("https://example.com/01/09520123456788/99/x"))
        assertNull(parse("https://id.gs1.org/414/9520123456788"))
        assertNull(parse("Hello"))
    }

    @Test
    fun badDataIsNotABarcode() {
        // A wrong check digit.
        assertNull(parse("0109520123456789" + "17270331"))
        assertNull(parse("https://id.gs1.org/01/09520123456789?17=270331"))
        // A cut GTIN and a cut date.
        assertNull(parse("01095201234567"))
        assertNull(parse("0109520123456788" + "1727"))
        // No GTIN, an AI that is not assigned, and the symbology identifier of a symbol that is not GS1.
        assertNull(parse("15270331" + "10ABC"))
        assertNull(parse("0109520123456788" + "04123"))
        assertNull(parse("]d1" + "0109520123456788"))
        assertNull(parse("0109520123456788" + "10" + GS + "17270331"))
    }

    @Test
    fun aDateThatDoesNotExistIsNoDateButTheGtinStays() {
        assertEquals(Gs1.Data("9520123456788", null, null), parse("0109520123456788" + "17270230"))
        assertEquals(Gs1.Data("9520123456788", null, null), parse("0109520123456788" + "17271301"))
        assertEquals(Gs1.Data("9520123456788", null, null), parse("https://id.gs1.org/01/09520123456788?17=2703"))
        // A wrong expiration date does not hide a correct best before date.
        assertEquals(date("2027-01-01"), parse("0109520123456788" + "17270230" + "15270101")?.date)
    }

    private companion object {
        const val GS = '\u001D'

        fun date(text: String) = checkNotNull(CalendarDate.parse(text))
    }
}
