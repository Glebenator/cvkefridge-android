// Show the receipt camera, manual entry and recovery after an unsuccessful read.
package com.cvke.fridge.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.inventory.ReceiptCorrections
import com.cvke.fridge.inventory.ReceiptReview
import com.cvke.fridge.scan.CameraStatus
import com.cvke.fridge.scan.ReceiptItem
import com.cvke.fridge.scan.ReceiptParser
import com.cvke.fridge.scan.ScanRead
import com.cvke.fridge.scan.readReceipt
import com.cvke.fridge.scan.receiptCamera
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val RECEIPT_SCANNER = ScannerConfig(
    title = R.string.receipt_scan,
    screenTag = "receipt_scan_screen",
    panelTag = "receipt_panel",
    combineAccessAndPanel = true,
    windowHeightRatio = null,
    askTitle = R.string.receipt_allow,
    askBody = R.string.receipt_ask,
    deniedBody = R.string.receipt_denied,
    noneBody = R.string.receipt_no_camera,
    failedBody = R.string.receipt_camera_failed,
    hint = R.string.receipt_hint,
    slowHint = R.string.receipt_hint,
    description = R.string.receipt_camera_description,
)

@Composable
internal fun ReceiptCapture(
    ready: FridgeUiState.Ready,
    openAreaId: String?,
    separator: Char,
    readsWithoutCamera: Flow<ScanRead>,
    corrections: () -> Map<String, String>,
    onReview: (ReceiptReview) -> Unit,
    onClose: () -> Unit,
    onAddByHand: () -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var reading by remember { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun read(source: suspend () -> List<ReceiptItem>) {
        if (reading) return
        reading = true
        failed = false
        scope.launch {
            val review = try {
                withTimeoutOrNull(30_000) {
                    val items = source()
                    if (items.isEmpty()) null else withContext(Dispatchers.Default) {
                        ReceiptReview.prepare(
                            items, checkNotNull(ready.stock), ready.foods, ready.inventory.storageAreas,
                            ready.lastAreaId, openAreaId, separator, ReceiptCorrections(corrections(), ready.inventory),
                        ) { ensureActive() }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            ensureActive()
            if (review != null) onReview(review) else {
                reading = false
                failed = true
            }
        }
    }

    val onLines by rememberUpdatedState { lines: List<String> ->
        read { withContext(Dispatchers.Default) { ReceiptParser.read(lines) { ensureActive() } } }
    }
    LaunchedEffect(readsWithoutCamera) {
        readsWithoutCamera.collect { if (it is ScanRead.Lines) onLines(it.lines) }
    }
    val manual = @Composable {
        OutlinedButton(onAddByHand, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("receipt_manual")) {
            ButtonLabel(R.drawable.ic_pencil_plus, stringResource(R.string.action_add_by_hand))
        }
    }
    val retry = @Composable {
        Button({ attempt++ }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("receipt_retry_camera")) {
            Text(stringResource(R.string.action_try_again))
        }
    }
    key(attempt) {
        val camera = remember {
            try {
                receiptCamera()
            } catch (_: RuntimeException) {
                null
            }
        }
        if (camera == null) {
            SubScreen(stringResource(R.string.receipt_scan), onClose, null, "receipt_scan_screen", close = true) { padding ->
                FormColumn(padding) {
                    Text(stringResource(R.string.receipt_camera_failed))
                    retry()
                    manual()
                    ScannerPrivacyNote(R.string.receipt_privacy, "receipt_privacy")
                }
            }
        } else ScannerScaffold(camera, RECEIPT_SCANNER, reading = false, onClose = onClose, cameraControls = { state ->
            if (state.status == CameraStatus.FAILED && !reading) {
                retry()
            } else {
                Text(stringResource(R.string.receipt_hint), style = MaterialTheme.typography.bodyMedium)
                if (reading) {
                    ScannerProgress(stringResource(R.string.receipt_reading), Modifier.heightIn(min = 48.dp).testTag("receipt_reading"))
                } else {
                    Button(
                        onClick = { read { camera.readReceipt() } },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("receipt_capture"),
                        enabled = state.status == CameraStatus.RUNNING && state.canCapture,
                    ) {
                        ButtonLabel(R.drawable.ic_camera, stringResource(R.string.receipt_capture))
                    }
                }
            }
        }) {
            if (failed) Text(
                stringResource(R.string.receipt_unreadable),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("receipt_unreadable"),
                color = MaterialTheme.colorScheme.error,
            )
            manual()
            ScannerPrivacyNote(R.string.receipt_privacy, "receipt_privacy")
        }
    }
}
