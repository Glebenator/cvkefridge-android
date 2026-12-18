// Provide shared screen layouts, menus and status messages.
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.key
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.ui.theme.BrandSpinner
import com.cvke.fridge.ui.theme.Size
import com.cvke.fridge.ui.theme.SliceComposition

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

@Composable
internal fun ResponsivePair(
    modifier: Modifier = Modifier,
    minRowWidth: Dp = 324.dp,
    firstWeight: Float = 1f,
    verticalSpacing: Dp = 8.dp,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth / LocalDensity.current.fontScale >= minRowWidth) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                first(Modifier.weight(firstWeight).fillMaxHeight())
                second(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(verticalSpacing)) {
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
    enabled: Boolean = true,
    isCurrent: (() -> Boolean)? = null,
    content: @Composable MenuScope.() -> Unit,
) {
    OptionMenu(isCurrent = isCurrent, anchor = { open ->
        IconButton(onClick = open, Modifier.testTag(tag).menuClick(isCurrent, open), enabled = enabled) {
            Icon(painterResource(R.drawable.ic_more), contentDescription = contentDescription, tint = tint ?: LocalContentColor.current)
        }
    }, content = content)
}

@Composable
internal fun OptionMenu(
    anchor: @Composable (open: () -> Unit) -> Unit,
    isCurrent: (() -> Boolean)? = null,
    content: @Composable MenuScope.() -> Unit,
) {
    var open by remember(isCurrent) { mutableStateOf(false) }
    val dismiss = { open = false }
    Box {
        anchor { if (isCurrent?.invoke() != false) open = true }
        key(isCurrent) {
            DropdownMenu(expanded = open, onDismissRequest = dismiss) { MenuScope(dismiss, isCurrent).content() }
        }
    }
}

private fun Modifier.menuClick(isCurrent: (() -> Boolean)?, select: () -> Unit): Modifier =
    if (isCurrent == null) this else semantics {
        onClick {
            val allowed = isCurrent()
            if (allowed) select()
            allowed
        }
    }

internal class MenuScope(private val dismiss: () -> Unit, private val isCurrent: (() -> Boolean)?) {
    @Composable
    fun MenuItem(label: String, tag: String, @DrawableRes icon: Int? = null, checked: Boolean = false, onClick: () -> Unit) {
        val select = {
            dismiss()
            onClick()
        }
        DropdownMenuItem(
            text = { Text(label) },
            onClick = select,
            modifier = Modifier.testTag(tag).menuClick(isCurrent, select),
            leadingIcon = icon?.let { { Icon(painterResource(it), contentDescription = null) } },
            trailingIcon = if (checked) ({ Icon(painterResource(R.drawable.ic_check), contentDescription = null) }) else null,
        )
    }
}

@Composable
internal fun CenteredLazyColumn(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    listModifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    spacing: Dp = 8.dp,
    content: LazyListScope.() -> Unit,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = Size.contentMax).fillMaxSize().then(listModifier),
            state = state,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
    }
}

@Composable
internal fun SurfaceCard(
    modifier: Modifier,
    prominent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier,
        shape = if (prominent) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (prominent) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        content = content,
    )
}

@Composable
internal fun ListMessage(text: String, tag: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag(tag),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        action()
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
