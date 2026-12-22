// Edit one purchase without changing the other lines of a receipt.
package com.cvke.fridge.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.inventory.AddFoodForm
import com.cvke.fridge.inventory.ExpiryChoice
import com.cvke.fridge.inventory.Names
import com.cvke.fridge.inventory.Suggestion
import com.cvke.fridge.scan.ReceiptParser
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun ReceiptItemEditor(
    viewModel: FridgeViewModel,
    ready: FridgeUiState.Ready,
    initial: AddFoodForm?,
    openAreaId: String?,
    snackbar: SnackbarHostState,
    onManageAreas: () -> Unit,
    onScanDate: (String) -> Unit,
    onClose: () -> Unit,
    onApply: (AddFoodForm, String?) -> Unit,
) {
    val stock = checkNotNull(ready.stock)
    val products = stock.products
    val areas = ready.inventory.storageAreas
    val foods = ready.foods
    val token = rememberSaveable { UUID.randomUUID().toString() }
    var form by rememberSaveable(stateSaver = jsonSaver<AddFoodForm>()) {
        val area = AddFoodForm.startArea(ready.lastAreaId, openAreaId, areas)
        mutableStateOf(initial ?: AddFoodForm(storageAreaId = area, areaKept = area == openAreaId))
    }
    ScannedDateEffect(viewModel, token) { form = form.withScannedDate(it) }
    val pending = form.pendingName
    LaunchedEffect(form.name, pending, stock) {
        if (pending == null) return@LaunchedEffect
        delay(NAME_DELAY_MS)
        val saved = products.named(pending.text)
        if (saved != null && !products.ambiguous(pending.text)) {
            val previous = stock.batches.values(saved.id, forScan = true)
            val selected = form.selecting(Suggestion.OfProduct(saved), foods, areas).copy(note = "")
            form = if (!selected.areaKept && previous.storageAreaId != null) selected.withArea(previous.storageAreaId) else selected
        } else {
            val snapshot = form
            val match = withContext(Dispatchers.Default) { snapshot.resolve(pending, foods) { ensureActive() } }
            if (form.pendingName === pending) form = form.withMatch(match, foods, areas)
        }
    }

    val nameFocus = remember { FocusRequester() }
    val amountFocus = remember { FocusRequester() }
    val area = areas.firstOrNull { it.id == form.storageAreaId }
    val suggested = form.estimate(areas, foods, ready.today)
    val existing = if (pending == null) form.product(products) else null
    val separate = if (pending == null) form.separateName(products, foods, existing) else null
    val nameProblem = when {
        products.ambiguous(form.name) -> R.string.receipt_duplicate
        form.selectedProductId != null && existing == null -> R.string.notice_stock_changed
        !form.checked -> null
        form.nameError() != null -> checkNotNull(form.nameError()).foodMessage()
        !ReceiptParser.canSaveName(Names.clean(form.name)) -> R.string.receipt_clean_name
        else -> null
    }
    fun applyItem() {
        if (form.pendingName != null) return
        when {
            form.nameError() != null || products.ambiguous(form.name) || !ReceiptParser.canSaveName(Names.clean(form.name)) ->
                nameFocus.requestFocus()
            form.quantityError() != null -> amountFocus.requestFocus()
            form.action(products, areas, foods, ready.today) != null -> return onApply(form.copy(checked = false), separate)
        }
        form = form.copy(checked = true)
    }

    val title = if (initial == null) R.string.receipt_add else R.string.receipt_edit
    SubScreen(stringResource(title), onClose, snackbar, "receipt_item", bottomBar = {
        FormButtons {
            Button(
                onClick = ::applyItem, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("receipt_apply"),
                enabled = pending == null,
            ) { Text(stringResource(R.string.receipt_apply)) }
        }
    }) { padding ->
        FormColumn(padding) {
            NameField(
                value = form.name,
                onValueChange = { form = form.editingName(it) },
                nameError = nameProblem?.let { stringResource(it) },
                modifier = Modifier.focusRequester(nameFocus),
                imeAction = ImeAction.Next,
                supportingContent = when {
                    separate != null -> ({ Text(stringResource(R.string.add_food_separate, separate)) })
                    existing != null -> ({ Text(stringResource(R.string.add_food_existing)) })
                    else -> null
                },
            )
            val choices = remember(form.choices, foods) { form.choices.mapNotNull(foods::food) }
            if (choices.isNotEmpty()) {
                FoodForms(choices, form.foodId, pending == null, Modifier) {
                    form = form.withChoice(it, foods, areas).copy(selectedProductId = null)
                }
            }
            if (existing == null) {
                CategoryField(
                    form.category,
                    onSelect = { form = form.copy(category = it, categoryChosen = true, selectedProductId = null) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            StorageAreaField(
                areas = ready.content.areas, selectedId = form.storageAreaId, onSelect = { form = form.withArea(it) },
                onManageAreas = onManageAreas, error = form.checked && area == null, modifier = Modifier.fillMaxWidth(),
            )
            ResponsivePair(
                first = { modifier ->
                    QuantityField(
                        value = form.quantity,
                        onChange = { form = form.copy(quantity = it, quantityEdited = true, selectedProductId = null) },
                        errorText = form.quantityError()?.takeIf { form.checked }?.let { stringResource(it.message()) },
                        modifier = modifier.focusRequester(amountFocus),
                    )
                },
                second = { modifier ->
                    UnitField(
                        form.unit,
                        onSelect = { form = form.copy(unit = it, unitSpecified = true, selectedProductId = null) },
                        modifier = modifier,
                    )
                },
            )
            ExpiryField(
                input = form.expiry,
                expiry = ExpiryChoice.expiry(form.expiry, suggested, form.dateType),
                suggested = suggested,
                estimateHint = estimateHint(form.food(foods), area?.kind),
                onChange = { form = form.withExpiry(it) },
                onScanDate = { onScanDate(token) },
                dateType = form.dateType,
                onDateTypeChange = { form = form.copy(dateType = it) },
                addingFood = true,
                awaitingName = form.name.isBlank(),
            )
        }
    }
}
