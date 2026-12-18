// Let the person choose a photo from the camera or photo picker.
package com.cvke.fridge.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.cvke.fridge.R
import com.cvke.fridge.ui.theme.BrandSpinner
import kotlinx.coroutines.launch

class PhotoContracts(
    val pickPhoto: ActivityResultContract<Unit, Uri?>,
    val takePhoto: ActivityResultContract<Uri, Boolean>,
)

class PhotoSources(val canTake: Boolean, val take: () -> Unit, val choose: () -> Unit)

private enum class CameraDialog { NONE, EXPLAIN, BLOCKED }

@Composable
fun rememberPhotoSources(
    contracts: PhotoContracts,
    newCapture: suspend () -> Uri,
    onPicture: (Uri) -> Unit,
): PhotoSources {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val canTake = remember(context) {
        val manager = context.packageManager
        manager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) &&
            Intent(MediaStore.ACTION_IMAGE_CAPTURE).resolveActivity(manager) != null
    }
    var dialog by rememberSaveable { mutableStateOf(CameraDialog.NONE) }
    var capture by rememberSaveable { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(contracts.pickPhoto) { uri -> if (uri != null) onPicture(uri) }
    val camera = rememberLauncherForActivityResult(contracts.takePhoto) { taken ->
        val uri = capture?.let(Uri::parse)
        capture = null
        if (taken && uri != null) onPicture(uri)
    }
    fun startCamera() {
        scope.launch {
            val uri = newCapture()
            capture = uri.toString()
            try {
                camera.launch(uri)
            } catch (_: ActivityNotFoundException) {
                capture = null
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        when {
            allowed -> startCamera()
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false -> dialog = CameraDialog.BLOCKED
        }
    }
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    when (dialog) {
        CameraDialog.NONE -> Unit
        CameraDialog.EXPLAIN -> PermissionDialog(
            tag = "photo_camera_explain",
            icon = R.drawable.ic_camera,
            title = R.string.photo_camera_title,
            body = R.string.photo_camera_body,
            confirmTag = "photo_camera_continue",
            confirmLabel = R.string.action_continue,
            dismissLabel = R.string.action_not_now,
            onDismiss = { dialog = CameraDialog.NONE },
            onConfirm = { permission.launch(Manifest.permission.CAMERA) },
        )
        CameraDialog.BLOCKED -> PermissionDialog(
            tag = "photo_camera_blocked",
            icon = R.drawable.ic_camera_off,
            title = R.string.camera_denied_title,
            body = R.string.photo_camera_blocked_body,
            confirmTag = "photo_camera_settings",
            confirmLabel = R.string.camera_open_settings,
            dismissLabel = R.string.action_cancel,
            onDismiss = { dialog = CameraDialog.NONE },
            onConfirm = { openAppSettings(context) },
        )
    }

    return PhotoSources(
        canTake = canTake,
        take = { if (granted()) startCamera() else dialog = CameraDialog.EXPLAIN },
        choose = { picker.launch(Unit) },
    )
}

@Composable
fun PhotoButtons(sources: PhotoSources, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (sources.canTake) {
            PhotoButton(R.drawable.ic_camera, R.string.photo_take, "photo_take", sources.take)
        }
        PhotoButton(R.drawable.ic_image_plus, R.string.photo_choose, "photo_choose", sources.choose)
    }
}

@Composable
fun ChangePhotoButton(sources: PhotoSources) {
    OptionMenu(anchor = { open ->
        PhotoButton(R.drawable.ic_image_edit, R.string.photo_change, "photo_change", if (sources.canTake) open else sources.choose)
    }) {
        MenuItem(stringResource(R.string.photo_take), "photo_change_take", R.drawable.ic_camera, onClick = sources.take)
        MenuItem(stringResource(R.string.photo_choose), "photo_change_choose", R.drawable.ic_image_plus, onClick = sources.choose)
    }
}

@Composable
fun PhotoButton(@DrawableRes icon: Int, @StringRes label: Int, tag: String, onClick: () -> Unit) {
    TextButton(onClick, Modifier.testTag(tag), contentPadding = ButtonDefaults.TextButtonWithIconContentPadding) {
        ButtonLabel(icon, stringResource(label))
    }
}

@Composable
internal fun PhotoAddingRow(tag: String, modifier: Modifier = Modifier) {
    Row(
        modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandSpinner()
        Text(stringResource(R.string.photo_adding), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
    }
}
