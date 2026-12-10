package com.cvke.fridge.inventory

import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.RejectionReason

/** Makes the changes that the phone adds to the change log, and checks them before the write. */
object NewChanges {
    /**
     * The changes for the [bodies], in their order. The replay sorts by the instant, so each change gets an instant
     * that is after all changes in the [log] and after the change before it. The instant is [now], or later when the
     * clock of the phone went back.
     */
    fun stamp(bodies: List<ChangeBody>, log: List<Change>, now: Long, origin: String, newId: () -> String): List<Change> {
        val last = log.maxOfOrNull { it.at }
        return stampAfter(bodies, last, now, origin, newId)
    }

    /** O(bodies.size) version of [stamp] when the largest instant in the log is already known. */
    fun stampAfter(bodies: List<ChangeBody>, lastAt: Long?, now: Long, origin: String, newId: () -> String): List<Change> {
        val first = if (lastAt == null || lastAt < now) now else lastAt + 1
        return bodies.mapIndexed { index, body -> Change(newId(), first + index, origin, body) }
    }

    /**
     * Why the new changes cannot apply: the reason of the first change that the replay rejects in [next] and did not
     * reject in [previous]. It is null when the replay rejects no more changes than before.
     */
    fun rejection(previous: Inventory, next: Inventory): RejectionReason? {
        if (next.rejected.isEmpty()) return null
        if (previous.rejected.isEmpty()) return next.rejected.first().reason
        val before = HashSet<String>(previous.rejected.size * 4 / 3 + 1)
        for (i in previous.rejected.indices) before.add(previous.rejected[i].changeId)
        for (i in next.rejected.indices) {
            val r = next.rejected[i]
            if (r.changeId !in before) return r.reason
        }
        return null
    }
}
