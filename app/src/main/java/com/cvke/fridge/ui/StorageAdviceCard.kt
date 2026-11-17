package com.cvke.fridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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

/**
 * The storage tips of a food, on the add form and on the screen of the food. The text from the package has a check
 * mark and the words "From the package": it is about this product. The advice of the table of foods has no check
 * mark, and the card says that it is about the food in general. The card names the source of each part.
 */
@Composable
fun StorageAdviceCard(advice: StorageAdvice, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Card(
        modifier.fillMaxWidth().testTag("storage_advice"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
    ) {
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

/** The storage text of the product, with the check mark. */
@Composable
private fun PackageText(text: String) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.testTag("storage_advice_package"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The words say what the check mark means, so screen readers do not need the icon.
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

/** The advice of the table of foods: the usual place, and one line for each storage kind. */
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

/** One storage kind: its name, the time that the food keeps there, the time after its package is opened, and the tip. */
@Composable
private fun KindLine(line: KindAdvice) {
    val name = stringResource(line.kind.label())
    val details = listOfNotNull(line.time?.let { keepTimeText(it) }, line.openedTime?.let { openedTimeText(it) }, line.tip).joinToString(" ")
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

/** "About 3 days." for a time that a food keeps. The time is an estimate, and the text says so. */
@Composable
private fun keepTimeText(time: KeepTime): String = pluralStringResource(
    when (time.unit) {
        KeepTime.Unit.DAYS -> R.plurals.keep_time_days
        KeepTime.Unit.WEEKS -> R.plurals.keep_time_weeks
        KeepTime.Unit.MONTHS -> R.plurals.keep_time_months
        KeepTime.Unit.YEARS -> R.plurals.keep_time_years
    },
    time.count,
    time.count,
)

/** "After opening: about 1 week." for the opened days of a food. The time is an estimate, and the text says so. */
@Composable
private fun openedTimeText(time: KeepTime): String = pluralStringResource(
    when (time.unit) {
        KeepTime.Unit.DAYS -> R.plurals.keep_time_opened_days
        KeepTime.Unit.WEEKS -> R.plurals.keep_time_opened_weeks
        KeepTime.Unit.MONTHS -> R.plurals.keep_time_opened_months
        KeepTime.Unit.YEARS -> R.plurals.keep_time_opened_years
    },
    time.count,
    time.count,
)
