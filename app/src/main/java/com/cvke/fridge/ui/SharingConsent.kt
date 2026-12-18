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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.cvke.fridge.R
import com.cvke.fridge.household.HouseholdSharing
import com.cvke.fridge.household.SharingState
import com.cvke.fridge.household.SharingStatus
import com.cvke.fridge.household.hasLocalAccess

@Composable
internal fun SharingConsent(state: SharingState, sharing: HouseholdSharing) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val denied = state.status == SharingStatus.ACCESS
    var returning by rememberSaveable { mutableStateOf(false) }
    var missing by rememberSaveable { mutableStateOf(false) }
    fun proceed() {
        if (state.paired) sharing.retry() else sharing.setup()
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { proceed() }
    LifecycleResumeEffect(Unit) {
        if (returning && context.hasLocalAccess()) proceed()
        returning = false
        onPauseOrDispose {}
    }
    if (!state.paired) {
        Text(stringResource(R.string.sharing_wifi_body))
        SurfaceCard(Modifier.fillMaxWidth().testTag("sharing_disclosure")) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.sharing_scope), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.sharing_log), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.sharing_local), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(stringResource(R.string.sharing_combine))
        Text(stringResource(R.string.sharing_agreement))
    }
    val ask = Build.VERSION.SDK_INT >= 37 && !context.hasLocalAccess()
    val settings = ask && denied &&
        activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_LOCAL_NETWORK) != true
    if (ask) Text(stringResource(R.string.sharing_explain))
    if (denied) Text(stringResource(R.string.sharing_denied), Modifier.testTag("sharing_denied"))
    if (settings) Text(stringResource(if (missing) R.string.sharing_settings_missing else R.string.sharing_settings_help))
    val label = when {
        settings -> R.string.camera_open_settings
        denied -> R.string.sharing_permission
        else -> R.string.sharing_setup
    }
    Button(
        onClick = {
            when {
                context.hasLocalAccess() -> proceed()
                settings -> {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:" + context.packageName).toUri())
                    try {
                        returning = true
                        context.startActivity(intent)
                    } catch (_: ActivityNotFoundException) {
                        missing = true
                    } catch (_: SecurityException) {
                        missing = true
                    }
                }
                Build.VERSION.SDK_INT >= 37 -> request.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(if (settings) "sharing_settings" else "sharing_setup"),
    ) { Text(stringResource(label)) }
}
