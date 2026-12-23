// Let the person select how much food to use or discard.
package com.cvke.fridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.cvke.fridge.R
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.QuantityText
import com.cvke.fridge.inventory.TakeCheck
import com.cvke.fridge.inventory.TakeRequest
import com.cvke.fridge.inventory.TakeSource
import com.cvke.fridge.inventory.leavesUnopenedRest
import com.cvke.fridge.inventory.withoutDialog
import java.text.DecimalFormatSymbols

@Composable
internal fun rememberTakeHandler(ready: FridgeUiState.Ready?, onPerform: (InventoryAction) -> Unit): (TakeRequest) -> Unit {
    var taking by rememberSaveable(stateSaver = jsonSaver<TakeRequest?>()) { mutableStateOf(null) }
    if (ready != null) {
        taking?.let { request ->
            TakeDialog(
                request, ready.inventory, ready.foods,
                onPerform = { action ->
                    if (taking === request) {
                        taking = null
                        onPerform(action)
                    }
                },
                onDismiss = { if (taking === request) taking = null },
            )
        }
    }
    return { request ->
        val action = ready?.let { request.withoutDialog(it.inventory, it.foods) }
        if (action != null) onPerform(action) else taking = request
    }
}

@Composable
fun TakeDialog(
    request: TakeRequest,
    inventory: Inventory,
    foods: FoodTable,
    onPerform: (InventoryAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val source = remember(request, inventory, foods) { TakeSource.of(inventory, request, foods) }
    if (source == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val locale = LocalConfiguration.current.locales[0]
    var text by rememberSaveable(request) {
        mutableStateOf(QuantityText.format(source.firstQuantity, DecimalFormatSymbols.getInstance(locale).decimalSeparator))
    }
    var checked by rememberSaveable(request) { mutableStateOf(false) }
    val check = source.check(text)
    val used = request.outcome == Outcome.USED
    var openRest by rememberSaveable(request) { mutableStateOf(false) }
    val restOffer = remember(request, inventory, foods, check) {
        check is TakeCheck.Quantity && request.leavesUnopenedRest(inventory, foods, check.thousandths)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        modifier = Modifier.safeDrawingPadding().padding(horizontal = 16.dp).testTag("take_dialog"),
        text = {
            QuantityDialogStatusBar()
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(if (used) R.string.take_used_title else R.string.take_thrown_away_title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val label = if (source.hasDate && source.firstQuantity < source.available) R.string.take_earliest else R.string.take_available
                Text(stringResource(label, source.name, quantityText(source.available, source.unit)))
                PortionChoices(source.available, allowAll = true) { text = it }
                QuantityField(
                    value = text,
                    onChange = { text = it },
                    unit = source.unit?.let { stringResource(unitName(it)) },
                    errorText = when {
                        !checked -> null
                        check is TakeCheck.Problem -> stringResource(check.error.message())
                        check is TakeCheck.TooMuch -> stringResource(R.string.error_take_too_much, quantityText(source.available, source.unit))
                        else -> null
                    },
                )
                if (restOffer) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(openRest, role = Role.Checkbox, onValueChange = { openRest = it })
                            .testTag("take_open_rest"),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = openRest, onCheckedChange = null)
                        Text(stringResource(R.string.take_open_rest), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (check is TakeCheck.Quantity) {
                        onPerform(
                            InventoryAction.Take(request.productId, request.batchIds, check.thousandths, request.outcome, openRest && restOffer),
                        )
                        onDismiss()
                    } else {
                        checked = true
                    }
                },
                Modifier.testTag("take_confirm"),
            ) { Text(stringResource(if (used) R.string.take_use else R.string.action_thrown_away)) }
        },
        dismissButton = {
            TextButton(onDismiss, Modifier.testTag("take_cancel")) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
internal fun QuantityDialogStatusBar() {
    val view = LocalView.current
    LaunchedEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
    }
}

@Composable
internal fun PortionChoices(available: Long, allowAll: Boolean, enabled: Boolean = true, onChoose: (String) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val decimal = remember(locale) { DecimalFormatSymbols.getInstance(locale).decimalSeparator }
    val all = allowAll && available in 1..QuantityText.MAX_THOUSANDTHS
    val half = available % 2L == 0L && available / 2 in 1..QuantityText.MAX_THOUSANDTHS
    if (!all && !half) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (all) {
            OutlinedButton(
                { onChoose(QuantityText.format(available, decimal)) }, Modifier.heightIn(min = 48.dp).testTag("take_all"), enabled,
            ) { Text(stringResource(R.string.portion_all)) }
        }
        if (half) {
            OutlinedButton(
                { onChoose(QuantityText.format(available / 2, decimal)) },
                Modifier.heightIn(min = 48.dp).testTag(if (allowAll) "take_half" else "split_half"), enabled,
            ) { Text(stringResource(R.string.portion_half)) }
        }
    }
}
