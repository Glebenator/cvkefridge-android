// Check product barcodes and convert them to a common form.
package com.cvke.fridge.lookup

object Barcodes {
    enum class Format { EAN_13, EAN_8, UPC_A, UPC_E }

    enum class Problem {
        NOT_A_BARCODE,

        WRONG_CHECK_DIGIT,
    }

    sealed interface Typed {
        data class Valid(val barcode: String) : Typed

        data class Invalid(val problem: Problem) : Typed
    }

    fun parseTyped(text: String): Typed {
        if (text.any { !isDigit(it) && it != ' ' && it != '-' }) return Typed.Invalid(Problem.NOT_A_BARCODE)
        val digits = text.filter(::isDigit)
        if (digits.length !in LENGTHS) return Typed.Invalid(Problem.NOT_A_BARCODE)
        val barcode = canonical(digits) ?: upcE(digits)
        return barcode?.let(Typed::Valid) ?: Typed.Invalid(Problem.WRONG_CHECK_DIGIT)
    }

    fun fromScan(format: Format, raw: String): String? {
        if (raw.isEmpty() || !raw.all(::isDigit)) return null
        return when (format) {
            Format.UPC_E -> when (raw.length) {
                8 -> upcE(raw)
                6 -> upcABody("0$raw").let { "0$it${checkDigit(it)}" }
                else -> null
            }
            Format.EAN_8 -> raw.takeIf { it.length == 8 }?.let(::canonical)
            Format.EAN_13, Format.UPC_A -> raw.takeIf { it.length == 12 || it.length == 13 }?.let(::canonical)
        }
    }

    fun normalize(text: String): String? = (parseTyped(text) as? Typed.Valid)?.barcode

    fun fromGtin14(digits: String): String? {
        if (digits.length != 14 || !hasValidCheckDigit(digits)) return null
        return if (digits.startsWith("000000")) digits.drop(6) else canonical(digits)
    }

    fun hasValidCheckDigit(digits: String): Boolean =
        digits.length >= 2 && digits.all(::isDigit) && checkDigit(digits.dropLast(1)) == digits.last().digitToInt()

    fun expandUpcE(digits: String): String? {
        if (digits.length != 8 || !digits.all(::isDigit) || digits[0] !in "01") return null
        val upcA = upcABody(digits) + digits[7]
        return upcA.takeIf(::hasValidCheckDigit)
    }

    private fun checkDigit(body: String): Int {
        val sum = body.reversed().withIndex().sumOf { (index, char) -> char.digitToInt() * if (index % 2 == 0) 3 else 1 }
        return (10 - sum % 10) % 10
    }

    private fun upcABody(digits: String): String {
        val d = digits
        return d[0] + when (d[6]) {
            '0', '1', '2' -> "${d[1]}${d[2]}${d[6]}0000${d[3]}${d[4]}${d[5]}"
            '3' -> "${d[1]}${d[2]}${d[3]}00000${d[4]}${d[5]}"
            '4' -> "${d[1]}${d[2]}${d[3]}${d[4]}00000${d[5]}"
            else -> "${d[1]}${d[2]}${d[3]}${d[4]}${d[5]}0000${d[6]}"
        }
    }

    private fun upcE(digits: String): String? = expandUpcE(digits)?.let { "0$it" }

    private fun canonical(digits: String): String? {
        if (!hasValidCheckDigit(digits)) return null
        return when (digits.length) {
            12 -> "0$digits"
            14 -> if (digits[0] == '0') digits.drop(1) else digits
            else -> digits
        }
    }

    private fun isDigit(char: Char) = char in '0'..'9'

    private val LENGTHS = setOf(8, 12, 13, 14)
}
