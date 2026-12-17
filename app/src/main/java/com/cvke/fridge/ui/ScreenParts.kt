package com.cvke.fridge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

/** Quiet editorial hairline divider shared across flat lists and sections. */
@Composable
fun EditorialDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f))
}

/** Shared editorial section heading for flat screen sections. */
@Composable
fun EditorialSectionHeader(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(
        text,
        modifier.semantics { heading() },
        color = color,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
    )
}

/** Shared loading line with the brand spinner. */
@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 24.dp).testTag("loading"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandSpinner()
        Text(
            stringResource(R.string.loading),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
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
        Text(
            title,
            Modifier.widthIn(max = 320.dp),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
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
            Icon(painterResource(R.drawable.ic_barcode_scan), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.action_scan_barcode))
        }
        OutlinedButton(onAddByHand, Modifier.testTag("empty_add_food")) {
            Icon(painterResource(R.drawable.ic_pencil_plus), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.action_add_by_hand))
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
