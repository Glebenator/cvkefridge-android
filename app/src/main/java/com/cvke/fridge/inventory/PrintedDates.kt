package com.cvke.fridge.inventory

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.DateType
import kotlin.math.abs
import kotlinx.serialization.Serializable

/**
 * The kind of a printed date, from the words of the label or from GS1 data. The date scanner and the scan of a GS1
 * barcode show it, and its [dateType] goes into the form with the date.
 */
@Serializable
enum class DateKind {
    /** "Use by", "à consommer jusqu'au", "zu verbrauchen bis", "te gebruiken tot". */
    USE_BY,

    /** "Best before", "meilleur avant", "mindestens haltbar bis", "ten minste houdbaar tot". */
    BEST_BEFORE,

    /** "EXP", "expiry", "expiration date", and the expiration date of GS1 data (AI 17). */
    EXPIRATION,

    /** The label has no words that give the kind. */
    UNKNOWN;

    /**
     * The date type that the batch keeps (ADR 0014 in the cvkefridge repository): "use by" and "expiration date" are
     * [DateType.USE_BY], and "best before" is [DateType.BEST_BEFORE]. A date with no words has no date type: the app
     * does not guess it.
     */
    val dateType: DateType?
        get() = when (this) {
            USE_BY, EXPIRATION -> DateType.USE_BY
            BEST_BEFORE -> DateType.BEST_BEFORE
            UNKNOWN -> null
        }
}

/**
 * A printed date that the person accepted on the date scanner, for the form that opened the scanner.
 *
 * @property dateType The date type that the label words give, or null when the read has no such words, and for a date
 *   that the person entered on the scanner screen.
 */
data class ScannedDate(val date: CalendarDate, val dateType: DateType?)

/** The order of the day and the month in the short dates of the locale of the device. */
enum class DateOrder { DAY_FIRST, MONTH_FIRST }

/**
 * A date that the text of a package can give.
 *
 * @property text The read text that gives the date.
 * @property labelWords The label words for the date, as they were read, or null.
 * @property monthOnly True when the text has only a month and a year. The date is then the last day of that month.
 * @property yearAssumed True when the text has no year. The year is then the one that puts the date nearest to today.
 * @property longAgo True when the date is more than [PrintedDates.LONG_AGO_DAYS] days before today. The read can be wrong.
 */
data class DateCandidate(
    val date: CalendarDate,
    val kind: DateKind,
    val text: String,
    val labelWords: String?,
    val monthOnly: Boolean = false,
    val yearAssumed: Boolean = false,
    val longAgo: Boolean = false,
)

/**
 * Finds the printed date in the lines of text that the camera read on a package. The result is a list of candidates,
 * because a text can give more than one date. The person selects the date: the app never saves a read by itself.
 *
 * - Numbers: `DD.MM.YYYY`, `DD/MM/YYYY`, `DD-MM-YY`, `YYYY-MM-DD`, `YY-MM-DD`, and spaces in the place of the signs.
 *   When the day and the month can change places (`03/04/26`), both dates are candidates, in the order of the locale.
 *   A year of two digits can be first (`27-03-15`). When the year last also gives a date, the year first is a second
 *   candidate only when it is not long ago: `25.03.27` is only 25 March 2027.
 * - A month and a year (`MM/YYYY`, `MM.YY`, `YYYY.MM`, `END 03 2027`, `MAR 2027`): the last day of the month. `MM.YY`,
 *   `MM-YY`, and `YYYY MM` need a label word or "end", because a price, a weight, or a count has the same form.
 * - The names and the short names of the months in English, French, German, Dutch, Spanish, and Italian.
 * - The Canadian form: the year (optional), a month code of two capital letters, and the day (`27 JA 30` is 30 January
 *   2027). The codes are from the Canadian Food Inspection Agency: JA FE MR AL MA JN JL AU SE OC NO DE.
 * - A year of two digits is in the years 2000 to 2099.
 *
 * The label word nearest to the date gives its [DateKind]: before the date on its line, after it, or on the line above
 * or below when that line has no date. A date with the words of a packaging date, a production date, or a sell-by
 * date is not a candidate. A date right after the word of a lot number ("LOT 12.03.27") is not a candidate. A date with
 * no year needs a label word. A date that does not exist, or with a year more than [YEARS_BEFORE] years before or
 * [YEARS_AFTER] years after today, is not a candidate. Times (`12:30`) are not dates.
 *
 * Plain Kotlin with no Android types, so that the rule can go into the shared specification.
 */
