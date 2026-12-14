package com.cvke.fridge.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.NameError
import com.cvke.fridge.inventory.StorageAreaForm

/**
 * The storage areas: Fridge and Freezer, which are fixed, and the storage areas that the person created. Each one
 * shows its storage kind and its number of foods. The person can create a storage area, and edit or delete one that
 * is not fixed.
 *
 * The core does not delete a storage area with an active batch in it. The screen then says how many foods are there
 * and what to do. The person can undo a delete from the snackbar.
 */
@Composable
fun StorageAreasScreen(
    viewModel: FridgeViewModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ready = state as? FridgeUiState.Ready
    // The form of the dialog, or null when no dialog is open.
    var form by rememberSaveable(stateSaver = jsonSaver<StorageAreaForm?>()) { mutableStateOf(null) }
    // The storage area that the person cannot delete now, because it has food.
    var inUseId by rememberSaveable { mutableStateOf<String?>(null) }

    SubScreen(stringResource(R.string.storage_areas), onBack, snackbar, "storage_areas_screen") { padding ->
        if (ready == null) {
            NotReady(state, viewModel::load, padding)
            return@SubScreen
        }
        val areas = ready.inventory.storageAreas.associateBy { it.id }
        // The order and the numbers of foods are those of the tabs of My Fridge.
        val rows = ready.content.areas.mapNotNull { summary -> areas[summary.id]?.let { it to summary.foodCount } }

        form?.let { open ->
            StorageAreaDialog(
                form = open,
                stocked = ready.content.areas.any { it.id == open.id && it.foodCount > 0 },
                areas = ready.inventory.storageAreas,
                viewModel = viewModel,
                onChange = { form = it },
                onDismiss = { form = null },
            )
        }
        rows.firstOrNull { it.first.id == inUseId }?.let { (area, count) ->
            AlertDialog(
                onDismissRequest = { inUseId = null },
                modifier = Modifier.testTag("area_in_use"),
                title = { Text(stringResource(R.string.storage_area_in_use_title, area.name)) },
                text = { Text(pluralStringResource(R.plurals.storage_area_in_use, count, area.name, count)) },
                confirmButton = { TextButton(onClick = { inUseId = null }) { Text(stringResource(R.string.action_ok)) } },
            )
        }

        CenteredLazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
        ) {
            items(rows, key = { it.first.id }) { (area, count) ->
                AreaCard(
                    area = area,
                    foodCount = count,
                    onEdit = { form = StorageAreaForm.of(area) },
                    onDelete = {
                        // The core rejects this delete. The screen says why before the person tries.
                        if (count > 0) inUseId = area.id else viewModel.perform(InventoryAction.DeleteStorageArea(area.id))
                    },
                )
            }
            if (rows.none { !it.first.fixed }) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.storage_areas_none),
                        Modifier.padding(top = 8.dp).testTag("no_created_areas"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            item(key = "add") {
                FilledTonalButton(onClick = { form = StorageAreaForm.of(null) }, Modifier.padding(top = 8.dp).fillMaxWidth().testTag("add_area")) {
                    ButtonLabel(R.drawable.ic_add, stringResource(R.string.storage_area_add))
                }
            }
        }
    }
}

/**
 * One storage area: its name, its storage kind, and its number of foods. A fixed storage area says so and has no
 * actions. The others open the edit dialog with a tap, and their menu has "Edit" and "Delete".
 */
@Composable
private fun AreaCard(area: StorageArea, foodCount: Int, onEdit: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val separator = stringResource(R.string.meta_separator)
    val detail = listOfNotNull(
        stringResource(area.kind.label()),
        pluralStringResource(R.plurals.item_count, foodCount, foodCount),
        if (area.fixed) stringResource(R.string.storage_area_fixed) else null,
    ).joinToString(" $separator ")
    SurfaceCard(modifier.fillMaxWidth()) {
        // The list item is one item for screen readers. The tap and the tag of the card are on it.
        ListItem(
            modifier = (if (area.fixed) Modifier else Modifier.clickable(onClick = onEdit)).testTag("area_card_${area.id}"),
            leadingContent = {
                Icon(painterResource(area.kind.icon()), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
            },
            headlineContent = { Text(area.name) },
            supportingContent = { Text(detail) },
            trailingContent = if (area.fixed) null else {
                { AreaMenu(area, onEdit, onDelete) }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
private fun AreaMenu(area: StorageArea, onEdit: () -> Unit, onDelete: () -> Unit) {
    OverflowMenu("area_menu_${area.id}", stringResource(R.string.food_more_actions, area.name)) {
        MenuItem(stringResource(R.string.action_edit), "menu_edit_area", R.drawable.ic_edit, onClick = onEdit)
        HorizontalDivider()
        MenuItem(stringResource(R.string.action_delete), "menu_delete_area", onClick = onDelete)
    }
}

/**
 * The dialog that creates or edits a storage area: its name and its storage kind. The storage kind gives the expiry
 * estimate of the food in it. A write that fails leaves the dialog open, with a message.
 */
@Composable
private fun StorageAreaDialog(
    form: StorageAreaForm,
    stocked: Boolean,
    areas: List<StorageArea>,
    viewModel: FridgeViewModel,
    onChange: (StorageAreaForm) -> Unit,
    onDismiss: () -> Unit,
) {
    val (token, saving, failed) = rememberFormSubmission(viewModel, onDismiss)
    val all = stringResource(R.string.area_all)
    val nameError = form.nameError(areas, all)?.takeIf { form.checked }?.let {
        stringResource(
            when (it) {
                NameError.EMPTY -> R.string.error_name_empty
                NameError.TOO_LONG -> R.string.error_area_name_too_long
                NameError.IN_USE -> R.string.error_area_name_in_use
            },
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("area_dialog"),
        title = { Text(stringResource(if (form.id == null) R.string.storage_area_add else R.string.storage_area_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NameField(form.name, { onChange(form.copy(name = it)) }, nameError, area = true)
                Text(
                    stringResource(R.string.field_storage_kind),
                    Modifier.padding(top = 8.dp).semantics { heading() },
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                )
                if (stocked) {
                    Text(stringResource(R.string.storage_kind_locked, stringResource(form.kind.label())), style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(stringResource(R.string.storage_kind_help), style = MaterialTheme.typography.bodyMedium)
                    PickerOptions {
                        StorageKind.entries.forEach { kind ->
                            PickerRow(stringResource(kind.label()), kind.icon(), form.kind == kind, "kind_${kind.key}") {
                                onChange(form.copy(kind = kind))
                            }
                        }
                    }
                }
                if (failed != null) SaveFailedNote(failed.reason)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val action = form.action(areas, all)
                    when {
                        saving -> {}
                        action == null -> onChange(form.copy(checked = true))
                        else -> viewModel.perform(action, token)
                    }
                },
                Modifier.testTag("area_save"),
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
