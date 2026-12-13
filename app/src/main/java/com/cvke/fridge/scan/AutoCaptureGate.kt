package com.cvke.fridge.scan

import com.cvke.fridge.inventory.PrintedDates
import kotlin.math.abs
import kotlin.math.max

/** What the auto capture of the date scanner does. */
enum class GateState {
    /** No text in the scan window, or the scanner waits for the first frame. */
    IDLE,

    /** Text is in the scan window. The gate waits until it is stable and sharp. */
    STABILIZING,

    /** The camera takes a still picture, and the still reader reads it. Live frames do not count. */
    CAPTURING,

    /** A still read found no date. The gate waits until the text or its position changes. */
    WAITING_FOR_MOVEMENT,
}

/** Why the camera takes a still picture. */
enum class CaptureTrigger {
    /** Stable, sharp text that looks like a date. */
    AUTO_DATE,

    /** Stable, sharp text with no date-like part, after some seconds with no date-like text. One time only. */
    AUTO_TEXT,

    /** The person pushed the capture button. */
    MANUAL,
}

/** The kind of the live text in the scan window. */
enum class LiveText { NONE, OTHER, DATE_LIKE }

/**
 * What the fast live reader saw in the scan window in one frame.
 *
 * @property lines The text lines with their centre in the scan window.
 * @property textBox The box around these lines, in fractions of the upright frame, or null with no text.
 * @property sharpness The sharpness of the scan window ([Sharpness]).
 * @property hasDate True when [PrintedDates] found a date in the text near the window.
 */
data class LiveObservation(
    val lines: List<String>,
    val textBox: NormalizedRect?,
    val sharpness: Float,
    val hasDate: Boolean = false,
)

/**
 * Decides when the date scanner takes a still picture, from the live frames of the camera. Plain Kotlin, so that the
 * rules can be tested with no camera.
 *
 * - Date-like text ([classify]) that stays at the same place for [STABLE_FRAMES] frames and [STABLE_MILLIS] milliseconds,
 *   in a sharp frame, gives [CaptureTrigger.AUTO_DATE].
 * - When no date-like text comes for [FALLBACK_MILLIS], any stable and sharp text gives [CaptureTrigger.AUTO_TEXT] one
 *   time. Curved, faint, or dot-matrix dates often look like other text to the live reader. The gate gives this capture
 *   again only after the window was empty for [EMPTY_FRAMES_TO_REARM] frames (a new package), or after "Scan again".
 * - After a still read with no date, the gate waits ([GateState.WAITING_FOR_MOVEMENT]) until the text or its position
 *   changes, the window has no text for some frames, or the frame becomes much sharper. So the camera does not take
 *   the same logo or the same table of nutrition values again and again. The capture button always works.
 *
 * A frame is sharp when its sharpness is at least [MIN_SHARPNESS] and at least [SHARPNESS_KEEP] times the highest value
 * of the stable frames before it.
 */
class AutoCaptureGate {
    var state: GateState = GateState.IDLE
        private set

    /** The kind of the text in the last frame, for the debug inspector. */
    var liveText: LiveText = LiveText.NONE
        private set

    /** True when the gate used its one capture of other text. */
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

