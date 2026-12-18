// Decide when the date scanner can take a still picture.
package com.cvke.fridge.scan

import com.cvke.fridge.inventory.PrintedDates
import kotlin.math.abs
import kotlin.math.max

enum class GateState {
    IDLE,

    STABILIZING,

    CAPTURING,

    WAITING_FOR_MOVEMENT,
}

enum class CaptureTrigger {
    AUTO_DATE,

    AUTO_TEXT,

    MANUAL,
}

enum class LiveText { NONE, OTHER, DATE_LIKE }

data class LiveObservation(
    val lines: List<String>,
    val textBox: NormalizedRect?,
    val sharpness: Float,
    val hasDate: Boolean = false,
)

class AutoCaptureGate {
    var state: GateState = GateState.IDLE
        private set

    var liveText: LiveText = LiveText.NONE
        private set

    private var fallbackUsed = false

    private var armedAt: Long? = null
    private var lastDateLikeAt: Long? = null
    private var previous: LiveObservation? = null
    private var captured: LiveObservation? = null
    private var blocked: LiveObservation? = null
    private var stableCount = 0
    private var stableSince = 0L
    private var peakSharpness = 0f
    private var changedCount = 0
    private var emptyCount = 0

    fun onFrame(observation: LiveObservation, now: Long): CaptureTrigger? {
        if (armedAt == null) armedAt = now
        val kind = classify(observation)
        liveText = kind
        if (state == GateState.CAPTURING) return null
        if (kind == LiveText.DATE_LIKE) lastDateLikeAt = now
        if (kind == LiveText.NONE || observation.textBox == null) {
            armedAt = now
            emptyCount++
            if (emptyCount >= EMPTY_FRAMES_TO_REARM) fallbackUsed = false
        } else {
            emptyCount = 0
        }
        if (state == GateState.WAITING_FOR_MOVEMENT) {
            if (!changedFromBlocked(observation, kind)) {
                previous = observation
                return null
            }
            rearm(now)
        }
        val box = observation.textBox
        if (kind == LiveText.NONE || box == null) {
            state = GateState.IDLE
            resetStable()
            previous = observation
            return null
        }
        val before = previous?.textBox
        if (before != null && stableCount > 0 && near(before, box, MAX_SHIFT, MAX_RESIZE)) {
            stableCount++
        } else {
            stableCount = 1
            stableSince = now
            peakSharpness = 0f
        }
        peakSharpness = max(peakSharpness, observation.sharpness)
        previous = observation
        state = GateState.STABILIZING
        val steady = stableCount >= STABLE_FRAMES && now - stableSince >= STABLE_MILLIS
        val sharp = observation.sharpness >= MIN_SHARPNESS && observation.sharpness >= peakSharpness * SHARPNESS_KEEP
        if (!steady || !sharp) return null
        if (kind == LiveText.DATE_LIKE) return capture(CaptureTrigger.AUTO_DATE)
        val quietSince = max(checkNotNull(armedAt), lastDateLikeAt ?: Long.MIN_VALUE)
        if (!fallbackUsed && now - quietSince >= FALLBACK_MILLIS) {
            fallbackUsed = true
            return capture(CaptureTrigger.AUTO_TEXT)
        }
        return null
    }

    fun captureNow(trigger: CaptureTrigger): CaptureTrigger? = if (state == GateState.CAPTURING) null else capture(trigger)

    fun onCaptureSucceeded() {
        state = GateState.IDLE
        captured = null
        resetStable()
    }

    fun onCaptureFailed(now: Long) = waitForChange(now, captured ?: previous)

    fun onScanAgain(now: Long) {
        waitForChange(now, captured ?: previous)
        fallbackUsed = false
    }

    private fun waitForChange(now: Long, observation: LiveObservation?) {
        blocked = observation
        captured = null
        state = GateState.WAITING_FOR_MOVEMENT
        changedCount = 0
        emptyCount = 0
        armedAt = now
        lastDateLikeAt = null
        resetStable()
    }

    private fun capture(trigger: CaptureTrigger): CaptureTrigger {
        state = GateState.CAPTURING
        captured = previous
        resetStable()
        return trigger
    }

    private fun rearm(now: Long) {
        state = GateState.IDLE
        blocked = null
        armedAt = now
        lastDateLikeAt = null
        resetStable()
    }

    private fun resetStable() {
        stableCount = 0
        peakSharpness = 0f
    }

