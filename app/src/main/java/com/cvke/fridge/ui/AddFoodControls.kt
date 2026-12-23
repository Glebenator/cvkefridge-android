// Controls for scanning, quantity, dates and photos on the add form.
package com.cvke.fridge.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.ui.theme.CvkeFridgeTheme
import com.cvke.fridge.inventory.QuantityText
import com.cvke.fridge.inventory.TypedQuantity

@Composable
internal fun ScanCard(onScan: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val wallpaper = CvkeFridgeTheme.usesWallpaper
    Surface(
        onClick = onScan,
        modifier = Modifier.fillMaxWidth().testTag("name_scan"),
        shape = MaterialTheme.shapes.extraLarge,
        color = if (wallpaper) scheme.primary else scheme.primaryContainer,
        contentColor = if (wallpaper) scheme.onPrimary else scheme.onPrimaryContainer,
    ) {
        BoxWithConstraints {
            val showArt = maxWidth / LocalDensity.current.fontScale >= 280.dp
            val artSize = minOf(maxWidth * 0.19f, 78.dp)
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = 22.dp)) {
                    Text(
                        stringResource(R.string.action_scan_barcode),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(stringResource(R.string.scan_card_text), style = MaterialTheme.typography.bodyMedium)
                }
                Icon(painterResource(R.drawable.scan_frame), null, Modifier.size(if (showArt) artSize else 32.dp))
            }
        }
    }
}

@Composable
internal fun ChoiceLabel(label: String, value: String, @DrawableRes icon: Int?) {
    Row(
        Modifier.padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(26.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Icon(painterResource(R.drawable.ic_menu_down), null, Modifier.size(18.dp))
    }
}

@Composable
internal fun AmountField(
    value: String,
    onChange: (String) -> Unit,
    problem: TypedQuantity.Error?,
    separator: Char,
    focus: FocusRequester,
    modifier: Modifier = Modifier,
    unit: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val amount = (QuantityText.parse(value) as? TypedQuantity.Value)?.thousandths
    val message = problem?.let { stringResource(it.message()) }
    val label = stringResource(R.string.field_quantity)
    fun selected() = TextFieldValue(value, TextRange(0, value.length))
    var input by remember { mutableStateOf(TextFieldValue(value)) }
    val current = if (input.text == value) input else selected()
    SideEffect { if (input.text != value) input = current }
    Surface(modifier, shape = MaterialTheme.shapes.large, color = scheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { if (amount != null) onChange(QuantityText.format(amount - 1000, separator)) },
                    enabled = amount != null && amount > 1000,
                    modifier = Modifier.testTag("quantity_decrease"),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(),
                ) {
                    val decrease = stringResource(R.string.quantity_decrease)
                    Text(stringResource(R.string.minus_sign), Modifier.semantics { contentDescription = decrease },
                        style = MaterialTheme.typography.titleLarge)
                }
                BasicTextField(
                    value = current,
                    onValueChange = {
                        input = it
                        if (it.text != value) onChange(it.text)
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, color = scheme.onSurface,
                    ),
                    cursorBrush = SolidColor(scheme.primary),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).focusRequester(focus)
                        .onFocusChanged { if (it.isFocused) input = selected() }
                        .testTag("field_quantity")
                        .semantics {
                            contentDescription = label
                            if (message != null) error(message)
                        },
                    decorationBox = { input -> Box(contentAlignment = Alignment.Center) { input() } },
                )
                if (unit != null) Text(unit, style = MaterialTheme.typography.labelLarge)
                IconButton(
                    onClick = { if (amount != null) onChange(QuantityText.format(amount + 1000, separator)) },
                    enabled = amount != null && amount <= 98_999_999L,
                    modifier = Modifier.testTag("quantity_increase"),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(),
                ) {
                    Icon(painterResource(R.drawable.ic_add), stringResource(R.string.quantity_increase))
                }
            }
            if (message != null) Text(message, Modifier.testTag("error_quantity"), color = scheme.error)
        }
    }
}

@Composable
internal fun AddDate(
    value: String,
    supporting: String?,
    onPick: () -> Unit,
    onScan: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val choose = @Composable { modifier: Modifier ->
        Surface(
            onClick = onPick,
            modifier = modifier.testTag("field_expiry"),
            color = scheme.surfaceContainer,
            shape = MaterialTheme.shapes.large,
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(painterResource(R.drawable.ic_calendar), null, tint = scheme.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(stringResource(R.string.field_expiry_date), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
    if (onScan == null) {
        choose(Modifier.fillMaxWidth())
        return
    }
    val scan = @Composable {
        FilledTonalButton(onClick = onScan, Modifier.testTag("expiry_scan")) {
            Icon(painterResource(R.drawable.ic_camera), null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_scan_date))
        }
    }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = scheme.surfaceContainer) {
        BoxWithConstraints {
            if (maxWidth / LocalDensity.current.fontScale >= 340.dp) {
                Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    choose(Modifier.weight(1f))
                    scan()
                }
            } else {
                Column {
                    choose(Modifier.fillMaxWidth())
                    Box(Modifier.padding(start = 14.dp, bottom = 8.dp)) { scan() }
                }
            }
        }
    }
}

@Composable
internal fun PhotoAction(
    @DrawableRes icon: Int,
    @StringRes text: Int,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp).testTag(tag),
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainer,
        contentColor = scheme.onSurface,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null, Modifier.size(20.dp))
            Text(stringResource(text), style = MaterialTheme.typography.labelLarge)
        }
    }
}
