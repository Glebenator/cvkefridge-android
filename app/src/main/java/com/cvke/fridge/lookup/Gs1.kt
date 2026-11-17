package com.cvke.fridge.lookup

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.inventory.DateKind

/**
 * The GS1 data of a 2D barcode: a GS1 DataMatrix, or a QR Code or a Data Matrix with a GS1 Digital Link URI. The app
 * takes the GTIN (application identifier 01) for the product lookup, and the expiration date (17) or the best before
 * date (15).
 *
 * The rules come from the GS1 General Specifications, release 26.0 (January 2026), and the GS1 Digital Link standard:
 * URI syntax, release 1.7.0 (August 2026):
 *
 * - An element string is an application identifier (AI) and its data. The first two digits of the AI give its length:
 *   2, 3, or 4 digits. The element strings of the AIs in table 7-6 (00, 01, 02, 03, 11, 12, 13, 15, 16, 17, 20, 31 to
 *   36, 41) have a predefined length. All other element strings end at a separator (FNC1, transmitted as the control
 *   character GS, ASCII 29) or at the end of the data (section 7.8). The reader accepts one separator after any element
 *   string.
 * - A date is YYMMDD. Day 00 is the last day of the month, with leap years (sections 3.4.5 and 3.4.7). The year is
 *   from 49 years before to 50 years after the current year (section 7.12).
 * - The GTIN has 14 digits and a GS1 check digit (section 7.9).
 * - A GS1 Digital Link URI can have any domain and any path segments before `/01/<gtin>`. Key qualifiers (22, 10, 21,
 *   235) can follow the GTIN in the path. The dates are in the query string as `15=YYMMDD` and `17=YYMMDD`, separated
 *   by `&` or `;`. A GTIN with fewer than 14 digits is a legacy form that the reader also accepts.
 *
 * A web link with no GS1 data is not a barcode for the app: the result is null. The app never opens such a link.
 *
 * The shared specification has no rule for GS1 data yet. These rules must go into it with the rules of [Barcodes].
 */
object Gs1 {
    /**
     * What a GS1 barcode gives the app.
     *
     * @property barcode The GTIN in the form of [Barcodes].
     * @property date The expiration date, or else the best before date, or null when the barcode has no valid date.
     * @property dateKind [DateKind.EXPIRATION] for AI 17, [DateKind.BEST_BEFORE] for AI 15, or null with no date.
     */
    data class Data(val barcode: String, val date: CalendarDate?, val dateKind: DateKind?)

    /**
     * The GS1 data of the [raw] value of a 2D barcode, or null when it is not GS1 data with a valid GTIN. [today] gives
     * the century of a two-digit year.
     */
    fun parse(raw: String, today: CalendarDate): Data? {
        val values = if (WEB_URI.containsMatchIn(raw)) digitalLink(raw.trim()) else elementStrings(raw)
        values ?: return null
        val gtin = values["01"]?.takeIf { it.length == 14 && it.all(::isDigit) && Barcodes.hasValidCheckDigit(it) } ?: return null
        val barcode = Barcodes.fromGtin14(gtin) ?: return null
        val expiration = values["17"]?.let { date(it, today) }
        val bestBefore = values["15"]?.let { date(it, today) }
        return when {
            expiration != null -> Data(barcode, expiration, DateKind.EXPIRATION)
            bestBefore != null -> Data(barcode, bestBefore, DateKind.BEST_BEFORE)
            else -> Data(barcode, null, null)
        }
    }

    /**
     * The date of a YYMMDD value, or null when it is not a date. Day 00 is the last day of the month. The century puts
     * the year from 49 years before to 50 years after the year of [today].
     */
    fun date(text: String, today: CalendarDate): CalendarDate? {
        if (text.length != 6 || !text.all(::isDigit)) return null
        val yy = text.substring(0, 2).toInt()
        val month = text.substring(2, 4).toInt()
        val day = text.substring(4, 6).toInt()
        if (month !in 1..12) return null
        val century = today.year / 100 * 100
        val year = when (yy - today.year % 100) {
            in 51..99 -> century - 100 + yy
            in -99..-50 -> century + 100 + yy
            else -> century + yy
        }
        return if (day == 0) lastDayOfMonth(year, month) else CalendarDate.of(year, month, day)
    }

    /** The values of the element strings, by AI, or null when the text is not GS1 element strings. */
    private fun elementStrings(raw: String): Map<String, String>? {
        var text = raw
        // A reader can give the symbology identifier of a GS1 symbol first: GS1 DataMatrix, GS1 QR Code, GS1 DataBar,
        // or GS1-128. Another identifier is not GS1 data.
        if (text.startsWith("]")) {
            if (text.length < 3 || text.substring(0, 3) !in GS1_SYMBOLOGIES) return null
            text = text.substring(3)
        }
        text = text.trimStart(GS)
        if (text.startsWith("(")) return humanReadable(text)
        val values = LinkedHashMap<String, String>()
        var index = 0
        while (index < text.length) {
            val prefix = text.substring(index, minOf(index + 2, text.length))
            val aiLength = AI_LENGTHS[prefix] ?: return null
            if (index + aiLength > text.length) return null
            val ai = text.substring(index, index + aiLength)
            if (!ai.all(::isDigit)) return null
            val start = index + aiLength
            val fixed = PREDEFINED_LENGTHS[prefix]
            val end = if (fixed != null) {
                (index + fixed).takeIf { it <= text.length } ?: return null
            } else {
                text.indexOf(GS, start).takeIf { it >= 0 } ?: text.length
            }
            val value = text.substring(start, end)
            if (value.isEmpty() || value.any { it == GS || it.code !in 33..126 }) return null
            values.putIfAbsent(ai, value)
            index = end
            if (index < text.length && text[index] == GS) index++
        }
        return values.takeIf { it.isNotEmpty() }
    }