object PrintedDates {
    const val LONG_AGO_DAYS = 30
    const val YEARS_BEFORE = 10
    const val YEARS_AFTER = 20

    /**
     * The candidates in the [lines]: the dates with a label word for an expiry date first, then the dates with no label
     * word, each group in the order of the text. Each date is in the list one time. [order] puts the two dates of
     * `03/04/26` in the order of the locale.
     */
    fun read(lines: List<String>, today: CalendarDate, order: DateOrder): List<DateCandidate> {
        val normalizedLines = lines.map(::normalizeOcrDigits)
        val found = normalizedLines.map { findDates(it, today, order) }
        val limit = checkNotNull(today.plusDays(-LONG_AGO_DAYS))
        val candidates = mutableListOf<DateCandidate>()
        found.forEachIndexed { index, dates ->
            val line = lines[index]
            val folded = fold(line)
            dates.forEachIndexed { position, date ->
                val beforeStart = dates.getOrNull(position - 1)?.range?.last?.plus(1) ?: 0
                val afterEnd = dates.getOrNull(position + 1)?.range?.first ?: line.length
                val before = folded.substring(beforeStart, date.range.first)
                val after = folded.substring(date.range.last + 1, afterEnd)
                val above = ((index - 1) downTo 0)
                    .firstOrNull { lines[it].any(Char::isLetterOrDigit) }
                    ?.takeIf { found[it].isEmpty() }
                    ?.let(lines::get)
                val below = ((index + 1) until lines.size)
                    .firstOrNull { lines[it].any(Char::isLetterOrDigit) }
                    ?.takeIf { found[it].isEmpty() }
                    ?.let(lines::get)
                // The label words as they were read: the folded text has one character for each read character.
                val label = nearestLabel(before, fromEnd = true, lots = true)?.let { it.first to line.substring(beforeStart, date.range.first).substring(it.second) }
                    ?: nearestLabel(after, fromEnd = false)?.let { it.first to line.substring(date.range.last + 1, afterEnd).substring(it.second) }
                    ?: above?.let { text -> nearestLabel(fold(text), fromEnd = true)?.let { it.first to text.substring(it.second) } }
                    ?: below?.let { text -> nearestLabel(fold(text), fromEnd = false)?.let { it.first to text.substring(it.second) } }
                val kind = when (val meaning = label?.first) {
                    is Meaning.Expiry -> meaning.kind
                    Meaning.NotExpiry, Meaning.Lot -> return@forEachIndexed
                    null -> DateKind.UNKNOWN
                }
                if (date.needsLabel && label == null && !END_WORD.containsMatchIn(before)) return@forEachIndexed
                for (value in date.values) {
                    candidates += DateCandidate(
                        date = value.date,
                        kind = kind,
                        text = line.substring(date.range.first, date.range.last + 1).trim(),
                        labelWords = label?.second?.trim(),
                        monthOnly = value.monthOnly,
                        yearAssumed = value.yearAssumed,
                        longAgo = value.date < limit,
                    )
                }
            }
        }
        return candidates.sortedBy { if (it.kind == DateKind.UNKNOWN) 1 else 0 }.distinctBy { it.date }
    }

    /** One date of a text. */
    private data class Value(val date: CalendarDate, val monthOnly: Boolean = false, val yearAssumed: Boolean = false)

    /** A date in a line: the place of its text, and its dates (two when the day and the month can change places). */
    private class FoundDate(val range: IntRange, val values: List<Value>, val needsLabel: Boolean = false)

