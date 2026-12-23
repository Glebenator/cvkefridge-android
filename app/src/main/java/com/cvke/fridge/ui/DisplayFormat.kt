// Format quantities and inventory details for display.
package com.cvke.fridge.ui

import androidx.annotation.DrawableRes
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.cvke.fridge.R
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.GoodUntil
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.NoFreezeReason
import com.cvke.fridge.core.NoOfferReason
import com.cvke.fridge.core.Outcome
import com.cvke.fridge.core.RejectionReason
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.NameError
import com.cvke.fridge.inventory.TypedQuantity
import com.cvke.fridge.ui.theme.CvkeFridgeTheme
import java.math.BigDecimal
import java.text.NumberFormat

@Composable
fun numberFormat(): (Int) -> String {
    val locale = LocalConfiguration.current.locales[0]
    val format = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    return remember(format) { { format.format(it) } }
}

@Composable
fun quantityText(quantity: Long, unit: MeasureUnit?): String {
    val locale = LocalConfiguration.current.locales[0]
    val format = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3 } }
    val number = remember(quantity, format) { format.format(BigDecimal.valueOf(quantity, 3)) }
    val count = if (quantity == 1000L) 1 else 2
    return when (unit) {
        null -> number
        MeasureUnit.PCS -> stringResource(R.string.unit_pcs, number)
        MeasureUnit.G -> stringResource(R.string.unit_g, number)
        MeasureUnit.KG -> stringResource(R.string.unit_kg, number)
        MeasureUnit.ML -> stringResource(R.string.unit_ml, number)
        MeasureUnit.L -> stringResource(R.string.unit_l, number)
        MeasureUnit.PACK -> pluralStringResource(R.plurals.unit_pack, count, number)
        MeasureUnit.BOTTLE -> pluralStringResource(R.plurals.unit_bottle, count, number)
        MeasureUnit.SLICE -> pluralStringResource(R.plurals.unit_slice, count, number)
        MeasureUnit.CUP -> pluralStringResource(R.plurals.unit_cup, count, number)
    }
}

internal data class ExpiryDuration(@param:PluralsRes val label: Int, val count: Int)

internal fun expiryDuration(days: Int, estimated: Boolean): ExpiryDuration {
    if (!estimated || days < 60) return ExpiryDuration(R.plurals.expires_in_days, days)
    val months = (days * 12L + 182) / 365
    return if (months < 24) ExpiryDuration(R.plurals.expiry_about_months, months.toInt())
    else ExpiryDuration(R.plurals.expiry_about_years, ((days.toLong() + 182) / 365).toInt())
}

@Composable
fun expiryText(daysLeft: Int?, goodUntil: GoodUntil?, type: DateType? = null): String {
    if (daysLeft == null || goodUntil == null) return stringResource(R.string.no_expiry)
    val label = when {
        goodUntil.source == GoodUntilSource.CHOSEN -> R.string.your_date
        goodUntil.source == GoodUntilSource.PRINTED && type != null -> dateTypeLabel(type)
        else -> null
    }
    if (label != null) {
        val prefix = stringResource(label)
        return when (daysLeft) {
            -1 -> stringResource(R.string.label_yesterday, prefix)
            0 -> stringResource(R.string.label_today, prefix)
            1 -> stringResource(R.string.label_tomorrow, prefix)
            else -> stringResource(R.string.label_date, prefix, dateText(goodUntil.date))
        }
    }
    val text = when {
        daysLeft < -1 -> pluralStringResource(R.plurals.expired_days_ago, -daysLeft, -daysLeft)
        daysLeft == -1 -> stringResource(R.string.expired_yesterday)
        daysLeft == 0 -> stringResource(R.string.expires_today)
        daysLeft == 1 -> stringResource(R.string.expires_tomorrow)
        else -> {
            val duration = expiryDuration(daysLeft, goodUntil.source.isEstimate)
            pluralStringResource(duration.label, duration.count, duration.count)
        }
    }
    return when {
        goodUntil.source == GoodUntilSource.OPENED -> stringResource(R.string.expiry_estimated_opened, text)
        goodUntil.source == GoodUntilSource.FROZEN -> stringResource(R.string.expiry_estimated_frozen, text)
        goodUntil.source == GoodUntilSource.THAWED -> stringResource(R.string.expiry_estimated_thawed, text)
        goodUntil.source.isEstimate -> stringResource(R.string.expiry_estimated, text)
        else -> text
    }
}

