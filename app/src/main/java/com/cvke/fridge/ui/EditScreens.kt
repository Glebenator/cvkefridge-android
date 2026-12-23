// Edit a saved product or batch and check the values before saving.
package com.cvke.fridge.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.NoFreezeReason
import com.cvke.fridge.inventory.BatchForm
import com.cvke.fridge.inventory.ExpiryChoice
import com.cvke.fridge.inventory.FreezerMove
import com.cvke.fridge.inventory.ProductForm
import java.text.DecimalFormatSymbols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
fun EditProductScreen(
    viewModel: FridgeViewModel,
    screen: Screen.EditProduct,
    snackbar: SnackbarHostState,
    onClose: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val title = stringResource(R.string.edit_food)
    val ready = state as? FridgeUiState.Ready
    val product = ready?.inventory?.product(screen.productId)
    if (ready == null || product == null) {
        if (ready != null) LaunchedEffect(Unit) { onClose() }
        SubScreen(title, onClose, snackbar, "edit_food_screen", close = true) { NotReady(state, viewModel::load, it) }
        return
    }
    val stock = ready.stock
    val products = stock?.products
    val submission = rememberFormSubmission(viewModel, onClose)
    val current = remember(product) { ProductForm.of(product) }
    val original = rememberSaveable(saver = jsonSaver<ProductForm>()) { current }
    val changed = current != original
    var form by rememberSaveable(stateSaver = jsonSaver<ProductForm>()) { mutableStateOf(original) }
    var revision by remember { mutableLongStateOf(0) }
    var queuedSave by rememberSaveable { mutableStateOf(false) }
    var result by remember(product, stock) { mutableStateOf<ProductForm.Match?>(null) }

    fun submit(match: ProductForm.Match) {
        val action = form.action(product, match)
        if (action == null) form = form.copy(checked = true) else viewModel.perform(action, submission.token)
    }

    val edit = revision
    LaunchedEffect(edit, product, stock, queuedSave) {
        if (products == null || changed) return@LaunchedEffect
        val snapshot = form
        val match = result ?: run {
            if (!queuedSave && snapshot.name != product.name) delay(NAME_DELAY_MS)
            withContext(Dispatchers.Default) { snapshot.resolve(product, products, ready.foods) { ensureActive() } }
        }
        if (edit != revision || match.name != form.name || (viewModel.state.value as? FridgeUiState.Ready)?.stock !== stock) return@LaunchedEffect
        form = form.withMatch(match)
        result = match
        if (queuedSave) {
            queuedSave = false
            submit(match)
        }
    }
    val nameError = result?.error?.takeIf { form.checked }?.let { stringResource(it.foodMessage()) }
    EditFormScreen(
        title, "edit_food_screen", snackbar, submission.copy(saving = submission.saving || queuedSave || changed), onClose,
        onSave = {
            val match = result
            if (match == null || match.name != form.name || (viewModel.state.value as? FridgeUiState.Ready)?.stock !== stock) {
                queuedSave = true
            } else {
                submit(match)
            }
        },
    ) {
        NameField(form.name, { text ->
            if (text != form.name) {
                revision++
                queuedSave = false
                result = null
                form = form.copy(name = text)
            }
        }, nameError)
        CategoryField(form.category, onSelect = { form = form.copy(category = it, categoryChosen = true) })
        if (stock?.batches?.hasBatches(product.id) != false) {
            Text(
                stringResource(R.string.edit_food_unit_note, stringResource(unitName(product.unit))),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            UnitField(form.unit, onSelect = { form = form.copy(unit = it) })
        }
        NoteField(form.note, onChange = { form = form.copy(note = it) })
    }
    if (changed && !submission.saving) EditChangedDialog(onClose)
}

@Composable
fun EditBatchScreen(
    viewModel: FridgeViewModel,
    screen: Screen.EditBatch,
    snackbar: SnackbarHostState,
    onManageAreas: () -> Unit,
    onScanDate: (token: String) -> Unit,
    onClose: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val title = stringResource(if (screen.addDate) R.string.action_add_date else R.string.edit_batch)
    val ready = state as? FridgeUiState.Ready
    val batch = ready?.inventory?.batch(screen.batchId)
    val product = batch?.let { ready.inventory.product(it.productId) }
    if (ready == null || batch == null || product == null) {
        if (ready != null) LaunchedEffect(Unit) { onClose() }
        SubScreen(title, onClose, snackbar, "edit_batch_screen", close = true) { NotReady(state, viewModel::load, it) }
        return
    }
    val areas = ready.inventory.storageAreas
    val locale = LocalConfiguration.current.locales[0]
    val submission = rememberFormSubmission(viewModel, onClose)
    val saved = remember(batch) { BatchForm.of(batch, '.') }
    val original = rememberSaveable(saver = jsonSaver<BatchForm>()) { saved }
    val originalExpiry = rememberSaveable { batch.expiry?.date?.text.orEmpty() }
    val changed = saved != original || batch.expiry?.date?.text.orEmpty() != originalExpiry
    var form by rememberSaveable(stateSaver = jsonSaver<BatchForm>()) {
        mutableStateOf(BatchForm.of(batch, DecimalFormatSymbols.getInstance(locale).decimalSeparator))
    }
    ScannedDateEffect(viewModel, submission.token) { form = form.withScannedDate(it) }
    val pickDateAdded = rememberDatePick(form.dateAdded, ready.today) { form = form.copy(dateAdded = it) }
    val area = areas.firstOrNull { it.id == form.storageAreaId }
    val suggested = form.suggested(batch, product, areas, ready.foods)
    val food = product.foodId?.let(ready.foods::food)
    val tableEstimate = if (food == null || area == null) null else ready.foods.estimate(food.id, area.kind, form.dateAdded)
    @Composable
    fun DateField() {
        ExpiryField(
            input = form.expiry,
            expiry = ExpiryChoice.expiry(form.expiry, suggested, form.dateType),
            suggested = suggested,
            estimateHint = if (suggested != null && suggested == tableEstimate) estimateHint(food, area?.kind) else null,
            onChange = { form = form.withExpiry(it) },
            onScanDate = { onScanDate(submission.token) },
            dateType = form.dateType,
            openCalendar = screen.addDate,
            onDateTypeChange = { form = form.copy(dateType = it) },
        )
    }
    EditFormScreen(
        title, "edit_batch_screen", snackbar, submission.copy(saving = submission.saving || ready.stock == null || changed), onClose,
        onSave = save@{
            val current = viewModel.state.value as? FridgeUiState.Ready ?: return@save
            if (current.stock == null || current.stock !== ready.stock) return@save
            val action = form.action(batch, product, areas, current.foods, current.today)
            if (action == null) form = form.copy(checked = true) else viewModel.perform(action, submission.token)
        },
    ) {
        val name = if (screen.addDate) {
            val separator = stringResource(R.string.meta_separator)
            listOf(product.name, quantityText(batch.quantity, product.unit)).joinToString(" $separator ")
        } else product.name
        Text(name, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge)
        if (screen.addDate) DateField()
        QuantityField(
            value = form.quantity,
            onChange = { form = form.copy(quantity = it) },
            errorText = form.quantityError()?.takeIf { form.checked }?.let { stringResource(it.message()) },
            unit = product.unit?.let { stringResource(unitName(it)) },
        )
        StorageAreaField(
            areas = ready.content.areas,
            selectedId = form.storageAreaId,
            onSelect = { form = form.copy(storageAreaId = it) },
            onManageAreas = onManageAreas,
            error = form.checked && area == null,
        )
        FreezerMoveNote(
            move = form.freezerMove(batch, areas),
            problem = form.freezeProblem(batch, product, areas, ready.foods, ready.today),
        )
        PickerField(
            label = stringResource(R.string.field_date_added),
            value = dateText(form.dateAdded),
            onClick = pickDateAdded,
            tag = "field_date_added",
            icon = R.drawable.ic_calendar,
        )
        if (!screen.addDate) DateField()
        OpenedDateField(
            openedDate = form.openedDate,
            estimateHint = estimateHint(food, area?.kind, opened = true),
            today = ready.today,
            onChange = { form = form.copy(openedDate = it) },
        )
        FrozenDatesNote(
            frozenDate = form.frozenDate,
            thawedDate = form.thawedDate,
            onRemove = { form = form.copy(frozenDate = null, thawedDate = null) },
        )
    }
    if (changed && !submission.saving) EditChangedDialog(onClose)
}

@Composable
internal fun EditChangedDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.testTag("edit_changed"),
        text = { Text(stringResource(R.string.edit_source_changed)) },
        confirmButton = {
            TextButton(onClose, Modifier.testTag("edit_close")) { Text(stringResource(R.string.action_close)) }
        },
    )
}

@Composable
private fun FreezerMoveNote(move: FreezerMove?, problem: NoFreezeReason?) {
    if (move == null) return
    val scheme = MaterialTheme.colorScheme
    Text(
        stringResource(
            when {
                problem != null -> problem.message()
                move == FreezerMove.INTO -> R.string.edit_freeze_into
                else -> R.string.edit_freeze_out
            },
        ),
        Modifier
            .padding(horizontal = 16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag(if (problem != null) "error_freeze" else "freezer_move_note"),
        color = if (problem != null) scheme.error else scheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun FrozenDatesNote(frozenDate: CalendarDate?, thawedDate: CalendarDate?, onRemove: () -> Unit) {
    if (frozenDate == null && thawedDate == null) return
    Column(Modifier.testTag("frozen_dates")) {
        Text(
            if (thawedDate != null) {
                stringResource(R.string.edit_thawed_note, dateText(thawedDate))
            } else {
                stringResource(R.string.edit_frozen_note, dateText(checkNotNull(frozenDate)))
            },
            Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onClick = onRemove, Modifier.testTag("frozen_dates_remove")) {
            Text(stringResource(if (thawedDate != null) R.string.edit_thawed_remove else R.string.edit_frozen_remove))
        }
    }
}
