// Category selection for food forms and inventory filters.
package com.cvke.fridge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.core.Category
import com.cvke.fridge.ui.theme.foodTone

@Composable
internal fun CategoryField(category: Category, onSelect: (Category) -> Unit, modifier: Modifier = Modifier) {
    ChoiceField(
        stringResource(R.string.field_category), stringResource(category.label()), "field_category",
        modifier, category.icon(),
    ) { dismiss ->
        CategorySheet(
            selected = category,
            onDismiss = dismiss,
            onPick = {
                dismiss()
                if (it != null) onSelect(it)
            },
        )
    }
}

@Composable
internal fun CategorySheet(
    selected: Category?,
    onDismiss: () -> Unit,
    onPick: (Category?) -> Unit,
    filter: FilteredFoods? = null,
    dateSource: (@Composable () -> Unit)? = null,
) {
    val categories = filter?.categories?.map { it.category } ?: Category.entries
    val title = stringResource(if (filter == null) R.string.choose_category else R.string.filter_open)
    PickerSheet(title, "category", onDismiss) {
        if (dateSource != null) {
            dateSource()
            Text(stringResource(R.string.filter_category), style = MaterialTheme.typography.titleMedium)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val available = maxWidth / LocalDensity.current.fontScale
            val columns = when {
                available < 224.dp -> 1
                available < 326.dp -> 2
                else -> 3
            }
            PickerOptions {
                if (filter != null) {
                    CategoryOption(null, selected == null, filter.allCategoriesCount, true, Modifier.fillMaxWidth()) {
                        onPick(null)
                    }
                }
                categories.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { category ->
                            val count = filter?.categories?.firstOrNull { it.category == category }?.foodCount
                            CategoryOption(
                                category, category == selected, count, row.size == 1,
                                Modifier.weight(1f).fillMaxHeight(),
                            ) { onPick(category) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryOption(
    category: Category?,
    chosen: Boolean,
    count: Int?,
    wide: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val tone = category?.let { scheme.foodTone(it) }
    val label = stringResource(category?.label() ?: R.string.category_all)
    val description = count?.let { pluralStringResource(R.plurals.filter_count_description, it, label, it) }
    val tag = when {
        category == null -> "category_all"
        count == null -> "category_option_${category.key}"
        else -> "category_${category.key}"
    }
    val text = if (chosen) scheme.onPrimary else scheme.onSurface
    val glyph = if (chosen) scheme.onPrimary else tone?.strong ?: scheme.primary
    val icon = painterResource(category?.icon() ?: R.drawable.ic_categories)
    Box(
        modifier.heightIn(min = if (wide) 58.dp else 96.dp)
            .clip(MaterialTheme.shapes.large)
            .background(if (chosen) scheme.primary else scheme.surfaceContainerHighest)
            .selectable(chosen, role = Role.RadioButton, onClick = onClick)
            .semantics { if (description != null) contentDescription = description }
            .testTag(tag),
        contentAlignment = if (wide) Alignment.Center else Alignment.TopCenter,
    ) {
        if (wide) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(icon, null, Modifier.size(26.dp), tint = glyph)
                Text(label, Modifier.weight(1f), color = text, style = MaterialTheme.typography.titleSmall)
                if (count != null) Text(numberFormat()(count), color = text, style = MaterialTheme.typography.labelLarge)
                if (chosen) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(22.dp), tint = text)
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(top = 15.dp, bottom = 11.dp, start = 6.dp, end = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(icon, null, Modifier.size(30.dp), tint = glyph)
                Text(
                    label, color = text, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium,
                )
                if (count != null) Text(numberFormat()(count), color = text, style = MaterialTheme.typography.labelMedium)
            }
            if (chosen) {
                Icon(
                    painterResource(R.drawable.ic_check), null,
                    Modifier.align(Alignment.TopEnd).padding(7.dp).size(18.dp)
                        .background(scheme.onPrimary, CircleShape).padding(2.dp),
                    tint = scheme.primary,
                )
            }
        }
    }
}
