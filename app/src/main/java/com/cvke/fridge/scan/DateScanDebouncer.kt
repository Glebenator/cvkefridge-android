package com.cvke.fridge.scan

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.inventory.DateCandidate
import com.cvke.fridge.inventory.DateKind

/**
 * Decides which date reads of the camera count.
 *
 * Each candidate date is tracked independently inside [windowMillis], so a stray number flickering elsewhere in the
 * frame does not reset confirmation of the real date. When the same date appears with a label word ("Use by",
 * "Best before", "EXP") in one frame and without a label in another frame, the labeled candidate is kept.
 */
class DateScanDebouncer(
    private val confirmations: Int = 2,
    private val windowMillis: Long = 2_000,
    private val ignoreMillis: Long = 3_000,
) {
    private class Seen(val firstRead: Long, var count: Int = 0, val choices: MutableMap<DateKind, DateCandidate> = linkedMapOf())

    private val seen = HashMap<CalendarDate, Seen>()
    private var ignored: Map<CalendarDate, DateKind> = emptyMap()
    private var ignoredUntil = Long.MIN_VALUE

    /**
     * Processes one frame's [candidates] at [now] (elapsed realtime milliseconds). Returns the confirmed candidates
     * when at least one candidate in this frame has reached [confirmations] reads within [windowMillis], else null.
     */
    fun read(candidates: List<DateCandidate>, now: Long): List<DateCandidate>? {
        if (candidates.isEmpty()) return null
        if (now >= ignoredUntil) ignored = emptyMap()
        val expired = now - windowMillis
        seen.values.removeAll { it.firstRead < expired }

        val confirmed = ArrayList<DateCandidate>()
        for ((date, reads) in candidates.groupBy { it.date }) {
            val ignoredKind = ignored[date]
            // Suppress recently confirmed dates unless a previously unlabeled read now gained a label.
            if (ignoredKind != null && (ignoredKind != DateKind.UNKNOWN || reads.all { it.kind == DateKind.UNKNOWN })) {
                continue
            }
            val entry = seen.getOrPut(date) { Seen(now) }
            entry.count++
            for (read in reads) entry.choices[read.kind] = read
            if (entry.choices.size > 1) entry.choices.remove(DateKind.UNKNOWN)
            if (entry.count >= confirmations) confirmed.addAll(entry.choices.values)
        }
        if (confirmed.isEmpty()) return null

        val result = confirmed.sortedBy { if (it.kind == DateKind.UNKNOWN) 1 else 0 }
        seen.clear()
        ignore(result, now)
        return result
    }

    /** Number of matching reads within [windowMillis] needed to confirm a date. */
    val requiredConfirmations: Int get() = confirmations

    /** Currently tracked (unexpired) candidate dates and their confirmation counts, for debug display. */
    fun pendingCounts(now: Long): List<Pair<CalendarDate, Int>> {
        val expired = now - windowMillis
        return seen.entries
            .filter { it.value.firstRead >= expired }
            .sortedByDescending { it.value.count }
            .map { it.key to it.value.count }
    }

    /**
     * Ignores [candidates] until [ignoreMillis] after [now], so the package still in front of the camera does not
     * immediately trigger again after "Scan again".
     */
    fun ignore(candidates: List<DateCandidate>?, now: Long) {
        ignored = candidates?.associate { it.date to it.kind }.orEmpty()
        ignoredUntil = if (ignored.isEmpty()) Long.MIN_VALUE else now + ignoreMillis
    }

}
