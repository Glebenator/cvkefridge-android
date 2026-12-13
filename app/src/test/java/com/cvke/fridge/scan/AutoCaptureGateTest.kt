package com.cvke.fridge.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When the date scanner takes a still picture. One frame comes each 200 ms. */
class AutoCaptureGateTest {
    private val box = NormalizedRect(0.2f, 0.45f, 0.8f, 0.52f)

    private fun seen(vararg lines: String, at: NormalizedRect? = box, sharpness: Float = 8f, hasDate: Boolean = false) =
        LiveObservation(lines.toList(), if (lines.isEmpty()) null else at, sharpness, hasDate)

    /** Gives [observation] to the [gate] [frames] times from [start], and returns the triggers and the next time. */
    private fun feed(gate: AutoCaptureGate, observation: LiveObservation, frames: Int, start: Long): Pair<List<CaptureTrigger?>, Long> {
        var now = start
        val triggers = (1..frames).map {
            val trigger = gate.onFrame(observation, now)
            now += 200
            trigger
        }
        return triggers to now
    }

    @Test
    fun theTextIsDateLikeWithDigitGroupsMonthsCodesOrLabelWords() {
        fun kind(vararg lines: String) = AutoCaptureGate.classify(seen(*lines))
        assertEquals(LiveText.DATE_LIKE, kind("13.03.27"))
        assertEquals(LiveText.DATE_LIKE, kind("2027-03"))
        assertEquals(LiveText.DATE_LIKE, kind("03/2027"))
        assertEquals(LiveText.DATE_LIKE, kind("12 MAR"))
        assertEquals(LiveText.DATE_LIKE, kind("27 JA 30"))
        assertEquals(LiveText.DATE_LIKE, kind("BEST BEFORE"))
        assertEquals(LiveText.DATE_LIKE, kind("À consommer jusqu'au"))
        assertEquals(LiveText.DATE_LIKE, kind("Mindestens haltbar bis"))
        assertEquals(LiveText.DATE_LIKE, kind("Exp"))
        assertEquals(LiveText.OTHER, kind("ORGANIC OAT DRINK"))
        assertEquals(LiveText.OTHER, kind("4.29 €"))
        assertEquals(LiveText.OTHER, kind("Export quality"))
        assertEquals(LiveText.OTHER, kind("May contain nuts"))
        assertEquals(LiveText.NONE, kind())
        assertEquals(LiveText.NONE, kind("•", "-"))
        // A date that the parser found is date-like, also when the forms above do not find it.
        assertEquals(LiveText.DATE_LIKE, AutoCaptureGate.classify(seen("garbled", hasDate = true)))
    }

    @Test
    fun stableSharpDateLikeTextGivesACaptureAfterTwoReadsAndFourHundredMilliseconds() {
        val gate = AutoCaptureGate()
        val (triggers, _) = feed(gate, seen("EXP 13.03.27"), frames = 3, start = 1_000)
        assertEquals(listOf(null, null, CaptureTrigger.AUTO_DATE), triggers)
        assertEquals(GateState.CAPTURING, gate.state)
        // While the still read runs, the live frames do not count.
        assertNull(gate.onFrame(seen("EXP 13.03.27"), 2_000))
    }

    @Test
    fun movingOrBlurredTextGivesNoCapture() {
        val gate = AutoCaptureGate()
        var now = 0L
        for (i in 0 until 10) {
            val shifted = NormalizedRect(0.2f + i * 0.06f, 0.45f, 0.5f + i * 0.06f, 0.52f)
            assertNull(gate.onFrame(seen("13.03.27", at = shifted), now))
            now += 200
        }
        assertEquals(GateState.STABILIZING, gate.state)
        // Stable, but the window is not sharp.
        val blurred = AutoCaptureGate()
        assertEquals(listOf<CaptureTrigger?>(null, null, null, null), feed(blurred, seen("13.03.27", sharpness = 1f), 4, 0).first)
        // Stable, but the last frame is much less sharp than the frames before it.
        val shaken = AutoCaptureGate()
        assertNull(shaken.onFrame(seen("13.03.27", sharpness = 10f), 0))
        assertNull(shaken.onFrame(seen("13.03.27", sharpness = 10f), 200))
        assertNull(shaken.onFrame(seen("13.03.27", sharpness = 4f), 400))
        assertEquals(CaptureTrigger.AUTO_DATE, shaken.onFrame(seen("13.03.27", sharpness = 9f), 600))
    }

