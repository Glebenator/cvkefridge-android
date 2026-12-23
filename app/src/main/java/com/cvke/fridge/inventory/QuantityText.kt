// Convert between local quantity text and thousandths of a unit.
package com.cvke.fridge.inventory

import java.math.BigDecimal

sealed interface TypedQuantity {
    data class Value(val thousandths: Long) : TypedQuantity

    enum class Error : TypedQuantity { EMPTY, NOT_A_NUMBER, TOO_MANY_DECIMALS, NOT_POSITIVE, TOO_LARGE }
}

object QuantityText {
    const val MAX_THOUSANDTHS = 99_999_999L
    private val number = Regex("[0-9]*[.]?[0-9]*")

    fun parse(text: String): TypedQuantity {
        val trimmed = text.trim().replace(',', '.').replace('\u066B', '.').map {
            it.digitToIntOrNull()?.digitToChar() ?: it
        }.joinToString("")
        if (trimmed.isEmpty()) return TypedQuantity.Error.EMPTY
        if (!number.matches(trimmed) || trimmed.none(Char::isDigit)) return TypedQuantity.Error.NOT_A_NUMBER
        if (trimmed.substringAfter('.', "").length > 3) return TypedQuantity.Error.TOO_MANY_DECIMALS
        if (trimmed.substringBefore('.').trimStart('0').length > 5) return TypedQuantity.Error.TOO_LARGE
        val value = BigDecimal(if (trimmed.startsWith('.')) "0$trimmed" else trimmed).movePointRight(3).longValueExact()
        return if (value <= 0) TypedQuantity.Error.NOT_POSITIVE else TypedQuantity.Value(value)
    }

    fun format(thousandths: Long, decimalSeparator: Char = '.'): String =
        BigDecimal.valueOf(thousandths, 3).stripTrailingZeros().toPlainString().replace('.', decimalSeparator)
}
