package com.cvke.fridge.inventory

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.DecimalFormatSymbols
import java.util.Locale

/** The text of a quantity field, to and from thousandths. */
class QuantityTextTest {
    @Test
    fun aNumberWithAPointOrACommaIsAQuantity() {
        assertEquals(TypedQuantity.Value(1_000), QuantityText.parse("1"))
        assertEquals(TypedQuantity.Value(1_500), QuantityText.parse(" 1.5 "))
        assertEquals(TypedQuantity.Value(1_500), QuantityText.parse("1,5"))
        assertEquals(TypedQuantity.Value(250), QuantityText.parse(".25"))
        assertEquals(TypedQuantity.Value(2_000), QuantityText.parse("2."))
        assertEquals(TypedQuantity.Value(1), QuantityText.parse("0.001"))
        assertEquals(TypedQuantity.Value(99_999_999), QuantityText.parse("099999.999"))
    }

    @Test
    fun otherTextHasAReason() {
        assertEquals(TypedQuantity.Error.EMPTY, QuantityText.parse("  "))
        assertEquals(TypedQuantity.Error.NOT_A_NUMBER, QuantityText.parse("two"))
        assertEquals(TypedQuantity.Error.NOT_A_NUMBER, QuantityText.parse("."))
        assertEquals(TypedQuantity.Error.NOT_A_NUMBER, QuantityText.parse("-1"))
        assertEquals(TypedQuantity.Error.NOT_A_NUMBER, QuantityText.parse("1.2.3"))
        assertEquals(TypedQuantity.Error.NOT_A_NUMBER, QuantityText.parse("1 000"))
        assertEquals(TypedQuantity.Error.TOO_MANY_DECIMALS, QuantityText.parse("0.0001"))
        assertEquals(TypedQuantity.Error.NOT_POSITIVE, QuantityText.parse("0"))
        assertEquals(TypedQuantity.Error.NOT_POSITIVE, QuantityText.parse("0,000"))
        assertEquals(TypedQuantity.Error.TOO_LARGE, QuantityText.parse("100000"))
    }

    @Test
    fun theTextOfAQuantityHasNoZerosAtTheEnd() {
        assertEquals("1", QuantityText.format(1_000))
        assertEquals("1.5", QuantityText.format(1_500))
        assertEquals("0,125", QuantityText.format(125, locale = Locale.GERMANY))
        assertEquals("600", QuantityText.format(600_000))
    }

    @Test
    fun theDigitsOfOtherScriptsAndTheArabicDecimalSignAreAQuantity() {
        // Arabic-Indic digits and the Arabic decimal sign (U+066B): "1.5".
        assertEquals(TypedQuantity.Value(1_500), QuantityText.parse("١٫٥"))
        // Persian digits: "1.5".
        assertEquals(TypedQuantity.Value(1_500), QuantityText.parse("۱٫۵"))
        // Devanagari digits: "12".
        assertEquals(TypedQuantity.Value(12_000), QuantityText.parse("१२"))
        // Fullwidth digits: "12".
        assertEquals(TypedQuantity.Value(12_000), QuantityText.parse("１２"))
        // Mathematical bold digits, outside the Basic Multilingual Plane: "2.5".
        assertEquals(TypedQuantity.Value(2_500), QuantityText.parse("𝟐.𝟓"))
        // The limits do not change.
        assertEquals(TypedQuantity.Error.TOO_LARGE, QuantityText.parse("١٠٠٠٠٠"))
        assertEquals(TypedQuantity.Error.TOO_MANY_DECIMALS, QuantityText.parse("٠٫٠٠٠١"))
        assertEquals(TypedQuantity.Error.NOT_POSITIVE, QuantityText.parse("٠"))
    }

    @Test
    fun signsForThousandsAndOtherTextAreNotANumber() {
        // The Arabic thousands sign (U+066C), a space, and an apostrophe.
        assertEquals(TypedQuantity.Error.NOT_A_NUMBER, QuantityText.parse("1٬000"))
        assertEquals(TypedQuantity.Error.NOT_A_NUMBER, QuantityText.parse("1 000"))
        assertEquals(TypedQuantity.Error.NOT_A_NUMBER, QuantityText.parse("1'000"))
        assertEquals(TypedQuantity.Error.NOT_A_NUMBER, QuantityText.parse("١a"))
        assertEquals(TypedQuantity.Error.NOT_A_NUMBER, QuantityText.parse("٫"))
    }

    @Test
    fun theTextOfALocaleHasItsDigitsAndItsDecimalSign() {
        val arabic = Locale.forLanguageTag("ar-EG")
        val symbols = DecimalFormatSymbols.getInstance(arabic)
        val zero = symbols.zeroDigit
        assertEquals("${zero + 1}${symbols.decimalSeparator}${zero + 5}", QuantityText.format(1_500, arabic))
        assertEquals(TypedQuantity.Value(1_500), QuantityText.parse(QuantityText.format(1_500, arabic)))
        assertEquals(TypedQuantity.Value(1), QuantityText.parse(QuantityText.format(1, arabic)))
    }

    @Test
    fun theTextOfEachLocaleIsReadAsTheSameQuantity() {
        for (locale in Locale.getAvailableLocales()) {
            for (thousandths in listOf(1L, 1_500L, 99_999_999L)) {
                val text = QuantityText.format(thousandths, locale)
                assertEquals("$locale: $text", TypedQuantity.Value(thousandths), QuantityText.parse(text))
            }
        }
    }
}
