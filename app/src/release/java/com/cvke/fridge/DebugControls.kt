package com.cvke.fridge

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.cvke.fridge.ui.DateScanDebugger

/** The release build has no test reminder or OCR debug inspector, so each control is empty. */
@Composable
fun TestReminderButton(onClick: () -> Unit, modifier: Modifier = Modifier) = Unit

private object NoDateScanDebugger : DateScanDebugger

@Composable
internal fun rememberDateScanDebugger(): DateScanDebugger = NoDateScanDebugger
