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
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.inventory.DateCandidate
import com.cvke.fridge.scan.DateScanDebugFrame
import com.cvke.fridge.scan.GateState
import com.cvke.fridge.scan.LiveText
import com.cvke.fridge.scan.NormalizedRect
import com.cvke.fridge.scan.StillDebugSummary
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

/** Top-bar toggle for the live OCR debug overlay and inspector on the date scanner (debug builds only). */
@Composable
fun DateScanDebugButton(enabled: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.debug_ocr_toggle_description)
    TextButton(
        onClick = onToggle,
        modifier = modifier.semantics { contentDescription = description }.testTag("date_debug"),
    ) {
        Text(stringResource(if (enabled) R.string.debug_ocr_on else R.string.debug_ocr_off))
    }
}

/**
 * Draws the scan window, the band that the date parser reads, and every recognised OCR text box over the camera
 * preview in debug builds. Green boxes are inside the band; amber boxes were seen outside the band and ignored. The
 * frame shows only its visible part ([DateScanDebugFrame.visible]) in the viewfinder, with fill centre.
 */
@Composable
fun DateScanDebugOverlay(
    enabled: Boolean,
    frame: DateScanDebugFrame?,
    modifier: Modifier = Modifier,
) {
    if (!enabled || frame == null || frame.frameWidth <= 0 || frame.frameHeight <= 0) return
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = remember {
        TextStyle(
            color = Color.White,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
    Canvas(modifier) {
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

/**
 * OCR telemetry card on the date scanner (debug builds only). Stage 1: the live frame (size, sharpness, gate state,
 * text in the window, parsed candidates, confirmation progress). Stage 2: the last still read (resolution, crop, each
 * pass with its lines, the winning pass, the time, and the crops). With Freeze and Copy.
 */
@Composable
fun DateScanDebugPanel(
    enabled: Boolean,
    frozen: Boolean,
    frame: DateScanDebugFrame?,
    gateState: GateState,
    liveText: LiveText,
    still: StillDebugSummary?,
    zoomRatio: Float,
    pending: List<Pair<CalendarDate, Int>>,
    requiredConfirmations: Int,
    onToggleFreeze: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!enabled) return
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

    OutlinedCard(modifier.fillMaxWidth().testTag("date_debug_panel")) {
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
                    if (frame != null || still != null) {
                        TextButton(
                            onClick = {
                                val report = buildString {
                                    frame?.let { appendLine(formatDebugReport(it, zoomRatio, pending, requiredConfirmations, gateState)) }
                                    still?.let { append(formatStillReport(it)) }
                                }.trimEnd()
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
            Text("Stage 1 · live", color = scheme.primary, style = mono)
            if (frame == null) {
                Text(stringResource(R.string.debug_ocr_waiting), color = scheme.onSurfaceVariant, style = mono)
            } else {
                Text(
                    String.format(
                        Locale.US,
                        "#%d • %dx%d • %.1fx • %dms • sharp %.1f",
                        frame.frameNumber,
                        frame.frameWidth,
                        frame.frameHeight,
                        zoomRatio,
                        frame.durationMillis,
                        frame.sharpness,
                    ),
                    color = scheme.onSurface,
                    style = mono,
                )
                Text("Gate: ${gateState.name} • text ${liveText.name}", color = scheme.onSurface, style = mono)
                Text(
                    "Window (${frame.windowLines.size}): ${formatLines(frame.windowLines)}",
                    color = scheme.onSurfaceVariant,
                    style = mono,
                )
                if (frame.mergedLines != frame.windowLines) {
                    Text(
                        "Band (${frame.mergedLines.size}): ${formatLines(frame.mergedLines)}",
                        color = scheme.onSurface,
                        style = mono,
                    )
                }
                if (frame.outOfBandLines.isNotEmpty()) {
                    val shown = frame.outOfBandLines.take(3)
                    val suffix = if (frame.outOfBandLines.size > 3) " (+${frame.outOfBandLines.size - 3})" else ""
                    Text(
                        "Outside band (${frame.outOfBandLines.size}): ${formatLines(shown)}$suffix",
                        color = scheme.onSurfaceVariant,
                        style = mono,
                    )
                }
                Text(
                    "Parsed: ${formatCandidates(frame.candidates)}",
                    color = if (frame.candidates.isNotEmpty()) scheme.primary else scheme.onSurfaceVariant,
                    style = mono,
                )
                if (pending.isNotEmpty()) {
                    val pendingText = pending.joinToString(", ") { (date, count) ->
                        "${date.text} ($count/$requiredConfirmations)"
                    }
                    Text("Confirming: $pendingText", color = scheme.primary, style = mono)
                }
            }
            if (still != null) {
                Text("Stage 2 · last still", color = scheme.primary, style = mono)
                Text(
                    String.format(
                        Locale.US,
                        "%s • still %dx%d • crop %dx%d • %dms • won: %s",
                        still.trigger.name,
                        still.stillWidth,
                        still.stillHeight,
                        still.cropWidth,
                        still.cropHeight,
                        still.totalMillis,
                        still.winningPass ?: "none",
                    ),
                    color = scheme.onSurface,
                    style = mono,
                )
                for (pass in still.passes) {
                    Text(
                        "${pass.label} ${pass.width}x${pass.height} ${pass.millis}ms → ${pass.candidates}: ${formatLines(pass.lines)}",
                        color = if (pass.label == still.winningPass) scheme.primary else scheme.onSurfaceVariant,
                        style = mono,
                    )
                }
                Text(
                    "Parsed: ${formatCandidates(still.candidates)}",
                    color = if (still.candidates.isNotEmpty()) scheme.primary else scheme.onSurfaceVariant,
                    style = mono,
                )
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

/** Logs concise per-frame OCR telemetry to Logcat (`adb logcat -s DateScan`) in debug builds. */
fun logDateScanDebug(
    frame: DateScanDebugFrame,
    zoomRatio: Float,
    pending: List<Pair<CalendarDate, Int>>,
    requiredConfirmations: Int,
    gateState: GateState,
) {
    Log.d("DateScan", formatDebugReport(frame, zoomRatio, pending, requiredConfirmations, gateState).replace('\n', ' '))
}

/** Logs the passes of the last still read to Logcat (`adb logcat -s DateScan`) in debug builds. */
fun logDateScanStill(still: StillDebugSummary) {
    Log.d("DateScan", formatStillReport(still).replace('\n', ' '))
}

private fun formatLines(lines: List<String>): String =
    if (lines.isEmpty()) "(none)" else lines.joinToString(" | ") { "\"$it\"" }

private fun formatCandidates(candidates: List<DateCandidate>): String =
    if (candidates.isEmpty()) "none" else candidates.joinToString("; ") { "${it.date.text} [${it.kind.name}] \"${it.text}\"" }

private fun formatDebugReport(
    frame: DateScanDebugFrame,
    zoomRatio: Float,
    pending: List<Pair<CalendarDate, Int>>,
    requiredConfirmations: Int,
    gateState: GateState,
): String = buildString {
    appendLine(
        String.format(
            Locale.US,
            "Live #%d (%dx%d, %.1fx, %dms, sharp %.1f, gate %s)",
            frame.frameNumber,
            frame.frameWidth,
            frame.frameHeight,
            zoomRatio,
            frame.durationMillis,
            frame.sharpness,
            gateState.name,
        ),
    )
    appendLine("Window: ${formatLines(frame.windowLines)}")
    appendLine("Band: ${formatLines(frame.mergedLines)}")
    if (frame.outOfBandLines.isNotEmpty()) {
        appendLine("Outside band: ${formatLines(frame.outOfBandLines)}")
    }
    appendLine("Parsed: ${formatCandidates(frame.candidates)}")
    if (pending.isNotEmpty()) {
        append("Confirming: ")
        append(pending.joinToString(", ") { (d, c) -> "${d.text} ($c/$requiredConfirmations)" })
    }
}.trimEnd()

private fun formatStillReport(still: StillDebugSummary): String = buildString {
    appendLine(
        String.format(
            Locale.US,
            "Still %s (%dx%d, crop %dx%d, %dms, won %s)",
            still.trigger.name,
            still.stillWidth,
            still.stillHeight,
            still.cropWidth,
            still.cropHeight,
            still.totalMillis,
            still.winningPass ?: "none",
        ),
    )
    for (pass in still.passes) {
        appendLine("${pass.label} ${pass.width}x${pass.height} ${pass.millis}ms -> ${pass.candidates}: ${formatLines(pass.lines)}")
    }
    append("Parsed: ${formatCandidates(still.candidates)}")
}.trimEnd()
