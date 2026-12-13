package com.cvke.fridge

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cvke.fridge.inventory.DateCandidate
import com.cvke.fridge.scan.DateScanDebouncer
import com.cvke.fridge.scan.DateScanDebugFrame
import com.cvke.fridge.scan.GateState
import com.cvke.fridge.scan.LiveText
import com.cvke.fridge.scan.NormalizedRect
import com.cvke.fridge.scan.StillDebugSummary
import com.cvke.fridge.ui.DateScanDebugger
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * The button of the debug build that shows the reminder of today now, with no wait for the time of the reminder. The
 * release build has its own file with this name, which shows nothing.
 */
@Composable
fun TestReminderButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(onClick, modifier.testTag("send_test_reminder")) { Text(stringResource(R.string.debug_send_test_reminder)) }
}

@Composable
internal fun rememberDateScanDebugger(): DateScanDebugger = rememberSaveable(
    saver = listSaver(
        save = { listOf(it.enabled, it.frozen) },
        restore = { OcrInspector(it[0], it[1]) },
    ),
) { OcrInspector(false, false) }

private class OcrInspector(enabled: Boolean, frozen: Boolean) : DateScanDebugger {
    var enabled by mutableStateOf(enabled)
    var frozen by mutableStateOf(frozen)
    private var frame by mutableStateOf<DateScanDebugFrame?>(null)
    private var still by mutableStateOf<StillDebugSummary?>(null)
    private var pending by mutableStateOf("")
    override val capturing: Boolean get() = enabled && !frozen

    override fun onFrame(frame: DateScanDebugFrame) {
        if (capturing) this.frame = frame
    }

    override fun onStill(still: StillDebugSummary) {
        if (capturing) this.still = still
    }

    override fun updatePending(debouncer: DateScanDebouncer, now: Long) {
        if (!capturing) return
        pending = debouncer.pendingCounts(now).joinToString(", ") { (date, count) ->
            "${date.text} ($count/${debouncer.requiredConfirmations})"
        }
    }

    @Composable
    override fun Toggle() {
        val description = stringResource(R.string.debug_ocr_toggle_description)
        TextButton(
            onClick = {
                enabled = !enabled
                if (!enabled) {
                    frozen = false
                    frame = null
                    still = null
                    pending = ""
                }
            },
            modifier = Modifier.semantics { contentDescription = description }.testTag("date_debug"),
        ) {
            Text(stringResource(if (enabled) R.string.debug_ocr_on else R.string.debug_ocr_off))
        }
    }

    @Composable
    override fun Overlay() {
        if (enabled) frame?.let { DateScanDebugOverlay(it) }
    }

    @Composable
    override fun Panel(gate: GateState, text: LiveText, zoom: Float) {
        if (!enabled) return
        val live = remember(frame, gate, text, zoom, pending) { frame?.liveLines(gate, text, zoom, pending).orEmpty() }
        val captured = remember(still) { still?.stillLines().orEmpty() }
        LaunchedEffect(frame) { if (live.isNotEmpty()) Log.d("DateScan", live.report(" ")) }
        LaunchedEffect(still) { if (captured.isNotEmpty()) Log.d("DateScan", captured.report(" ")) }
        DateScanDebugPanel(live, captured, still, frozen) { frozen = !frozen }
    }
}

/**
 * Draws the scan window, the band that the date parser reads, and every recognised OCR text box over the camera
 * preview in debug builds. Green boxes are inside the band; amber boxes were seen outside the band and ignored. The
 * frame shows only its visible part ([DateScanDebugFrame.visible]) in the viewfinder, with fill centre.
 */