@Composable
fun expiryDateLine(expiry: ExpiryDate): String = stringResource(
    when (expiry.source) {
        ExpirySource.PRINTED -> when (expiry.dateType) {
            DateType.USE_BY -> R.string.batch_printed_date_use_by
            DateType.BEST_BEFORE -> R.string.batch_printed_date_best_before
            null -> R.string.batch_printed_date
        }
        ExpirySource.ESTIMATED -> R.string.batch_estimated_date
        ExpirySource.CHOSEN -> R.string.batch_chosen_date
    },
    dateText(expiry.date),
)

@StringRes
fun dateTypeLabel(dateType: DateType?): Int = when (dateType) {
    DateType.USE_BY -> R.string.date_kind_use_by
    DateType.BEST_BEFORE -> R.string.date_kind_best_before
    null -> R.string.date_type_unknown
}

@StringRes
fun NoOfferReason.message(): Int? = when (this) {
    NoOfferReason.NOT_DUE -> null
    NoOfferReason.USE_BY_DATE -> R.string.later_date_none_use_by
    NoOfferReason.STRICT_FOOD -> R.string.later_date_none_strict
    NoOfferReason.OPENED -> R.string.later_date_none_opened
    NoOfferReason.FROZEN -> R.string.later_date_none_frozen
    NoOfferReason.THAWED -> R.string.later_date_none_thawed
}

@Composable
fun goodUntilDateLine(goodUntil: GoodUntil): String = stringResource(
    when (goodUntil.source) {
        GoodUntilSource.FROZEN -> R.string.batch_frozen_estimated_date
        GoodUntilSource.THAWED -> R.string.batch_thawed_estimated_date
        else -> R.string.batch_opened_estimated_date
    },
    dateText(goodUntil.date),
)

@StringRes
fun NoFreezeReason.message(): Int = when (this) {
    NoFreezeReason.IN_FREEZER -> R.string.edit_freeze_in_freezer
    NoFreezeReason.THAWED -> R.string.edit_freeze_thawed
    NoFreezeReason.AFTER_DATE -> R.string.edit_freeze_after_date
}

@Composable
fun freshnessColor(freshness: Freshness, goodUntil: GoodUntil?): Color = when (freshness) {
    Freshness.EXPIRED -> MaterialTheme.colorScheme.error
    Freshness.EXPIRING -> CvkeFridgeTheme.status.warning
    Freshness.FRESH -> if (goodUntil?.source?.isEstimate == true) MaterialTheme.colorScheme.onSurfaceVariant else CvkeFridgeTheme.status.success
    Freshness.NO_EXPIRY_DATE -> MaterialTheme.colorScheme.onSurfaceVariant
}

@StringRes
internal fun Outcome.label(): Int = when (this) {
    Outcome.USED -> R.string.history_used_outcome
    Outcome.THROWN_AWAY -> R.string.history_discarded_outcome
}

@StringRes
fun Category.label(): Int = when (this) {
    Category.PRODUCE -> R.string.category_produce
    Category.DAIRY -> R.string.category_dairy
    Category.MEAT -> R.string.category_meat
    Category.CONDIMENT -> R.string.category_condiment
    Category.BEVERAGE -> R.string.category_beverage
    Category.BAKERY -> R.string.category_bakery
    Category.GRAINS -> R.string.category_grains
    Category.CANNED -> R.string.category_canned
    Category.BAKING -> R.string.category_baking
    Category.SNACKS -> R.string.category_snacks
    Category.MEALS -> R.string.category_meals
    Category.LEFTOVERS -> R.string.category_leftovers
    Category.OTHER -> R.string.category_other
}