    @Test
    fun otherStableTextGivesOneCaptureAfterSomeSecondsWithNoDateLikeText() {
        val gate = AutoCaptureGate(fallbackMillis = 2_800)
        val logo = seen("CVKE OAT DRINK")
        val (early, now) = feed(gate, logo, frames = 14, start = 0)
        assertEquals(List(14) { null }, early)
        assertEquals(CaptureTrigger.AUTO_TEXT, gate.onFrame(logo, now))
        // The capture of other text happens one time only.
        gate.onCaptureFailed(now + 1_000)
        val (later, t1) = feed(gate, seen("GLUTEN FREE", at = NormalizedRect(0.1f, 0.3f, 0.5f, 0.4f)), frames = 30, start = now + 1_200)
        assertEquals(List(30) { null }, later)
        // A window with no text for some frames means a new package: the gate can give the capture again.
        val (_, t2) = feed(gate, seen(), frames = 3, start = t1)
        val (next, _) = feed(gate, logo, frames = 16, start = t2)
        assertEquals(CaptureTrigger.AUTO_TEXT, next.filterNotNull().single())
    }

    @Test
    fun afterAFailedReadTheGateWaitsForADifferentTextOrPosition() {
        val gate = AutoCaptureGate()
        val label = seen("EXP 13.03.27")
        val (first, now) = feed(gate, label, frames = 3, start = 0)
        assertEquals(CaptureTrigger.AUTO_DATE, first.last())
        gate.onCaptureFailed(now)
        assertEquals(GateState.WAITING_FOR_MOVEMENT, gate.state)

        // The same text at the same place gives no new capture.
        val (same, later) = feed(gate, label, frames = 20, start = now + 200)
        assertEquals(List(20) { null }, same)
        assertEquals(GateState.WAITING_FOR_MOVEMENT, gate.state)

        // The person moves the package: the gate reads again, and captures the stable text at its new place.
        val moved = seen("EXP 13.03.27", at = NormalizedRect(0.2f, 0.30f, 0.8f, 0.37f))
        val (afterMove, _) = feed(gate, moved, frames = 5, start = later)
        assertEquals(CaptureTrigger.AUTO_DATE, afterMove.filterNotNull().single())
    }

    @Test
    fun afterAFailedReadNewTextAnEmptyWindowOrAMuchSharperFrameReArmsTheGate() {
        fun failedGate(): Pair<AutoCaptureGate, Long> {
            val gate = AutoCaptureGate()
            val (_, now) = feed(gate, seen("EXP 13.03.27", sharpness = 3f), frames = 3, start = 0)
            gate.onCaptureFailed(now)
            return gate to now
        }
        val (newText, t1) = failedGate()
        feed(newText, seen("BB 14.03.27", sharpness = 3f), frames = 2, start = t1)
        assertEquals(GateState.STABILIZING, newText.state)

        val (empty, t2) = failedGate()
        val (_, t3) = feed(empty, seen(), frames = 3, start = t2)
        assertEquals(GateState.IDLE, empty.state)
        assertEquals(CaptureTrigger.AUTO_DATE, feed(empty, seen("EXP 13.03.27", sharpness = 3f), frames = 3, start = t3).first.last())

        val (sharper, t4) = failedGate()
        feed(sharper, seen("EXP 13.03.27", sharpness = 6f), frames = 2, start = t4)
        assertEquals(GateState.STABILIZING, sharper.state)
    }

    @Test
    fun theCaptureButtonWorksInEachStateExceptWhileCapturing() {
        val gate = AutoCaptureGate()
        assertEquals(CaptureTrigger.MANUAL, gate.captureNow(CaptureTrigger.MANUAL))
        assertNull(gate.captureNow(CaptureTrigger.MANUAL))
        gate.onCaptureFailed(1_000)
        assertEquals(GateState.WAITING_FOR_MOVEMENT, gate.state)
        assertEquals(CaptureTrigger.MANUAL, gate.captureNow(CaptureTrigger.MANUAL))
        gate.onCaptureSucceeded()
        assertEquals(GateState.IDLE, gate.state)
        // After "Scan again", the same package in the window gives no capture at once.
        gate.onScanAgain(2_000)
        assertEquals(GateState.WAITING_FOR_MOVEMENT, gate.state)
    }

    @Test
    fun textSimilarityComparesTheWordsOfTheLines() {
        assertEquals(1f, AutoCaptureGate.textSimilarity(listOf("EXP 13.03.27"), listOf("exp 13.03.27")), 0.001f)
        assertEquals(0f, AutoCaptureGate.textSimilarity(listOf("OAT DRINK"), listOf("BB 14.03.27")), 0.001f)
    }
}
