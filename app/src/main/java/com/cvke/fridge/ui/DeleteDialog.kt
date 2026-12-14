// Review deletions that remove history or an entire product from its detail screen.
package com.cvke.fridge.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.cvke.fridge.R
import com.cvke.fridge.inventory.InventoryAction
import kotlinx.serialization.Serializable

@Serializable
private data class Deletion(val productId: String, val batchIds: List<String>?) {
    fun action() = if (batchIds == null) InventoryAction.DeleteProduct(productId) else InventoryAction.DeleteBatches(productId, batchIds)
}

@Composable
internal fun rememberDeleteHandler(ready: FridgeUiState.Ready?, perform: (InventoryAction) -> Unit): (String, List<String>?) -> Unit {
    var pending by rememberSaveable(stateSaver = jsonSaver<Deletion?>()) { mutableStateOf(null) }
    val inventory = ready?.inventory
    val request = pending
    val product = request?.let { inventory?.product(it.productId) }
    if (request != null && product != null && inventory != null) {
        val ids = request.batchIds
        val history = inventory.history.count { it.productId == product.id && (ids == null || it.batchId in ids) }
        val stock = inventory.activeBatches.filter { it.productId == product.id && (ids == null || it.id in ids) }
        val dates = inventory.goodUntilDates(ready.foods)
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.delete_title, product.name)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (ids == null) Text(stringResource(R.string.delete_all_areas))
                    stock.forEach { batch ->
                        val area = inventory.storageAreas.first { it.id == batch.storageAreaId }
                        val date = dates.of(batch)?.let { dateText(it.date) } ?: stringResource(R.string.no_expiry)
                        Text(listOf(quantityText(batch.quantity, product.unit), area.name, date).joinToString(" " + stringResource(R.string.meta_separator) + " "))
                    }
                    if (history > 0) Text(pluralStringResource(R.plurals.delete_history, history, history))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pending = null
                        perform(request.action())
                    },
                    modifier = Modifier.testTag("delete_confirm"),
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton({ pending = null }, Modifier.testTag("delete_cancel")) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    return { productId, ids ->
        val deletion = Deletion(productId, ids)
        if (ids == null || inventory?.history?.any { it.batchId in ids } == true) pending = deletion else perform(deletion.action())
    }
}