    /** The dates in one line, in their order. Each part of the line belongs to one date at most. */
    private fun findDates(line: String, today: CalendarDate, order: DateOrder): List<FoundDate> {
        val folded = fold(line)
        val found = mutableListOf<FoundDate>()
        // The text of a date that does not exist ("31.02.2027") is also used: no shorter form reads a part of it.
        val used = mutableListOf<IntRange>()
        fun add(date: FoundDate?) {
            if (date == null || used.any { it.first <= date.range.last && date.range.first <= it.last }) return
            used += date.range
            if (date.values.isNotEmpty()) found += date
        }

        for (match in NUMBERS.findAll(folded)) add(numbers(match, today, order))
        for (match in DAY_MONTH_NAME.findAll(folded)) {
            val (day, name, year) = match.destructured
            add(dayDate(match.range, year.ifEmpty { null }, MONTHS.getValue(name), day.toInt(), today))
        }
        for (match in MONTH_NAME_DAY_YEAR.findAll(folded)) {
            val (name, day, year) = match.destructured
            add(dayDate(match.range, year, MONTHS.getValue(name), day.toInt(), today))
        }
        for (match in YEAR_MONTH_NAME_DAY.findAll(folded)) {
            val (year, name, day) = match.destructured
            add(dayDate(match.range, year, MONTHS.getValue(name), day.toInt(), today))
        }
        // The Canadian month codes are in capital letters (or Title Case when OCR drops case on a dated line). This
        // form comes after the month-name forms above, because a code is also a word: "JUSQU'AU 12 03 2027" has "AU 12".
        for (match in CANADIAN_WITH_YEAR.findAll(line)) {
            val (year, code, day) = match.destructured
            add(dayDate(match.range, year, CANADIAN_CODES.indexOf(code.uppercase()) + 1, day.toInt(), today))
        }
        for (match in CANADIAN_NO_YEAR.findAll(line)) {
            val (code, day) = match.destructured
            add(dayDate(match.range, null, CANADIAN_CODES.indexOf(code) + 1, day.toInt(), today))
        }
        for (match in MONTH_NAME_YEAR.findAll(folded)) {
            val (name, number, ordinal) = match.destructured
            if (ordinal.isNotEmpty() && number.length == 4) continue
            val month = MONTHS.getValue(name)
            val dayOnly = ordinal.isNotEmpty() || number.length == 1
            val asDay = if (number.length <= 2) dayDate(match.range, null, month, number.toInt(), today) else null
            // When two digits can be a day ("BEST BY NOV 18"), a past two-digit year more than a year ago (2018) is
            // not a plausible month-only expiry date and would only add a spurious candidate.
            val asMonth = if (dayOnly || (number.length == 2 && asDay != null && fullYear(number) < today.year - 1)) {
                null
            } else {
                monthEnd(fullYear(number), month, today)?.let { Value(it, monthOnly = true) }
            }
            val values = listOfNotNull(asMonth) + asDay?.values.orEmpty()
            add(FoundDate(match.range, values.distinctBy { it.date }, needsLabel = dayOnly || asDay != null))
        }
        for (match in MONTH_YEAR.findAll(folded)) {
            val (month, separator, year) = match.destructured
            val date = monthEnd(fullYear(year), month.toInt(), today) ?: continue
            // A price or a weight has the form "4.29". A slash or a year of four digits makes it a date.
            val needsLabel = year.length == 2 && '/' !in separator
            add(FoundDate(match.range, listOf(Value(date, monthOnly = true)), needsLabel))
        }
        // After the three numbers: "2027.03.15" is a full date, and no part of it is a month.
        for (match in YEAR_MONTH.findAll(folded)) {
            val (year, separator, month) = match.destructured
            val date = monthEnd(year.toInt(), month.toInt(), today) ?: continue
            // A space or a month of one digit after a dot can also be a count or a decimal number.
            val needsLabel = separator.isBlank() || (month.length == 1 && '.' in separator)
            add(FoundDate(match.range, listOf(Value(date, monthOnly = true)), needsLabel))
        }
        return found.sortedBy { it.range.first }
    }

    /** The dates of three numbers, for example "03/04/26". */
    private fun numbers(match: MatchResult, today: CalendarDate, order: DateOrder): FoundDate? {
        val a = match.groupValues[1]
        val b = match.groupValues[3]
        val c = match.groupValues[5]
        if (a.length == 4) {
            if (c.length > 2) return null
            return FoundDate(match.range, listOfNotNull(valid(a.toInt(), b.toInt(), c.toInt(), today)?.let(::Value)))
        }
        if (a.length > 2 || (c.length != 2 && c.length != 4)) return null
        val year = fullYear(c)
        val dayFirst = valid(year, b.toInt(), a.toInt(), today)
        val monthFirst = valid(year, a.toInt(), b.toInt(), today)
        val localeDates = (if (order == DateOrder.DAY_FIRST) listOf(dayFirst, monthFirst) else listOf(monthFirst, dayFirst)).filterNotNull().distinct()
        // "27-03-15": a year of two digits can also come first.
        val yearFirst = if (a.length == 2 && c.length == 2) valid(fullYear(a), b.toInt(), c.toInt(), today) else null
        val limit = checkNotNull(today.plusDays(-LONG_AGO_DAYS))
        val dates = when {
            yearFirst == null -> localeDates
            localeDates.isEmpty() -> listOf(yearFirst)
            // "25.03.27" on 17 November 2026 is 25 March 2027. The year first (27 March 2025) is long ago, and would
            // only add a wrong candidate.
            yearFirst < limit -> localeDates
            // "22.04.30" on 1 June 2021 can be 22 April 2030 or 30 April 2022: both are candidates. A date long ago
            // goes after a date that is not long ago.
            else -> (localeDates + yearFirst).distinct().sortedBy { it < limit }
        }
        return FoundDate(match.range, dates.map(::Value))
    }