@Composable
private fun DateScanDebugOverlay(frame: DateScanDebugFrame) {
    if (frame.frameWidth <= 0 || frame.frameHeight <= 0) return
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = remember {
        TextStyle(
            color = Color.White,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
    Canvas(Modifier.fillMaxSize()) {
        val frameW = frame.frameWidth.toFloat()
        val frameH = frame.frameHeight.toFloat()
        val visibleW = (frame.visible.width * frameW).coerceAtLeast(1f)
        val visibleH = (frame.visible.height * frameH).coerceAtLeast(1f)
        val scale = maxOf(size.width / visibleW, size.height / visibleH)
        val offsetX = (size.width - visibleW * scale) / 2f
        val offsetY = (size.height - visibleH * scale) / 2f

        fun mapX(nx: Float) = offsetX + (nx - frame.visible.left) * frameW * scale
        fun mapY(ny: Float) = offsetY + (ny - frame.visible.top) * frameH * scale

        fun dashed(rect: NormalizedRect, color: Color) {
            drawRect(
                color = color,
                topLeft = Offset(mapX(rect.left), mapY(rect.top)),
                size = Size(mapX(rect.right) - mapX(rect.left), mapY(rect.bottom) - mapY(rect.top)),
                style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
            )
        }
        // The band that the date parser reads (cyan), and the scan window of the auto capture (magenta).
        dashed(frame.band, Color(0xCC00E5FF))
        dashed(frame.window, Color(0xCCFF4081))

        val strokeWidth = 1.5.dp.toPx()
        val pad = 2.dp.toPx()
        for (box in frame.boxes) {
            val left = mapX(box.left)
            val top = mapY(box.top)
            val right = mapX(box.right)
            val bottom = mapY(box.bottom)
            if (right < 0f || left > size.width || bottom < 0f || top > size.height) continue
            val boxColor = if (box.inBand) Color(0xFF00E676) else Color(0xCCFFCA28)
            drawRect(
                color = boxColor,
                topLeft = Offset(left, top),
                size = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
                style = Stroke(width = strokeWidth),
            )
            val snippet = if (box.text.length > 28) box.text.take(27) + "…" else box.text
            val measured = textMeasurer.measure(snippet, style = labelStyle)
            val labelX = left.coerceIn(0f, (size.width - measured.size.width - pad * 2).coerceAtLeast(0f))
            val labelY = (top - measured.size.height - pad * 2).coerceAtLeast(0f)
            drawRect(
                color = Color(0xB8000000),
                topLeft = Offset(labelX, labelY),
                size = Size(measured.size.width + pad * 2, measured.size.height + pad * 2),
            )
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(labelX + pad, labelY + pad),
            )
        }
    }
}

@Composable
private fun DateScanDebugPanel(
    live: List<ReportLine>,
    captured: List<ReportLine>,
    still: StillDebugSummary?,
    frozen: Boolean,
    onToggleFreeze: () -> Unit,
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500)
            copied = false
        }
    }
    val scheme = MaterialTheme.colorScheme
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)

    @Composable
    fun Mono(line: ReportLine) {
        val color = when (line.tone) {
            Tone.NORMAL -> scheme.onSurface
            Tone.MUTED -> scheme.onSurfaceVariant
            Tone.HIGHLIGHT -> scheme.primary
        }
        line.display?.let { Text(it, color = color, style = mono) }
    }

    OutlinedCard(Modifier.fillMaxWidth().testTag("date_debug_panel")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.debug_ocr_title),
                    color = scheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onToggleFreeze, Modifier.testTag("date_debug_freeze")) {
                        Text(stringResource(if (frozen) R.string.debug_ocr_resume else R.string.debug_ocr_freeze))
                    }
                    if (live.isNotEmpty() || still != null) {
                        TextButton(
                            onClick = {
                                val report = (live + captured).report("\n")
                                context.getSystemService(ClipboardManager::class.java)
                                    ?.setPrimaryClip(ClipData.newPlainText("CVKE OCR Debug", report))
                                copied = true
                            },
                            Modifier.testTag("date_debug_copy"),
                        ) {
                            Text(stringResource(if (copied) R.string.debug_ocr_copied else R.string.debug_ocr_copy))
                        }
                    }
                }
            }
            if (live.isEmpty()) {
                Mono(ReportLine("Stage 1 · live", Tone.HIGHLIGHT))
                Mono(ReportLine(stringResource(R.string.debug_ocr_waiting), Tone.MUTED))
            } else {
                live.forEach { Mono(it) }
            }
            if (still != null) {
                captured.forEach { Mono(it) }
                DebugBitmap(still.crop, stringResource(R.string.debug_ocr_still_crop))
                DebugBitmap(still.enhancedPreview, stringResource(R.string.debug_ocr_enhanced_preview))
            }
        }
    }
}

