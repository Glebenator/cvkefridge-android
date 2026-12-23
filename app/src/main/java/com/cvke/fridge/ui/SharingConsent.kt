// Explain the data transfer before requesting local network access and handle a denial.
package com.cvke.fridge.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.cvke.fridge.R
import com.cvke.fridge.household.HouseholdSharing
import com.cvke.fridge.household.SharingState
import com.cvke.fridge.household.SharingStatus
import com.cvke.fridge.household.hasLocalAccess

private enum class LocalAccess { GRANTED, CAN_ASK_AGAIN, NO_RATIONALE }

internal class SharingPermission(
    val required: Boolean,
    val openSettings: Boolean,
    val missingSettings: Boolean,
    val onClick: () -> Unit,
)

@Composable
internal fun rememberSharingPermission(state: SharingState, sharing: HouseholdSharing): SharingPermission {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun read() = when {
        context.hasLocalAccess() -> LocalAccess.GRANTED
        activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_LOCAL_NETWORK) == true ->
            LocalAccess.CAN_ASK_AGAIN
        else -> LocalAccess.NO_RATIONALE
    }
    val denied = state.status == SharingStatus.ACCESS
    var access by remember(context, activity, denied) { mutableStateOf(read()) }
    var resumePair by rememberSaveable { mutableStateOf(false) }
    var returned by rememberSaveable { mutableStateOf(false) }
    var missing by rememberSaveable { mutableStateOf(false) }
    fun proceed() {
        if (resumePair) sharing.retry() else sharing.setup()
    }
    fun result() {
        access = read()
        returned = true
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { result() }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result() }
    LifecycleResumeEffect(returned) {
        access = read()
        if (returned) {
            returned = false
            if (access == LocalAccess.GRANTED || sharing.state.value.status != SharingStatus.ACCESS) proceed()
        }
        onPauseOrDispose {}
    }
    fun useSettings() = denied && access == LocalAccess.NO_RATIONALE
    return SharingPermission(access != LocalAccess.GRANTED, useSettings(), missing) {
        resumePair = state.paired
        access = read()
        when {
            access == LocalAccess.GRANTED -> proceed()
            useSettings() -> {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:" + context.packageName).toUri())
                try {
                    missing = false
                    settings.launch(intent)
                } catch (_: ActivityNotFoundException) {
                    missing = true
                } catch (_: SecurityException) {
                    missing = true
                }
            }
            Build.VERSION.SDK_INT >= 37 -> request.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }
}

@Composable
internal fun SharingConsent(state: SharingState, permission: SharingPermission) {
    if (!state.paired) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        Text(stringResource(R.string.sharing_wifi_body))
        Text(stringResource(R.string.sharing_combine))
        Text(stringResource(R.string.sharing_agreement))
        TextButton({ expanded = !expanded }, Modifier.heightIn(min = 48.dp).testTag("sharing_disclosure")) {
            Text(stringResource(if (expanded) R.string.sharing_hide else R.string.sharing_scope))
        }
        if (expanded) {
            SurfaceCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.sharing_log), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.sharing_local), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.sharing_connection), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.sharing_route), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    val denied = state.status == SharingStatus.ACCESS && permission.required
    val settings = permission.openSettings
    if (permission.required) Text(stringResource(R.string.sharing_explain))
    if (denied) Text(stringResource(R.string.sharing_denied), Modifier.testTag("sharing_denied"))
    if (settings) {
        val help = if (permission.missingSettings) R.string.sharing_settings_missing else R.string.sharing_settings_help
        Text(stringResource(help))
    }
    val label = when {
        settings -> R.string.camera_open_settings
        denied -> R.string.sharing_permission
        else -> R.string.sharing_setup
    }
    Button(
        onClick = permission.onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(if (settings) "sharing_settings" else "sharing_setup"),
    ) { Text(stringResource(label)) }
}