@DrawableRes
fun Category.icon(): Int = when (this) {
    Category.PRODUCE -> R.drawable.ic_sprout
    Category.DAIRY -> R.drawable.ic_cheese
    Category.MEAT -> R.drawable.ic_food_steak
    Category.CONDIMENT -> R.drawable.ic_bottle_soda
    Category.BEVERAGE -> R.drawable.ic_cup
    Category.BAKERY -> R.drawable.ic_bread_slice
    Category.GRAINS -> R.drawable.ic_rice
    Category.CANNED -> R.drawable.ic_cylinder
    Category.BAKING -> R.drawable.ic_shaker
    Category.SNACKS -> R.drawable.ic_candy
    Category.MEALS -> R.drawable.ic_food_takeout_box
    Category.LEFTOVERS -> R.drawable.food_leftovers
    Category.OTHER -> R.drawable.ic_food_variant
}

@StringRes
fun SortKey.label(): Int = when (this) {
    SortKey.NAME -> R.string.sort_name
    SortKey.EXPIRY -> R.string.sort_expiry
    SortKey.DATE_ADDED -> R.string.sort_date_added
    SortKey.QUANTITY -> R.string.sort_quantity
    SortKey.CATEGORY -> R.string.sort_category
}

@StringRes
fun StorageKind.label(): Int = when (this) {
    StorageKind.PANTRY -> R.string.storage_kind_pantry
    StorageKind.FRIDGE -> R.string.storage_kind_fridge
    StorageKind.FREEZER -> R.string.storage_kind_freezer
}

@StringRes
fun unitName(unit: MeasureUnit?): Int = when (unit) {
    null -> R.string.unit_name_none
    MeasureUnit.PCS -> R.string.unit_name_pcs
    MeasureUnit.G -> R.string.unit_name_g
    MeasureUnit.KG -> R.string.unit_name_kg
    MeasureUnit.ML -> R.string.unit_name_ml
    MeasureUnit.L -> R.string.unit_name_l
    MeasureUnit.PACK -> R.string.unit_name_pack
    MeasureUnit.BOTTLE -> R.string.unit_name_bottle
    MeasureUnit.SLICE -> R.string.unit_name_slice
    MeasureUnit.CUP -> R.string.unit_name_cup
}

@StringRes
fun TypedQuantity.Error.message(): Int = when (this) {
    TypedQuantity.Error.EMPTY -> R.string.error_quantity_empty
    TypedQuantity.Error.NOT_A_NUMBER -> R.string.error_quantity_not_a_number
    TypedQuantity.Error.TOO_MANY_DECIMALS -> R.string.error_quantity_decimals
    TypedQuantity.Error.NOT_POSITIVE -> R.string.error_quantity_not_positive
    TypedQuantity.Error.TOO_LARGE -> R.string.error_quantity_too_large
}

@StringRes
fun NameError.foodMessage(): Int = when (this) {
    NameError.EMPTY -> R.string.error_name_empty
    NameError.TOO_LONG -> R.string.error_name_too_long
    NameError.IN_USE -> R.string.error_name_in_use
}

@StringRes
fun RejectionReason.message(): Int = when (this) {
    RejectionReason.UNKNOWN_PRODUCT -> R.string.refused_unknown_product
    RejectionReason.UNKNOWN_STORAGE_AREA -> R.string.refused_unknown_storage_area
    RejectionReason.UNKNOWN_BATCH -> R.string.refused_unknown_batch
    RejectionReason.UNKNOWN_CHANGE, RejectionReason.CANNOT_UNDO -> R.string.refused_cannot_undo
    RejectionReason.FIXED_STORAGE_AREA -> R.string.refused_fixed_storage_area
    RejectionReason.STORAGE_AREA_IN_USE -> R.string.refused_storage_area_in_use
    RejectionReason.INVALID_QUANTITY -> R.string.error_quantity_not_positive
    RejectionReason.DUPLICATE_BATCH -> R.string.refused_duplicate_batch
    RejectionReason.BATCH_ENDED -> R.string.refused_batch_ended
}