@Composable
private fun DebugBitmap(bitmap: Bitmap?, description: String) {
    if (bitmap == null || bitmap.isRecycled) return
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    Image(
        bitmap = imageBitmap,
        contentDescription = description,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 96.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
        contentScale = ContentScale.Fit,
    )
}

private fun formatLines(lines: List<String>): String =
    if (lines.isEmpty()) "(none)" else lines.joinToString(" | ") { "\"$it\"" }

private fun formatCandidates(candidates: List<DateCandidate>): String =
    if (candidates.isEmpty()) "none" else candidates.joinToString("; ") { "${it.date.text} [${it.kind.name}] \"${it.text}\"" }

private enum class Tone { NORMAL, MUTED, HIGHLIGHT }

/** The panel can shorten long lists. Copy and Logcat always include the full text. */
private data class ReportLine(val text: String, val tone: Tone = Tone.NORMAL, val display: String? = text)

private fun List<ReportLine>.report(separator: String) = joinToString(separator) { it.text }

private fun parsed(candidates: List<DateCandidate>) =
    ReportLine("Parsed: ${formatCandidates(candidates)}", if (candidates.isEmpty()) Tone.MUTED else Tone.HIGHLIGHT)

private fun DateScanDebugFrame.liveLines(gate: GateState, text: LiveText, zoom: Float, pending: String) = buildList {
    add(ReportLine("Stage 1 · live", Tone.HIGHLIGHT))
    val summary = String.format(
        Locale.US, "#%d • %dx%d • %.1fx • %dms • sharp %.1f",
        frameNumber, frameWidth, frameHeight, zoom, durationMillis, sharpness,
    )
    add(ReportLine(summary))
    add(ReportLine("Gate: ${gate.name} • text ${text.name}"))
    add(ReportLine("Window (${windowLines.size}): ${formatLines(windowLines)}", Tone.MUTED))
    val band = "Band (${mergedLines.size}): ${formatLines(mergedLines)}"
    add(ReportLine(band, display = band.takeUnless { mergedLines == windowLines }))
    if (outOfBandLines.isNotEmpty()) {
        val prefix = "Outside band (${outOfBandLines.size}): "
        val suffix = if (outOfBandLines.size > 3) " (+${outOfBandLines.size - 3})" else ""
        add(ReportLine(prefix + formatLines(outOfBandLines), Tone.MUTED, prefix + formatLines(outOfBandLines.take(3)) + suffix))
    }
    add(parsed(candidates))
    if (pending.isNotEmpty()) add(ReportLine("Confirming: $pending", Tone.HIGHLIGHT))
}

private fun StillDebugSummary.stillLines() = buildList {
    add(ReportLine("Stage 2 · last still", Tone.HIGHLIGHT))
    val sizes = "still ${stillWidth}x$stillHeight • crop ${cropWidth}x$cropHeight"
    add(ReportLine("${trigger.name} • $sizes • ${totalMillis}ms • won: ${winningPass ?: "none"}"))
    for (pass in passes) {
        val text = "${pass.label} ${pass.width}x${pass.height} ${pass.millis}ms → ${pass.candidates}: ${formatLines(pass.lines)}"
        add(ReportLine(text, if (pass.label == winningPass) Tone.HIGHLIGHT else Tone.MUTED))
    }
    add(parsed(candidates))
}
