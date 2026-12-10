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
    private class Seen(var count: Int, var firstRead: Long, var best: DateCandidate)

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
        val iter = seen.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().value.firstRead < expired) iter.remove()
        }

        val confirmed = ArrayList<DateCandidate>()
        for (candidate in candidates) {
            val ignoredKind = ignored[candidate.date]
            // Suppress recently confirmed dates unless a previously unlabeled read now gained a label.
            if (ignoredKind != null && (ignoredKind != DateKind.UNKNOWN || candidate.kind == DateKind.UNKNOWN)) {
                continue
            }
            val entry = seen[candidate.date]
            if (entry == null) {
                seen[candidate.date] = Seen(count = 1, firstRead = now, best = candidate)
            } else {
                entry.count++
                entry.best = prefer(entry.best, candidate)
            }
            val updated = seen.getValue(candidate.date)
            if (updated.count >= confirmations) confirmed.add(updated.best)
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

    private fun prefer(existing: DateCandidate, incoming: DateCandidate): DateCandidate = when {
        existing.kind == DateKind.UNKNOWN && incoming.kind != DateKind.UNKNOWN -> incoming
        existing.kind != DateKind.UNKNOWN && incoming.kind == DateKind.UNKNOWN -> existing
        else -> incoming
    }
}