    /** One live frame at [now] (milliseconds). The result is the reason to take a still picture now, or null. */
    fun onFrame(observation: LiveObservation, now: Long): CaptureTrigger? {
        if (armedAt == null) armedAt = now
        val kind = classify(observation)
        liveText = kind
        if (state == GateState.CAPTURING) return null
        if (kind == LiveText.DATE_LIKE) lastDateLikeAt = now
        if (kind == LiveText.NONE || observation.textBox == null) {
            // The time with no date-like text starts again. After some empty frames, a new package can come.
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

    /**
     * Takes a still picture now for [trigger], for example after a push on the capture button, in each state. The
     * result is [trigger] when the gate is not capturing, else null.
     */
    fun captureNow(trigger: CaptureTrigger): CaptureTrigger? = if (state == GateState.CAPTURING) null else capture(trigger)

    /** The still read found a date. The scanner shows it, and the camera does not read. */
    fun onCaptureSucceeded() {
        state = GateState.IDLE
        captured = null
        resetStable()
    }

    /** The still read found no date. The gate waits until the text in the window changes. */
    fun onCaptureFailed(now: Long) = waitForChange(now, captured ?: previous)

    /**
     * The scanner reads again, for example after "Scan again": the gate waits until the text in the window changes, so
     * that the same package does not give the same capture again at once.
     */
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

    /** The text in the window changed after a failed read. The one capture of other text stays used until the window is empty. */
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

    /** True when the window changed from the blocked frame for [CHANGE_FRAMES] frames, or was empty for some frames. */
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

        /** True when the centres of [a] and [b] are at most [shift] apart, and their sizes differ by at most [resize]. */
        private fun near(a: NormalizedRect, b: NormalizedRect, shift: Float, resize: Float): Boolean {
            if (abs(a.centerX - b.centerX) > shift || abs(a.centerY - b.centerY) > shift) return false
            fun differs(x: Float, y: Float) = abs(x - y) > resize * max(max(x, y), 1e-3f)
            return !differs(a.width, b.width) && !differs(a.height, b.height)
        }

        /** The part of the words of [a] and [b] that is the same (Jaccard index), from 0 to 1. */
        internal fun textSimilarity(a: List<String>, b: List<String>): Float {
            val left = words(a)
            val right = words(b)
            if (left.isEmpty() && right.isEmpty()) return 1f
            val common = left.intersect(right).size
            return common.toFloat() / (left.size + right.size - common)
        }

        private fun words(lines: List<String>): Set<String> =
            lines.flatMap { line -> WORD.findAll(PrintedDates.fold(line)).map { it.value }.toList() }.toSet()

        /** The kind of the text of [observation]. */
        fun classify(observation: LiveObservation): LiveText {
            if (observation.lines.none { line -> line.any(Char::isLetterOrDigit) }) return LiveText.NONE
            if (observation.hasDate) return LiveText.DATE_LIKE
            val text = PrintedDates.fold(observation.lines.joinToString(" "))
            return if (DATE_LIKE.any { it.containsMatchIn(text) }) LiveText.DATE_LIKE else LiveText.OTHER
        }

        private val WORD = Regex("[a-z0-9]{2,}")

        private const val MONTHS = "jan|janv|feb|fev|fevr|mar|mrt|mrz|apr|avr|abr|may|mai|mei|mag|jun|juin|giu|jul|juil|lug|" +
            "aug|aou|ago|sep|sept|set|oct|okt|ott|nov|dec|dez|dic|ene|gen"

        /** The forms of date-like text, in folded text ([PrintedDates.fold]). */
        private val DATE_LIKE = listOf(
            // Three numbers: "13.03.27", "2027-03-15", "13 03 2027".
            Regex("(?<!\\d)\\d{1,4}\\s?[./-]\\s?\\d{1,2}\\s?[./-]\\s?\\d{1,4}(?!\\d)"),
            Regex("(?<!\\d)\\d{2}\\s\\d{2}\\s(?:\\d{2}|\\d{4})(?!\\d)"),
            // A month and a year: "03/2027", "03-27", "03.2027", "2027.03". A price ("4.29") is not date-like.
            Regex("(?<![\\d.,])\\d{1,2}\\s?[/-]\\s?(?:20)?\\d{2}(?![\\d.,])"),
            Regex("(?<![\\d.,])\\d{1,2}\\s?\\.\\s?20\\d{2}(?![\\d.,])"),
            Regex("(?<!\\d)20\\d{2}\\s?[./-]\\s?\\d{1,2}(?!\\d)"),
            // A year: "2027".
            Regex("(?<!\\d)20[2-4]\\d(?!\\d)"),
            // A month name next to a number: "12 MAR", "MAR 2027", "12MAR27".
            Regex("\\d\\s?(?:$MONTHS)(?![a-z])|(?<![a-z])(?:$MONTHS)\\.?\\s?\\d"),
            // The Canadian form: "27 JA 30".
            Regex("\\d{2}\\s?(?:ja|fe|mr|al|ma|jn|jl|au|se|oc|no|de)\\s?\\d{1,2}(?!\\d)"),
            // The label words of an expiry date.
            Regex(
                "(?<![a-z])(?:exp|expiry|expires|expiration|best|use|bb|bbe|bbd|mhd|dlc|ddm|dluo|tht|tgt|meilleur|avant|" +
                    "haltbar|houdbaar|caducidad|consumir|preferentemente|entro|verbrauchen|mindestens)(?![a-z])|jusqu",
            ),
        )
    }
}