    /** A date with a day. With no [year], the year is the one that puts the date nearest to today. */
    private fun dayDate(range: IntRange, year: String?, month: Int, day: Int, today: CalendarDate): FoundDate? {
        if (year != null) return FoundDate(range, listOfNotNull(valid(fullYear(year), month, day, today)?.let(::Value)))
        val nearest = (today.year - 1..today.year + 1)
            .mapNotNull { CalendarDate.of(it, month, day) }
            .minByOrNull { abs(today.daysUntil(it)) } ?: return null
        return FoundDate(range, listOf(Value(nearest, yearAssumed = true)), needsLabel = true)
    }

    private fun fullYear(text: String): Int = if (text.length == 2) 2000 + text.toInt() else text.toInt()

    private fun inWindow(year: Int, today: CalendarDate) = year in today.year - YEARS_BEFORE..today.year + YEARS_AFTER

    private fun valid(year: Int, month: Int, day: Int, today: CalendarDate): CalendarDate? =
        if (inWindow(year, today)) CalendarDate.of(year, month, day) else null

    private fun monthEnd(year: Int, month: Int, today: CalendarDate): CalendarDate? =
        if (!inWindow(year, today) || month !in 1..12) null else (31 downTo 28).firstNotNullOfOrNull { CalendarDate.of(year, month, it) }

    /** What a label word says about a date. */
    private sealed interface Meaning {
        data class Expiry(val kind: DateKind) : Meaning

        /** A packaging date, a production date, or a sell-by date. */
        data object NotExpiry : Meaning

        /** A lot number. The word comes right before its number. */
        data object Lot : Meaning
    }

    /**
     * The label word nearest to the date in the folded [text], with its place: the last one when the text is before the
     * date, else the first one. The word of a lot number counts only with [lots], and only right before the date.
     */
    private fun nearestLabel(text: String, fromEnd: Boolean, lots: Boolean = false): Pair<Meaning, IntRange>? {
        val labels = findLabels(text).filter { (meaning, range) ->
            meaning != Meaning.Lot || lots && LOT_GAP.matches(text.substring(range.last + 1))
        }
        return if (fromEnd) labels.maxByOrNull { it.second.last } else labels.minByOrNull { it.second.first }
    }

    /** All label words in the folded [text]. A longer phrase comes before a shorter phrase in the same place. */
    private fun findLabels(text: String): List<Pair<Meaning, IntRange>> {
        val result = mutableListOf<Pair<Meaning, IntRange>>()
        for ((phrase, meaning) in LABELS) {
            var start = text.indexOf(phrase)
            while (start >= 0) {
                val end = start + phrase.length - 1
                val startsWord = start == 0 || !text[start - 1].isLetter()
                // A short phrase must also end at the end of a word: "exp" is not "export".
                val endsWord = phrase.length >= 6 || end == text.lastIndex || !text[end + 1].isLetter()
                if (startsWord && endsWord && result.none { it.second.first <= end && start <= it.second.last }) {
                    result += meaning to start..end
                }
                start = text.indexOf(phrase, start + 1)
            }
        }
        return result
    }

    /** The text in small letters with no accents, with one character for each character of the [text]. */
    fun fold(text: String): String = buildString(text.length) {
        for (char in text) {
            val lower = char.lowercaseChar()
            append(ACCENTS[lower] ?: lower)
        }
    }

