// Show the stock that an exact name can add to before suggesting a different type.
package com.cvke.fridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.core.Product
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class OfferStock(val quantity: Long, val area: String?)

@Composable
internal fun SavedFoodOffer(
    product: Product,
    content: InventoryContent,
    enabled: Boolean,
    active: Boolean,
    description: String?,
    switch: String?,
    onSelect: () -> Unit,
) {
    var stock by remember(content, product.id, active) { mutableStateOf<OfferStock?>(null) }
    LaunchedEffect(content, product.id, active) {
        if (active) stock = withContext(Dispatchers.Default) {
            var total = 0L
            var area: String? = null
            for (row in content.foods) {
                if (row.productId != product.id) continue
                area = if (total == 0L) row.areaName else null
                total += row.quantity
            }
            if (total == 0L) null else OfferStock(total, area)
        }
    }
    val saved = stock
    val detail = when {
        !active -> stringResource(R.string.suggestion_had_before)
        saved == null -> stringResource(R.string.suggestion_in_inventory)
        saved.area == null -> stringResource(R.string.food_stock_total, quantityText(saved.quantity, product.unit))
        else -> stringResource(R.string.food_amount_area, quantityText(saved.quantity, product.unit), saved.area)
    }
    Surface(
        onClick = onSelect, enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag("add_to_${product.id}"),
        color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large,
    ) {
        Row(
            Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(R.drawable.ic_add), null, Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.food_add_to, product.name), style = MaterialTheme.typography.titleMedium)
                if (description != null) Text(description, style = MaterialTheme.typography.bodyMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium)
                if (switch != null) Text(stringResource(R.string.food_switch_amount, switch), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
