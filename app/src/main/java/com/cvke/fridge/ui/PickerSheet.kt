// Shared fields and bottom sheets for single selections.
package com.cvke.fridge.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R

@Composable
internal fun ChoiceField(
    label: String,
    value: String,
    tag: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    background: Color = MaterialTheme.colorScheme.secondaryContainer,
    foreground: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    problem: String? = null,
    sheet: @Composable (dismiss: () -> Unit) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Surface(
        onClick = {
            focus.clearFocus()
            open = true
        },
        modifier = modifier.fillMaxWidth().semantics { if (problem != null) error(problem) }.testTag(tag),
        shape = MaterialTheme.shapes.large,
        color = if (problem == null) background else MaterialTheme.colorScheme.errorContainer,
        contentColor = if (problem == null) foreground else MaterialTheme.colorScheme.onErrorContainer,
    ) {
        ChoiceLabel(label, problem ?: value, icon)
    }
    if (open) sheet { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickerSheet(
    title: String,
    tag: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.testTag("${tag}_sheet"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title, Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
            )
            IconButton(onDismiss, Modifier.testTag("${tag}_close")) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.action_close))
            }
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
internal fun PickerOptions(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
internal fun PickerRow(
    label: String,
    @DrawableRes icon: Int,
    chosen: Boolean,
    tag: String,
    subtitle: String? = null,
    onPick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 62.dp).clip(MaterialTheme.shapes.large)
            .background(if (chosen) scheme.primary else scheme.surfaceContainerHighest)
            .selectable(chosen, role = Role.RadioButton, onClick = onPick)
            .testTag(tag).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(40.dp).background(if (chosen) scheme.onPrimary else scheme.surface, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), tint = scheme.primary)
        }
        Column(Modifier.weight(1f)) {
            Text(
                label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                color = if (chosen) scheme.onPrimary else scheme.onSurface,
            )
            if (subtitle != null) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodyMedium,
                    color = if (chosen) scheme.onPrimary else scheme.onSurfaceVariant,
                )
            }
        }
        if (chosen) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(24.dp), tint = scheme.onPrimary)
    }
}
