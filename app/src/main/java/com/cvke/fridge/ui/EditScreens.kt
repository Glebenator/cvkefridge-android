package com.cvke.fridge.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

/**
 * The form that edits a product: its name, its category, its unit, and its note. The unit is the unit of all batches of the
 * product. A write that fails leaves the form as it is, with a message.
 */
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
    val product = ready?.inventory?.products?.firstOrNull { it.id == screen.productId }
    if (ready == null || product == null) {
        if (ready != null) LaunchedEffect(Unit) { onClose() }
        SubScreen(title, onClose, snackbar, "edit_food_screen", close = true) { NotReady(state, viewModel::load, it) }
        return
    }
    val products = ready.inventory.products
    val submission = rememberFormSubmission(viewModel, onClose)
    var form by rememberSaveable(stateSaver = jsonSaver<ProductForm>()) { mutableStateOf(ProductForm.of(product)) }
    val nameError = form.nameError(product, products)?.takeIf { form.checked }?.let { stringResource(it.foodMessage()) }
    EditFormScreen(
        title, "edit_food_screen", snackbar, submission, onClose,
        onSave = {
            val action = form.action(product, products, ready.foods)
            if (action == null) form = form.copy(checked = true) else viewModel.perform(action, submission.token)
        },
    ) {
        NameField(form.name, { form = form.withName(it, product, ready.foods) }, nameError)
        CategoryField(form.category, onSelect = { form = form.copy(category = it, categoryChosen = true) })
        if (ready.inventory.batches.any { it.productId == product.id }) {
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
}

/**
 * The form that edits a batch: its quantity, its storage area, its date added, its expiry date, and its opened date.
 * An estimated date follows a change of the storage area or of the date added. A printed date stays, and it has its
 * date type below it. "Scan date" opens the date scanner, and the date that the person accepts there becomes the
 * printed date, with the date type that its label words give. The opened date is the last field: the person corrects
 * it here, or removes it with "Not opened".
 */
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
    val title = stringResource(R.string.edit_batch)
    val ready = state as? FridgeUiState.Ready
    val batch = ready?.inventory?.batches?.firstOrNull { it.id == screen.batchId }
    val product = ready?.inventory?.products?.firstOrNull { it.id == batch?.productId }
    if (ready == null || batch == null || product == null) {
        if (ready != null) LaunchedEffect(Unit) { onClose() }
        SubScreen(title, onClose, snackbar, "edit_batch_screen", close = true) { NotReady(state, viewModel::load, it) }
        return
    }
    val areas = ready.inventory.storageAreas
    val locale = LocalConfiguration.current.locales[0]
    val submission = rememberFormSubmission(viewModel, onClose)
    var form by rememberSaveable(stateSaver = jsonSaver<BatchForm>()) {
        mutableStateOf(BatchForm.of(batch, DecimalFormatSymbols.getInstance(locale).decimalSeparator))
    }
    ScannedDateEffect(viewModel, submission.token) { form = form.withScannedDate(it) }
    val pickDateAdded = rememberDatePick(form.dateAdded, ready.today) { form = form.copy(dateAdded = it) }
    val area = areas.firstOrNull { it.id == form.storageAreaId }
    val suggested = form.suggested(batch, product, areas, ready.foods)
    val food = product.foodId?.let(ready.foods::food)
    val tableEstimate = if (food == null || area == null) null else ready.foods.estimate(food.id, area.kind, form.dateAdded)
    EditFormScreen(
        title, "edit_batch_screen", snackbar, submission, onClose,
        onSave = {
            val action = form.action(batch, product, areas, ready.foods, ready.today)
            if (action == null) form = form.copy(checked = true) else viewModel.perform(action, submission.token)
        },
    ) {
        Text(product.name, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge)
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
        ExpiryField(
            input = form.expiry,
            expiry = ExpiryChoice.expiry(form.expiry, suggested, form.dateType),
            suggested = suggested,
            // The hint is true only for a date that comes from the table of foods for these values.
            estimateHint = if (suggested != null && suggested == tableEstimate) estimateHint(food, area?.kind) else null,
            onChange = { form = form.withExpiry(it) },
            onScanDate = { onScanDate(submission.token) },
            dateType = form.dateType,
            onDateTypeChange = { form = form.copy(dateType = it) },
        )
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
}

/**
 * Below the storage area of the edit form, when the form moves the batch to a freezer or out of a freezer (ADR 0016 in
 * the cvkefridge repository): what the move does to the date of the batch. When the freeze check does not permit the
 * move to a freezer, the text is the reason, as a problem of the form, and "Save" does not save.
 */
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

/**
 * The frozen date and the thawed date of the batch in the edit form. The person cannot enter them: "Move to freezer",
 * "Move to fridge", and a new storage area in this form set them. The button removes the two dates. The batch then has
 * its expiry date again. It is for a move that was a mistake.
 */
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