    private fun changedFromBlocked(observation: LiveObservation, kind: LiveText): Boolean {
        val box = observation.textBox
        if (kind == LiveText.NONE || box == null) {
            changedCount = 0
            return emptyCount >= EMPTY_FRAMES_TO_REARM
        }
        val old = blocked
        val oldBox = old?.textBox
        val changed = when {
            old == null || oldBox == null -> true
            !near(oldBox, box, CHANGE_SHIFT, CHANGE_RESIZE) -> true
            textSimilarity(old.lines, observation.lines) < SAME_TEXT -> true
            else -> observation.sharpness >= MIN_SHARPNESS && observation.sharpness > old.sharpness * SHARPER_FACTOR
        }
        changedCount = if (changed) changedCount + 1 else 0
        return changedCount >= CHANGE_FRAMES
    }

    companion object {
        private const val STABLE_FRAMES = 2
        private const val STABLE_MILLIS = 400L
        private const val FALLBACK_MILLIS = 2_800L
        private const val MIN_SHARPNESS = 2f
        private const val SHARPNESS_KEEP = 0.7f
        private const val MAX_SHIFT = 0.04f
        private const val MAX_RESIZE = 0.35f
        private const val CHANGE_SHIFT = 0.10f
        private const val CHANGE_RESIZE = 0.4f
        private const val SAME_TEXT = 0.5f
        private const val SHARPER_FACTOR = 1.6f
        private const val CHANGE_FRAMES = 2
        private const val EMPTY_FRAMES_TO_REARM = 3

        private fun near(a: NormalizedRect, b: NormalizedRect, shift: Float, resize: Float): Boolean {
            if (abs(a.centerX - b.centerX) > shift || abs(a.centerY - b.centerY) > shift) return false
            fun differs(x: Float, y: Float) = abs(x - y) > resize * max(max(x, y), 1e-3f)
            return !differs(a.width, b.width) && !differs(a.height, b.height)
        }

        internal fun textSimilarity(a: List<String>, b: List<String>): Float {
            val left = words(a)
            val right = words(b)
            if (left.isEmpty() && right.isEmpty()) return 1f
            val common = left.intersect(right).size
            return common.toFloat() / (left.size + right.size - common)
        }

        private fun words(lines: List<String>): Set<String> =
            lines.flatMap { line -> WORD.findAll(PrintedDates.fold(line)).map { it.value }.toList() }.toSet()

        fun classify(observation: LiveObservation): LiveText {
            if (observation.lines.none { line -> line.any(Char::isLetterOrDigit) }) return LiveText.NONE
            if (observation.hasDate) return LiveText.DATE_LIKE
            val text = PrintedDates.fold(observation.lines.joinToString(" "))
            return if (DATE_LIKE.any { it.containsMatchIn(text) }) LiveText.DATE_LIKE else LiveText.OTHER
        }

        private val WORD = Regex("[a-z0-9]{2,}")

        private const val MONTHS = "jan|janv|feb|fev|fevr|mar|mrt|mrz|apr|avr|abr|may|mai|mei|mag|jun|juin|giu|jul|juil|lug|" +
            "aug|aou|ago|sep|sept|set|oct|okt|ott|nov|dec|dez|dic|ene|gen"

        private val DATE_LIKE = listOf(
            Regex("(?<!\\d)\\d{1,4}\\s?[./-]\\s?\\d{1,2}\\s?[./-]\\s?\\d{1,4}(?!\\d)"),
            Regex("(?<!\\d)\\d{2}\\s\\d{2}\\s(?:\\d{2}|\\d{4})(?!\\d)"),
            Regex("(?<![\\d.,])\\d{1,2}\\s?[/-]\\s?(?:20)?\\d{2}(?![\\d.,])"),
            Regex("(?<![\\d.,])\\d{1,2}\\s?\\.\\s?20\\d{2}(?![\\d.,])"),
            Regex("(?<!\\d)20\\d{2}\\s?[./-]\\s?\\d{1,2}(?!\\d)"),
            Regex("(?<!\\d)20[2-4]\\d(?!\\d)"),
            Regex("\\d\\s?(?:$MONTHS)(?![a-z])|(?<![a-z])(?:$MONTHS)\\.?\\s?\\d"),
            Regex("\\d{2}\\s?(?:ja|fe|mr|al|ma|jn|jl|au|se|oc|no|de)\\s?\\d{1,2}(?!\\d)"),
            Regex(
                "(?<![a-z])(?:exp|expiry|expires|expiration|best|use|bb|bbe|bbd|mhd|dlc|ddm|dluo|tht|tgt|meilleur|avant|" +
                    "haltbar|houdbaar|caducidad|consumir|preferentemente|entro|verbrauchen|mindestens)(?![a-z])|jusqu",
            ),
        )
    }
}
