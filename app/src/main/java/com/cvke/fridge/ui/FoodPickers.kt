// Storage area and unit selection on food forms.
package com.cvke.fridge.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.ui.theme.CvkeFridgeTheme
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.StorageKind

@DrawableRes
internal fun StorageKind.icon(): Int = when (this) {
    StorageKind.FRIDGE -> R.drawable.ic_fridge_outline
    StorageKind.FREEZER -> R.drawable.ic_snow
    StorageKind.PANTRY -> R.drawable.ic_pantry
}

@Composable
internal fun StorageAreaField(
    areas: List<AreaSummary>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onManageAreas: () -> Unit,
    modifier: Modifier = Modifier,
    error: Boolean = false,
) {
    val selected = areas.firstOrNull { it.id == selectedId }
    ChoiceField(
        label = stringResource(R.string.filter_storage_area),
        value = selected?.name.orEmpty(),
        tag = "field_storage_area",
        modifier = modifier,
        icon = selected?.kind?.icon() ?: R.drawable.ic_fridge_outline,
        problem = if (error) stringResource(R.string.error_storage_area) else null,
    ) { dismiss ->
        PickerSheet(stringResource(R.string.choose_storage), "area", dismiss) {
            PickerOptions {
                areas.forEach { area ->
                    val kind = stringResource(area.kind.label())
                    val count = pluralStringResource(R.plurals.item_count, area.foodCount, area.foodCount)
                    PickerRow(
                        label = area.name,
                        icon = area.kind.icon(),
                        chosen = area.id == selectedId,
                        tag = "area_option_${area.id}",
                        subtitle = if (area.name.equals(kind, ignoreCase = true)) count
                            else stringResource(R.string.area_kind_count, kind, count),
                    ) {
                        dismiss()
                        onSelect(area.id)
                    }
                }
            }
            TextButton(
                onClick = {
                    dismiss()
                    onManageAreas()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("area_manage"),
            ) {
                Icon(painterResource(R.drawable.ic_settings), null, Modifier.size(20.dp))
                Text(stringResource(R.string.storage_areas_manage), Modifier.padding(start = 10.dp))
            }
        }
    }
}

private val countUnits = listOf(MeasureUnit.PCS, MeasureUnit.PACK, MeasureUnit.BOTTLE, MeasureUnit.SLICE)
private val weightUnits = listOf(MeasureUnit.G, MeasureUnit.KG)
private val volumeUnits = listOf(MeasureUnit.ML, MeasureUnit.L, MeasureUnit.CUP)

@Composable
internal fun UnitField(unit: MeasureUnit?, onSelect: (MeasureUnit?) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val wallpaper = CvkeFridgeTheme.usesWallpaper
    ChoiceField(
        label = stringResource(R.string.field_unit),
        value = stringResource(unitName(unit)),
        tag = "field_unit",
        modifier = modifier,
        background = if (wallpaper) scheme.tertiaryContainer else scheme.surfaceContainer,
        foreground = if (wallpaper) scheme.onTertiaryContainer else scheme.onSurface,
    ) { dismiss ->
        PickerSheet(stringResource(R.string.choose_unit), "unit", dismiss) {
            val pick: (MeasureUnit?) -> Unit = {
                dismiss()
                onSelect(it)
            }
            PickerOptions {
                UnitGroup(R.string.units_count, countUnits, unit, pick)
                UnitGroup(R.string.units_weight, weightUnits, unit, pick)
                UnitGroup(R.string.units_volume, volumeUnits, unit, pick)
                PickerRow(
                    stringResource(R.string.unit_name_none), R.drawable.ic_no_unit,
                    unit == null, "unit_option_none",
                ) { pick(null) }
            }
        }
    }
}

@Composable
private fun UnitGroup(
    @StringRes title: Int,
    options: List<MeasureUnit>,
    selected: MeasureUnit?,
    onPick: (MeasureUnit) -> Unit,
) {
    Text(
        stringResource(title), Modifier.padding(start = 5.dp, top = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth / LocalDensity.current.fontScale
        val columns = when {
            width < 188.dp -> 1
            width < 300.dp -> 2
            width < 352.dp && options.size == 4 -> 2
            else -> options.size
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.chunked(columns).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { unit ->
                        UnitOption(unit, unit == selected, Modifier.weight(1f).fillMaxHeight()) { onPick(unit) }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnitOption(unit: MeasureUnit, chosen: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ink = when {
        chosen -> scheme.onPrimary
        CvkeFridgeTheme.usesWallpaper -> scheme.primary
        else -> scheme.secondary
    }
    val label = when (unit) {
        MeasureUnit.PCS -> R.string.unit_pieces_label
        MeasureUnit.G -> R.string.unit_grams_label
        MeasureUnit.KG -> R.string.unit_kilograms_label
        MeasureUnit.ML -> R.string.unit_millilitres_label
        MeasureUnit.L -> R.string.unit_litres_label
        MeasureUnit.PACK -> R.string.unit_pack_label
        MeasureUnit.BOTTLE -> R.string.unit_bottle_label
        MeasureUnit.SLICE -> R.string.unit_slice_label
        MeasureUnit.CUP -> R.string.unit_cup_label
    }
    val icon = when (unit) {
        MeasureUnit.PCS -> R.drawable.ic_pieces
        MeasureUnit.PACK -> R.drawable.ic_pack
        MeasureUnit.BOTTLE -> R.drawable.ic_bottle_soda
        MeasureUnit.SLICE -> R.drawable.ic_bread_slice
        MeasureUnit.CUP -> R.drawable.ic_cup
        else -> null
    }
    Box(
        modifier.heightIn(min = 82.dp).clip(MaterialTheme.shapes.large)
            .background(if (chosen) scheme.primary else scheme.surfaceContainerHighest)
            .selectable(chosen, role = Role.RadioButton, onClick = onPick).testTag("unit_option_${unit.key}"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(painterResource(icon), null, Modifier.size(26.dp), tint = ink)
            } else {
                Text(
                    stringResource(unitName(unit)),
                    color = ink, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                )
            }
            Text(
                stringResource(label), color = if (chosen) ink else scheme.onSurface,
                style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
            )
        }
        if (chosen) {
            Icon(
                painterResource(R.drawable.ic_check), null,
                Modifier.align(Alignment.TopEnd).padding(5.dp).size(17.dp), tint = ink,
            )
        }
    }
}