    /**
     * Fixes common dot-matrix OCR digit confusions (`O` -> `0`, `I`/`l` -> `1`) only when the character sits inside a
     * numeric token (adjacent to a digit and not touching any letter), keeping the exact string length so indices stay
     * aligned with the raw read text.
     */
    internal fun normalizeOcrDigits(text: String): String = buildString(text.length) {
        for (i in text.indices) {
            val ch = text[i]
            val prev = text.getOrNull(i - 1)
            val next = text.getOrNull(i + 1)
            val touchesLetter = (prev != null && prev.isLetter()) || (next != null && next.isLetter())
            val replacement = if (touchesLetter) {
                ch
            } else {
                when (ch) {
                    'O' -> if (prev?.isDigit() == true || next?.isDigit() == true) '0' else ch
                    'I' -> if (prev?.isDigit() == true || next?.isDigit() == true) '1' else ch
                    'l' -> if (next?.isDigit() == true) '1' else ch
                    else -> ch
                }
            }
            append(replacement)
        }
    }

    private val ACCENTS: Map<Char, Char> = buildMap {
        "àáâãäåā".forEach { put(it, 'a') }
        "çć".forEach { put(it, 'c') }
        "èéêëē".forEach { put(it, 'e') }
        "ìíîïī".forEach { put(it, 'i') }
        put('ñ', 'n')
        "òóôõöø".forEach { put(it, 'o') }
        "ùúûüū".forEach { put(it, 'u') }
        put('ÿ', 'y')
        put('ß', 's')
        "’‘´`".forEach { put(it, '\'') }
    }

    /** The months by their folded names and short names, in English, French, German, Dutch, Spanish, and Italian. */
    private val MONTHS: Map<String, Int> = buildMap {
        listOf(
            "january jan janvier janv januar janner jaen januari enero ene gennaio gen",
            "february feb febr fevrier fevr fev februar februari febrero febbraio",
            "march mar mars marz mrz maart mrt marzo",
            "april apr avril avr abril abr aprile",
            "may mai mei mayo maggio mag",
            "june jun juin juni junio giugno giu",
            "july jul juillet juil juli julio luglio lug",
            "august aug aout aou augustus agosto ago",
            "september sep sept septembre septiembre setiembre settembre set",
            "october oct octobre oktober okt octubre ottobre ott",
            "november nov novembre noviembre",
            "december dec decembre dezember dez diciembre dic dicembre",
        ).forEachIndexed { index, names -> names.split(' ').forEach { put(it, index + 1) } }
    }

    private val MONTH_NAME = MONTHS.keys.sortedByDescending { it.length }.joinToString("|")

    private val CANADIAN_CODES = listOf("JA", "FE", "MR", "AL", "MA", "JN", "JL", "AU", "SE", "OC", "NO", "DE")

    private val CANADIAN_CODES_WITH_YEAR = CANADIAN_CODES.joinToString("|") { code ->
        "${code[0]}[${code[1]}${code[1].lowercaseChar()}]"
    }

    /** The end of a number that is not part of a longer number, a time, or a decimal number. */
    private const val NUMBER_END = "(?![\\d:]|[.,]\\d)"

    /** "27 JA 30", "2027 JA 10", "2027  JA  10", "2027-JA-10", "2027 Ja 10", "27JA30": year, CFIA month code, day. */
    private val CANADIAN_WITH_YEAR = Regex(
        "(?<![\\p{L}\\d])(\\d{4}|\\d{2})[\\s./:-]*($CANADIAN_CODES_WITH_YEAR)(?![\\p{L}])[\\s./-]*(\\d{1,2})$NUMBER_END",
    )

    /** "JA 30" or "JA30": CFIA month code and day with no year (uppercase only, needs a label word). */
    private val CANADIAN_NO_YEAR = Regex(
        "(?<![\\p{L}\\d])(${CANADIAN_CODES.joinToString("|")})(?![\\p{L}])[\\s./-]*(\\d{1,2})$NUMBER_END",
    )

    /** Three numbers: "12.03.2027", "03/04/26", "2027-03-12", "12 03 2027", "12. 03. 2027". */
    private val NUMBERS = Regex("(?<![\\d.:,])(\\d{1,4})(\\s?[./-]\\s?|\\s)(\\d{1,2})(\\s?[./-]\\s?|\\s)(\\d{1,4})$NUMBER_END")

    /** "12 MAR 2027", "12MAR27", "12. März 2027", "12 de marzo de 2027", "12 mars". */
    private val DAY_MONTH_NAME = Regex(
        "(?<![\\d.,])(\\d{1,2})\\.?[\\s/-]*(?:de\\s+)?($MONTH_NAME)\\.?(?![a-z])(?:[\\s./,-]*(?:de\\s+)?(\\d{4}|\\d{2})$NUMBER_END)?",
    )

