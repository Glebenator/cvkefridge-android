// Omit the debug controls from release builds.
package com.cvke.fridge

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.cvke.fridge.ui.DateScanDebugger

@Composable
fun TestReminderButton(onClick: () -> Unit, modifier: Modifier = Modifier) = Unit

private object NoDateScanDebugger : DateScanDebugger

@Composable
internal fun rememberDateScanDebugger(): DateScanDebugger = NoDateScanDebugger
