package com.cvke.fridge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.ui.theme.BrandSpinner
import com.cvke.fridge.ui.theme.SliceComposition

// FridgeFriend has no parts for these two cases. It shows its own sample as real food, and it hides a failed load.

/** Says that the food on the screen is the sample of the debug build. */
@Composable
fun SampleNote(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.sample_note),
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("sample_note"),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelLarge,
    )
}

/**
 * An empty state: the slice of the house brand above the [title]. It is for a screen or a group with no food, not
 * for a search or a filter with no result. The [action] is below the title.
 */
@Composable
fun EmptyState(title: String, tag: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 32.dp).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SliceComposition()
        Spacer(Modifier.height(16.dp))
        Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
        action()
    }
}

/** The buttons of an empty state that open the scanner and the form that adds food by hand. */
@Composable
fun AddFoodButtons(onScan: () -> Unit, onAddByHand: () -> Unit, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalButton(onScan, Modifier.testTag("empty_scan")) {
            ButtonLabel(R.drawable.ic_barcode_scan, stringResource(R.string.action_scan_barcode))
        }
        OutlinedButton(onAddByHand, Modifier.testTag("empty_add_food")) {
            ButtonLabel(R.drawable.ic_pencil_plus, stringResource(R.string.action_add_by_hand))
        }
    }
}

/** The change log could not be read: what failed, why, and the action, in the place of the content. */
@Composable
fun LoadFailed(onTryAgain: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 32.dp).testTag("load_failed"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(R.drawable.ic_alert),
            contentDescription = null,
            Modifier.size(28.dp),
            tint = MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.load_failed),
            Modifier.widthIn(max = 320.dp),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Button(onTryAgain) { Text(stringResource(R.string.action_try_again)) }
    }
}

@Composable
internal fun PaddingValues.horizontalPadding(extra: Dp = 0.dp): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(start = calculateStartPadding(direction) + extra, end = calculateEndPadding(direction) + extra)
}

@Composable
internal fun RowScope.ButtonLabel(@DrawableRes icon: Int, label: String) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    Text(label)
}

@Composable
internal fun LoadingRow(modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        BrandSpinner()
        Text(stringResource(R.string.loading), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Give the two items equal widths, or stack them when the text needs more space. */
@Composable
internal fun ResponsivePair(
    spacing: Dp,
    modifier: Modifier = Modifier,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(modifier) {
        if (maxWidth / LocalDensity.current.fontScale >= 264.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun OverflowMenu(
    tag: String,
    contentDescription: String,
    tint: Color? = null,
    content: @Composable (dismiss: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val dismiss = { open = false }
    Box {
        IconButton(onClick = { open = true }, Modifier.testTag(tag)) {
            Icon(painterResource(R.drawable.ic_more), contentDescription = contentDescription, tint = tint ?: LocalContentColor.current)
        }
        DropdownMenu(expanded = open, onDismissRequest = dismiss) { content(dismiss) }
    }
}

@Composable
internal fun PermissionDialog(
    tag: String,
    @DrawableRes icon: Int,
    @StringRes title: Int,
    @StringRes body: Int,
    confirmTag: String,
    @StringRes confirmLabel: Int,
    @StringRes dismissLabel: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(tag),
        icon = { Icon(painterResource(icon), contentDescription = null) },
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(body)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                Modifier.testTag(confirmTag),
            ) { Text(stringResource(confirmLabel)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(dismissLabel)) } },
    )
}

internal fun openAppSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
}
