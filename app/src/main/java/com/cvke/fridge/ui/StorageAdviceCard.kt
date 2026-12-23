// Show package instructions and storage advice for a food.
package com.cvke.fridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.inventory.GeneralAdvice
import com.cvke.fridge.inventory.KeepTime
import com.cvke.fridge.inventory.KindAdvice
import com.cvke.fridge.inventory.StorageAdvice

@Composable
fun StorageAdviceCard(advice: StorageAdvice, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    SurfaceCard(modifier.fillMaxWidth().testTag("storage_advice")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.storage_advice_title),
                Modifier.semantics { heading() },
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
            )
            advice.packageText?.let { PackageText(it) }
            if (advice.packageText != null && advice.general != null) HorizontalDivider(color = scheme.outlineVariant)
            advice.general?.let { General(it) }
        }
    }
}

@Composable
private fun PackageText(text: String) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.testTag("storage_advice_package"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, Modifier.size(20.dp), tint = scheme.primary)
            Text(stringResource(R.string.storage_advice_package), color = scheme.onSurface, style = MaterialTheme.typography.titleSmall)
        }
        Text(text, color = scheme.onSurface, style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(R.string.storage_advice_package_source),
            color = scheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun General(general: GeneralAdvice) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.testTag("storage_advice_general"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.storage_advice_general, general.foodName),
            color = scheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
        )
        general.usualKind?.let { kind ->
            Text(
                stringResource(R.string.storage_advice_usual, stringResource(kind.label())),
                color = scheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        general.kinds.forEach { KindLine(it) }
        Text(
            stringResource(R.string.storage_advice_general_source),
            color = scheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun KindLine(line: KindAdvice) {
    val name = stringResource(line.kind.label())
    val details = listOfNotNull(line.time?.let { keepTimeText(it) }, line.openedTime?.let { keepTimeText(it, opened = true) }, line.tip).joinToString(" ")
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(name) }
            append("  ")
            append(details)
        },
        Modifier.testTag("storage_advice_${line.kind.key}"),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
internal fun keepTimeText(time: KeepTime, opened: Boolean = false): String = pluralStringResource(
    when (time.unit) {
        KeepTime.Unit.DAYS -> if (opened) R.plurals.keep_time_opened_days else R.plurals.keep_time_days
        KeepTime.Unit.WEEKS -> if (opened) R.plurals.keep_time_opened_weeks else R.plurals.keep_time_weeks
        KeepTime.Unit.MONTHS -> if (opened) R.plurals.keep_time_opened_months else R.plurals.keep_time_months
        KeepTime.Unit.YEARS -> if (opened) R.plurals.keep_time_opened_years else R.plurals.keep_time_years
    },
    time.count,
    time.count,
)
