package com.cvke.fridge.inventory

import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.util.Locale

/** A quantity that the person typed. */
sealed interface TypedQuantity {
    /** A quantity above 0, in thousandths. */
    data class Value(val thousandths: Long) : TypedQuantity

    /** Why the text is not a quantity. */
    enum class Error : TypedQuantity { EMPTY, NOT_A_NUMBER, TOO_MANY_DECIMALS, NOT_POSITIVE, TOO_LARGE }
}

/** Reads and writes a quantity as the text of a number field. The core keeps a quantity as whole thousandths. */
object QuantityText {
    private val number = Regex("[0-9]*[.]?[0-9]*")

    /** The Arabic decimal sign, which the locales ar and fa use. */
    private const val ARABIC_DECIMAL_SIGN = '٫'

    /**
     * The quantity in the [text]. The digits can be the digits of any script (for example Arabic-Indic, Persian,
     * Devanagari, or fullwidth digits), because the keyboard of the locale can type them. The decimal sign is a point,
     * a comma, or the Arabic decimal sign, because the decimal keyboard of some phones has only one of them. The text
     * has no sign for thousands. The largest quantity is 99999.999.
     */
    fun parse(text: String): TypedQuantity {
        val trimmed = ascii(text.trim())
        if (trimmed.isEmpty()) return TypedQuantity.Error.EMPTY
        if (!number.matches(trimmed) || trimmed.none { it in '0'..'9' }) return TypedQuantity.Error.NOT_A_NUMBER
        if (trimmed.substringAfter('.', "").length > 3) return TypedQuantity.Error.TOO_MANY_DECIMALS
        if (trimmed.substringBefore('.').trimStart('0').length > 5) return TypedQuantity.Error.TOO_LARGE
        val value = BigDecimal(if (trimmed.startsWith('.')) "0$trimmed" else trimmed).movePointRight(3).longValueExact()
        return if (value <= 0) TypedQuantity.Error.NOT_POSITIVE else TypedQuantity.Value(value)
    }

    /**
     * The [text] with ASCII digits and a point for each decimal sign that [parse] accepts. Other characters do not
     * change. The text goes by code points, so that a digit outside the Basic Multilingual Plane is one digit.
     */
    private fun ascii(text: String): String = buildString(text.length) {
        var index = 0
        while (index < text.length) {
            val point = text.codePointAt(index)
            when {
                Character.getType(point) == Character.DECIMAL_DIGIT_NUMBER.toInt() -> append('0' + Character.digit(point, 10))
                point == ','.code || point == ARABIC_DECIMAL_SIGN.code -> append('.')
                else -> appendCodePoint(point)
            }
            index += Character.charCount(point)
        }
    }

    /**
     * The text of a quantity for a number field: no zeros at the end, and the digits and the decimal sign of the
     * [locale], so that the field agrees with the quantity on the cards. [parse] reads each text that this gives. When
     * [parse] cannot read the digits or the decimal sign of the locale, the text has ASCII digits or a point.
     */
    fun format(thousandths: Long, locale: Locale = Locale.ROOT): String {
        val symbols = DecimalFormatSymbols.getInstance(locale)
        val zero = symbols.zeroDigit.takeIf(::isZeroOfDigits) ?: '0'
        val sign = symbols.decimalSeparator.takeIf { it == '.' || it == ',' || it == ARABIC_DECIMAL_SIGN } ?: '.'
        val plain = BigDecimal.valueOf(thousandths, 3).stripTrailingZeros().toPlainString()
        return buildString(plain.length) {
            for (char in plain) {
                append(
                    when (char) {
                        in '0'..'9' -> zero + (char - '0')
                        '.' -> sign
                        else -> char
                    },
                )
            }
        }
    }

    /** True when [zero] and the nine characters after it are the decimal digits 0 to 9 of one script. */
    private fun isZeroOfDigits(zero: Char): Boolean = (0..9).all { value ->
        val char = zero + value
        Character.getType(char) == Character.DECIMAL_DIGIT_NUMBER.toInt() && Character.digit(char, 10) == value
    }
}
