package com.cvke.fridge

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.scan.DateScanDebugFrame
import com.cvke.fridge.scan.GateState
import com.cvke.fridge.scan.LiveText
import com.cvke.fridge.scan.StillDebugSummary

/** The release build has no test reminder or OCR debug inspector, so each control is empty. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun TestReminderButton(onClick: () -> Unit, modifier: Modifier = Modifier) = Unit

@Suppress("UNUSED_PARAMETER")
@Composable
fun DateScanDebugButton(enabled: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) = Unit

@Suppress("UNUSED_PARAMETER")
@Composable
fun DateScanDebugOverlay(enabled: Boolean, frame: DateScanDebugFrame?, modifier: Modifier = Modifier) = Unit

@Suppress("UNUSED_PARAMETER")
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
) = Unit

@Suppress("UNUSED_PARAMETER")
fun logDateScanDebug(
    frame: DateScanDebugFrame,
    zoomRatio: Float,
    pending: List<Pair<CalendarDate, Int>>,
    requiredConfirmations: Int,
    gateState: GateState,
) = Unit

@Suppress("UNUSED_PARAMETER")
fun logDateScanStill(still: StillDebugSummary) = Unit
