// Let the person verify, pause, retry or remove the paired phone.
package com.cvke.fridge.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.household.Conflict
import com.cvke.fridge.household.HouseholdSharing
import com.cvke.fridge.household.SharingState
import com.cvke.fridge.household.SharingStatus
import java.time.Instant
import java.time.ZoneId

@Composable
internal fun HouseholdScreen(
    sharing: HouseholdSharing,
    snackbar: SnackbarHostState,
    undoPending: Boolean,
    foods: FoodTable?,
    onBack: () -> Unit,
) {
    val state by sharing.state.collectAsStateWithLifecycle()
    val permission = rememberSharingPermission(state, sharing)
    var unpair by rememberSaveable(state.paired) { mutableStateOf(false) }
    var entering by rememberSaveable(state.status) { mutableStateOf(state.status == SharingStatus.ADDRESS && !state.paired) }
    fun back() {
        if (entering) {
            entering = false
            if (state.status == SharingStatus.ADDRESS) sharing.setup()
            return
        }
        sharing.leaveSetup()
        onBack()
    }
    val review = state.review
    var comparing by retain(review) { mutableStateOf(false) }
    if (comparing && review != null && !state.approved) {
        StockReviewScreen(review, foods, onClose = { comparing = false }, onConfirm = {
            comparing = false
            sharing.confirm(it)
        })
        return
    }
    BackHandler(onBack = ::back)
    SubScreen(stringResource(R.string.sharing_title), ::back, snackbar = snackbar, tag = "sharing_screen") { padding ->
        key(state.status, entering) {
            FormColumn(padding) {
                if (state.status == SharingStatus.CHECKING) {
                    LoadingRow()
                    return@FormColumn
                }
                val title = when {
                    entering && state.status == SharingStatus.SETUP -> R.string.sharing_enter
                    undoPending && (state.status == SharingStatus.WAITING || state.status == SharingStatus.SYNCED) ->
                        R.string.sharing_wait_undo
                    else -> state.label()
                }
                Text(
                    stringResource(title),
                    Modifier.testTag("sharing_status").semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    },
                    style = MaterialTheme.typography.titleLarge,
                )
                when (state.status) {
                    SharingStatus.OFF, SharingStatus.ACCESS -> SharingConsent(state, permission)
                    SharingStatus.SETUP -> if (entering) {
                        AddressForm(state, sharing, ::back)
                    } else {
                        Text(stringResource(R.string.sharing_role))
                        Button(sharing::host, Modifier.action("sharing_host")) { Text(stringResource(R.string.sharing_host)) }
                        OutlinedButton({ entering = true }, Modifier.action("sharing_guest")) {
                            Text(stringResource(R.string.sharing_guest))
                        }
                    }
                    SharingStatus.ADDRESS, SharingStatus.REVIEW_WIFI -> AddressForm(state, sharing, ::back)
                    SharingStatus.LISTENING -> {
                        LocalAddress(state)
                        Text(stringResource(R.string.sharing_listening_body))
                        CancelPairing(sharing)
                    }
                    SharingStatus.VERIFY -> VerifyPhone(checkNotNull(state.code), sharing)
                    SharingStatus.CONNECTING, SharingStatus.APPROVING -> {
                        LoadingRow()
                        if (!state.paired) CancelPairing(sharing)
                    }
                    SharingStatus.CHECKING -> Unit
                    SharingStatus.CONFLICT -> if (review == null || undoPending) {
                        SyncDetails(state, sharing, undoPending)
                    } else {
                        ReviewPrompt(state, sharing) { comparing = true }
                    }
                    else -> SyncDetails(state, sharing, undoPending)
                }
                if (state.paired) {
                    TextButton({ unpair = true }, Modifier.action("sharing_unpair")) {
                        Text(stringResource(R.string.sharing_unpair), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    if (state.paired && unpair) {
        UnpairDialog(onDismiss = { unpair = false }, onConfirm = {
            unpair = false
            sharing.unpair()
        })
    }
}

@Composable
internal fun SharingNotice(sharing: HouseholdSharing, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val state by sharing.state.collectAsStateWithLifecycle()
    val label = when (state.notice) {
        SharingStatus.CONFLICT -> R.string.sharing_needs_choice
        SharingStatus.WIFI -> R.string.sharing_offline
        SharingStatus.WAITING -> R.string.sharing_not_current
        null -> return
        else -> R.string.sharing_needs_check
    }
    TextButton(onOpen, modifier.heightIn(min = 48.dp).testTag("sharing_attention")) {
        Column {
            Text(stringResource(label))
            LastSync(state.lastSync)
        }
    }
}

@Composable
private fun ReviewPrompt(state: SharingState, sharing: HouseholdSharing, onReview: () -> Unit) {
    val review = checkNotNull(state.review)
    if (state.approved) {
        Text(stringResource(R.string.review_waiting), Modifier.testTag("review_waiting"))
        Button(sharing::retry, Modifier.action("sharing_retry")) { Text(stringResource(R.string.sharing_retry)) }
        TextButton(sharing::reconsider, Modifier.action("review_reconsider")) { Text(stringResource(R.string.review_reconsider)) }
    } else {
        if (state.different) Text(stringResource(R.string.review_different), color = MaterialTheme.colorScheme.error)
        val food = review.choices.firstOrNull()
        val code = review.codes.firstOrNull()
        if (food != null) {
            Text(stringResource(R.string.review_name, food.name))
        } else if (code != null) {
            Text(stringResource(R.string.review_code_conflict, code.here.name, code.there.name))
        }
        Button(onReview, Modifier.action("review_start")) { Text(stringResource(R.string.review_title)) }
        TextButton(sharing::retry, Modifier.action("sharing_retry")) { Text(stringResource(R.string.sharing_retry)) }
    }
    OutlinedButton(sharing::pause, Modifier.action("sharing_pause")) { Text(stringResource(R.string.sharing_pause)) }
    var recovery by remember { mutableStateOf(false) }
    TextButton({ recovery = !recovery }, Modifier.action("sharing_recovery")) {
        Text(stringResource(R.string.review_more))
    }
    if (recovery) RecoverySteps()
}

@Composable
private fun RecoverySteps() {
    Text(stringResource(R.string.sharing_recovery))
    Text(stringResource(R.string.sharing_first_copy))
    Text(stringResource(R.string.sharing_pick_copy))
    Text(stringResource(R.string.sharing_other_copy))
    Text(stringResource(R.string.sharing_pair_copy))
}

@Composable
private fun LocalAddress(state: SharingState) {
    val address = state.wifi?.local ?: return
    SurfaceCard(Modifier.fillMaxWidth(), prominent = true) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.sharing_address_label), style = MaterialTheme.typography.labelLarge)
            Text(
                address,
                Modifier.testTag("sharing_address"),
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
            )
        }
    }
}

@Composable
private fun AddressForm(state: SharingState, sharing: HouseholdSharing, changeRole: () -> Unit) {
    var address by rememberSaveable(state.peer) { mutableStateOf(state.peer.orEmpty()) }
    val invalid = state.status == SharingStatus.ADDRESS
    if (state.paired) {
        LocalAddress(state)
        Text(stringResource(R.string.sharing_review_body))
    } else {
        Text(stringResource(R.string.sharing_enter_help))
    }
    OutlinedTextField(
        value = address,
        onValueChange = { if (it.length <= 15) address = it },
        modifier = Modifier.fillMaxWidth().testTag("sharing_peer"),
        label = { Text(stringResource(R.string.sharing_peer)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
        isError = invalid && address == state.peer,
    )
    if (invalid) Text(stringResource(R.string.sharing_address_help), color = MaterialTheme.colorScheme.error)
    Button(
        { if (state.paired) sharing.approveWifi(address.trim()) else sharing.join(address.trim()) },
        Modifier.action("sharing_connect"),
        enabled = address.isNotBlank(),
    ) { Text(stringResource(if (state.paired) R.string.sharing_use_wifi else R.string.sharing_connect)) }
    if (!state.paired) TextButton(changeRole, Modifier.action("sharing_change_role")) {
        Text(stringResource(R.string.sharing_change_role))
    }
}

@Composable
private fun VerifyPhone(code: String, sharing: HouseholdSharing) {
    Text(stringResource(R.string.sharing_verify_body))
    val parts = code.chunked(4)
    SurfaceCard(Modifier.fillMaxWidth(), prominent = true) {
        Text(
            parts.joinToString(" "),
            Modifier.padding(16.dp).testTag("sharing_code").clearAndSetSemantics {
                contentDescription = parts.joinToString(", ") { it.toList().joinToString(" ") }
            },
            style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
        )
    }
    Button({ sharing.confirm(code) }, Modifier.action("sharing_confirm")) { Text(stringResource(R.string.sharing_confirm)) }
    CancelPairing(sharing)
}

@Composable
private fun CancelPairing(sharing: HouseholdSharing) {
    OutlinedButton(sharing::cancel, Modifier.action("sharing_cancel")) { Text(stringResource(R.string.sharing_cancel)) }
}

@Composable
private fun LastSync(lastSync: Long?) {
    lastSync?.let {
        val time = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
        Text(
            stringResource(R.string.sharing_last_sync, dateText(time.toLocalDate()), timeText(time.toLocalTime())),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SyncDetails(state: SharingState, sharing: HouseholdSharing, undoPending: Boolean) {
    val status = state.status
    val body = when (status) {
        SharingStatus.WIFI -> R.string.sharing_wifi_error
        SharingStatus.WAITING -> R.string.sharing_waiting_body
        SharingStatus.SYNCED -> R.string.sharing_synced_body
        SharingStatus.PAUSED -> R.string.sharing_paused_body
        SharingStatus.CONFLICT -> when (state.conflict) {
            Conflict.BARCODE -> R.string.sharing_barcode_conflict
            Conflict.ID -> R.string.sharing_id_conflict
            Conflict.STOCK -> R.string.sharing_stock_conflict
            Conflict.LIMIT -> R.string.sharing_too_large
            else -> R.string.sharing_invalid_log
        }
        SharingStatus.INCOMPATIBLE -> R.string.sharing_update
        SharingStatus.PAIR_AGAIN -> R.string.sharing_identity
        SharingStatus.OFF_FAILED -> R.string.sharing_off_failed_body
        SharingStatus.SYNCING -> null
        SharingStatus.SAVED_HERE -> R.string.sharing_saved_here
        else -> if (state.paired) R.string.sharing_failed_body else R.string.sharing_setup_failed
    }
    val waiting = undoPending && (status == SharingStatus.WAITING || status == SharingStatus.SYNCED)
    when {
        waiting -> Text(stringResource(R.string.sharing_undo_wait), Modifier.testTag("sharing_undo_wait"))
        body != null -> Text(stringResource(body))
        else -> LoadingRow()
    }
    if (status == SharingStatus.CONFLICT) {
        var recovery by rememberSaveable { mutableStateOf(false) }
        TextButton({ recovery = !recovery }, Modifier.action("sharing_recovery")) {
            Text(stringResource(if (recovery) R.string.sharing_hide else R.string.review_more))
        }
        if (recovery) RecoverySteps()
    }
    if (status == SharingStatus.SYNCED && state.resolved.isNotEmpty()) {
        ResolvedStock(state.resolved)
    }
    LastSync(state.lastSync)
    when {
        status == SharingStatus.OFF_FAILED -> return
        !state.paired -> Button(sharing::setup, Modifier.action("sharing_retry")) { Text(stringResource(R.string.action_try_again)) }
        status == SharingStatus.PAUSED ->
            Button(sharing::retry, Modifier.action("sharing_resume")) { Text(stringResource(R.string.sharing_resume)) }
        else -> {
            if (status != SharingStatus.SYNCING) {
                if (!undoPending) Button(sharing::retry, Modifier.action("sharing_retry")) { Text(stringResource(R.string.sharing_retry)) }
                OutlinedButton(sharing::setup, Modifier.action("sharing_wifi")) { Text(stringResource(R.string.sharing_edit_wifi)) }
            }
            OutlinedButton(sharing::pause, Modifier.action("sharing_pause")) { Text(stringResource(R.string.sharing_pause)) }
        }
    }
}

@Composable
private fun UnpairDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sharing_unpair_title)) },
        text = { Text(stringResource(R.string.sharing_unpair_body), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onConfirm, Modifier.heightIn(min = 48.dp).testTag("sharing_unpair_confirm")) {
                Text(stringResource(R.string.sharing_unpair), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

private fun Modifier.action(tag: String) = fillMaxWidth().heightIn(min = 48.dp).testTag(tag)

@StringRes
internal fun SharingState.label() = when (status) {
    SharingStatus.CHECKING -> R.string.sharing_title
    SharingStatus.OFF -> R.string.sharing_intro
    SharingStatus.ACCESS -> R.string.sharing_permission
    SharingStatus.WIFI -> R.string.sharing_no_wifi
    SharingStatus.SETUP -> R.string.sharing_setup_title
    SharingStatus.ADDRESS -> R.string.sharing_address_error
    SharingStatus.REVIEW_WIFI -> R.string.sharing_review
    SharingStatus.LISTENING -> R.string.sharing_listening
    SharingStatus.CONNECTING -> R.string.sharing_connecting
    SharingStatus.VERIFY -> R.string.sharing_verify
    SharingStatus.APPROVING -> R.string.sharing_approving
    SharingStatus.WAITING -> R.string.sharing_waiting
    SharingStatus.SYNCING -> R.string.sharing_syncing
    SharingStatus.SYNCED -> R.string.sharing_synced
    SharingStatus.PAUSED -> R.string.sharing_paused
    SharingStatus.CONFLICT -> R.string.sharing_conflict
    SharingStatus.SAVED_HERE -> R.string.sharing_pair_failed
    SharingStatus.FAILED -> if (paired) R.string.sharing_failed else R.string.sharing_pair_failed
    SharingStatus.INCOMPATIBLE -> R.string.sharing_incompatible
    SharingStatus.PAIR_AGAIN -> R.string.sharing_pair_again
    SharingStatus.OFF_FAILED -> R.string.sharing_off_failed
}
