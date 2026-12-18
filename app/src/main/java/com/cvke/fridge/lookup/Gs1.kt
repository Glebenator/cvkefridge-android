// Read product identifiers and dates from GS1 codes.
package com.cvke.fridge.lookup

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.inventory.DateKind

object Gs1 {
    data class Data(val barcode: String, val date: CalendarDate?, val dateKind: DateKind?)

    fun parse(raw: String, today: CalendarDate): Data? {
        val values = if (WEB_URI.containsMatchIn(raw)) digitalLink(raw.trim()) else elementStrings(raw)
        values ?: return null
        val barcode = values["01"]?.let(Barcodes::fromGtin14) ?: return null
        val expiration = values["17"]?.let { date(it, today) }
        val bestBefore = values["15"]?.let { date(it, today) }
        return when {
            expiration != null -> Data(barcode, expiration, DateKind.EXPIRATION)
            bestBefore != null -> Data(barcode, bestBefore, DateKind.BEST_BEFORE)
            else -> Data(barcode, null, null)
        }
    }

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

    private fun elementStrings(raw: String): Map<String, String>? {
        var text = raw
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

    private fun qualifiersFollow(segments: List<String>, from: Int): Boolean {
        val rest = segments.drop(from)
        if (rest.size % 2 != 0) return false
        val keys = rest.chunked(2).map { it[0] }
        val positions = keys.map { GTIN_QUALIFIERS.indexOf(it) }
        return positions.all { it >= 0 } && positions.zipWithNext().all { (a, b) -> a < b }
    }

    private val INVALID_ESCAPE = Regex("%(?![0-9A-Fa-f]{2})")

    private fun percentDecoded(text: String): String? = runCatching {
        if (INVALID_ESCAPE.containsMatchIn(text)) return null
        java.net.URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")
    }.getOrNull()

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

    private val AI_LENGTHS: Map<String, Int> = buildMap {
        "00 01 02 03 10 11 12 13 15 16 17 20 21 22 30 37 90 91 92 93 94 95 96 97 98 99".split(' ').forEach { put(it, 2) }
        "23 24 25 40 41 42 71".split(' ').forEach { put(it, 3) }
        "31 32 33 34 35 36 39 43 70 72 80 81 82".split(' ').forEach { put(it, 4) }
    }

    private val PREDEFINED_LENGTHS: Map<String, Int> = buildMap {
        put("00", 20)
        listOf("01", "02", "03", "41").forEach { put(it, 16) }
        listOf("11", "12", "13", "15", "16", "17").forEach { put(it, 8) }
        put("20", 4)
        listOf("31", "32", "33", "34", "35", "36").forEach { put(it, 10) }
    }
}