    /** "MAR 12 2027", "March 12, 2027". */
    private val MONTH_NAME_DAY_YEAR = Regex("(?<![a-z])($MONTH_NAME)\\.?[\\s/-]*(\\d{1,2})(?:st|nd|rd|th)?[\\s,./-]+(\\d{4}|\\d{2})$NUMBER_END")

    /** "2027 JAN 10", "2027-MAR-12", "2027/OCT/05". */
    private val YEAR_MONTH_NAME_DAY = Regex(
        "(?<![\\d.,])(\\d{4})[\\s./-]*($MONTH_NAME)\\.?(?![a-z])[\\s./,-]*(\\d{1,2})(?:st|nd|rd|th)?$NUMBER_END",
    )

    /** "MAR 2027", "mars 2027", "marzo de 2027", "MAR 27", "NOV 5", "NOV 5th". */
    private val MONTH_NAME_YEAR = Regex("(?<![a-z])($MONTH_NAME)\\.?[\\s./,-]*(?:de\\s+)?(\\d{4}|\\d{1,2})(st|nd|rd|th)?$NUMBER_END")

    /** "2027.03", "2027-03", "2027/3", "EXP 2027 03": a year of four digits, then the month. */
    private val YEAR_MONTH = Regex("(?<![\\d.:,/-])(\\d{4})(\\s?[./-]\\s?|\\s)(\\d{1,2})(?![\\d:]|[.,/-]\\d)")

    /** "03/2027", "03.27", "03-2027", "END 03 2027". A space needs a year of four digits. */
    private val MONTH_YEAR = Regex("(?<![\\d.:,/-])(\\d{1,2})(\\s?[./-]\\s?|\\s(?=\\d{4}))(\\d{4}|\\d{2})(?![\\d:]|[.,/-]\\d)")

    /** The words of "best before end", "à consommer de préférence avant fin", and "mindestens haltbar bis Ende". */
    private val END_WORD = Regex("(?<![a-z])(end|fin|ende|einde)(?![a-z])")

    /** The text between the word of a lot number and its number: nothing, a sign, or "no". */
    private val LOT_GAP = Regex("\\s*(?:no\\.?|nr\\.?|n°|#)?\\s*[:.]?\\s*")

    /** The label words, folded, with their meaning. The longer phrases are first. */
    private val LABELS: List<Pair<String, Meaning>> = buildList {
        fun add(meaning: Meaning, vararg phrases: String) = phrases.forEach { add(it to meaning) }
        add(
            Meaning.Expiry(DateKind.BEST_BEFORE),
            "best before end", "best before", "bestbefore", "best by", "bestby", "best if used by", "bbe", "bb",
            "meilleur avant", "meilleuravant", "consommer de preference avant", "de preference avant", "ddm",
            "mindestens haltbar bis", "haltbar bis", "mhd",
            "ten minste houdbaar tot", "minstens houdbaar tot", "houdbaar tot", "tht",
            "consumir preferentemente antes", "consumir preferentemente",
            "da consumarsi preferibilmente entro", "preferibilmente entro", "tmc",
        )
        add(
            Meaning.Expiry(DateKind.USE_BY),
            "use by", "useby", "consommer jusqu", "employez avant", "dlc",
            "zu verbrauchen bis", "verbrauchen bis",
            "te gebruiken tot", "tgt",
            "fecha de caducidad", "caducidad", "da consumarsi entro", "consumarsi entro",
        )
        add(
            Meaning.Expiry(DateKind.EXPIRATION),
            "expiration date", "expiration", "expiry date", "expiry", "expires", "exp",
            "date d'expiration", "date limite d'utilisation", "dlu",
        )
        add(
            Meaning.NotExpiry,
            "packaged on", "packed on", "pack date", "packaged", "packed", "empaquete le", "emballe le", "conditionne le",
            "produced on", "produced", "production date", "prod", "mfg", "mfd", "manufactured", "made on",
            "date de fabrication", "fabrique le", "fabrication", "hergestellt am", "hergestellt", "herstellungsdatum",
            "abgepackt am", "verpackt am", "verpakt op", "geproduceerd op", "productiedatum",
            "fecha de fabricacion", "fecha de envasado", "envasado el", "fabricado",
            "prodotto il", "data di produzione", "confezionato il", "data di confezionamento",
            "sell by", "display until",
        )
        add(Meaning.Lot, "lot", "lote", "lotto", "batch", "charge", "partij", "ch.-b")
    }.sortedByDescending { it.first.length }
}