    /** The values of the human-readable form, for example "(01)09520123456788(17)270331". */
    private fun humanReadable(text: String): Map<String, String>? {
        val values = LinkedHashMap<String, String>()
        var index = 0
        while (index < text.length) {
            val match = HRI_ELEMENT.matchAt(text, index) ?: return null
            values.putIfAbsent(match.groupValues[1], match.groupValues[2])
            index = match.range.last + 1
        }
        return values.takeIf { it.isNotEmpty() }
    }

    /**
     * The values of a GS1 Digital Link URI with a GTIN, or null for another URI. The GTIN is the value after the first
     * path segment "01" that the key qualifiers of a GTIN can follow.
     */
    private fun digitalLink(uri: String): Map<String, String>? {
        val afterScheme = uri.substring(uri.indexOf("://") + 3)
        val withoutFragment = afterScheme.substringBefore('#')
        val pathAndQuery = withoutFragment.dropWhile { it != '/' && it != '?' }
        val path = pathAndQuery.substringBefore('?')
        val query = if ('?' in pathAndQuery) pathAndQuery.substringAfter('?') else ""
        val segments = path.split('/').filter { it.isNotEmpty() }.map { percentDecoded(it) ?: return null }
        val values = LinkedHashMap<String, String>()
        val gtinIndex = segments.indices.firstOrNull { index ->
            segments[index] == "01" && index + 1 < segments.size && qualifiersFollow(segments, index + 2) &&
                segments[index + 1].let { it.length in LEGACY_GTIN_LENGTHS && it.all(::isDigit) }
        } ?: return null
        values["01"] = segments[gtinIndex + 1].padStart(14, '0')
        for (parameter in query.split('&', ';')) {
            val key = percentDecoded(parameter.substringBefore('=')) ?: continue
            val value = percentDecoded(parameter.substringAfter('=', "")) ?: continue
            if (key in DATE_AIS && key !in values) values[key] = value
        }
        return values
    }

    /** True when the path segments from [from] are pairs of the key qualifiers of a GTIN, in their order. */
    private fun qualifiersFollow(segments: List<String>, from: Int): Boolean {
        val rest = segments.drop(from)
        if (rest.size % 2 != 0) return false
        val keys = rest.chunked(2).map { it[0] }
        val positions = keys.map { GTIN_QUALIFIERS.indexOf(it) }
        return positions.all { it >= 0 } && positions.zipWithNext().all { (a, b) -> a < b }
    }

    private fun percentDecoded(text: String): String? {
        if ('%' !in text) return text
        val bytes = java.io.ByteArrayOutputStream()
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (char == '%') {
                val hex = text.substring(index + 1).take(2)
                if (hex.length != 2 || !hex.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
                val byte = hex.toInt(16)
                bytes.write(byte)
                index += 3
            } else {
                bytes.write(char.toString().toByteArray(Charsets.UTF_8))
                index++
            }
        }
        return bytes.toString(Charsets.UTF_8.name())
    }

    private fun lastDayOfMonth(year: Int, month: Int): CalendarDate? =
        (31 downTo 28).firstNotNullOfOrNull { CalendarDate.of(year, month, it) }

    private fun isDigit(char: Char) = char in '0'..'9'

    private const val GS = '\u001D'

    private val WEB_URI = Regex("^\\s*[Hh][Tt][Tt][Pp][Ss]?://")
    private val HRI_ELEMENT = Regex("\\((\\d{2,4})\\)([^()]+)")
    private val GS1_SYMBOLOGIES = setOf("]d2", "]Q3", "]e0", "]C1")
    private val DATE_AIS = setOf("15", "17")
    private val GTIN_QUALIFIERS = listOf("22", "10", "21", "235")
    private val LEGACY_GTIN_LENGTHS = setOf(8, 12, 13, 14)

    /**
     * The number of digits of an AI, by its first two digits. From the GS1 Application Identifiers of
     * ref.gs1.org (GS1_Application_Identifiers.jsonld, read on 17 November 2026). Other first digits are not assigned.
     */
    private val AI_LENGTHS: Map<String, Int> = buildMap {
        "00 01 02 03 10 11 12 13 15 16 17 20 21 22 30 37 90 91 92 93 94 95 96 97 98 99".split(' ').forEach { put(it, 2) }
        "23 24 25 40 41 42 71".split(' ').forEach { put(it, 3) }
        "31 32 33 34 35 36 39 43 70 72 80 81 82".split(' ').forEach { put(it, 4) }
    }

    /** Table 7-6: the number of characters of the AI and its data, for the element strings of predefined length. */
    private val PREDEFINED_LENGTHS: Map<String, Int> = buildMap {
        put("00", 20)
        listOf("01", "02", "03", "41").forEach { put(it, 16) }
        listOf("11", "12", "13", "15", "16", "17").forEach { put(it, 8) }
        put("20", 4)
        listOf("31", "32", "33", "34", "35", "36").forEach { put(it, 10) }
    }
}
